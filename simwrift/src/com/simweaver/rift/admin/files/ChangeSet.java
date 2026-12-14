package com.simweaver.rift.admin.files;

import com.simweaver.common.config.SettingsFile;
import com.simweaver.rift.admin.term.Terminal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * 0.14.7: what a part of the wizard will write: files changed, made, renamed and removed, kept in memory until the
 * admin has seen them ({@link #preview}) and said yes. Then each file is backed up and written atomically.
 */
public final class ChangeSet {

    enum Kind { WRITE, REMOVE, RENAME }

    static final class Change {
        final Kind kind;
        final Path file;
        final Path to;
        final byte[] before;      // null: a new file
        byte[] after;
        final boolean text;
        boolean secret;

        Change(Kind kind, Path file, Path to, byte[] before, byte[] after, boolean text, boolean secret) {
            this.kind = kind;
            this.file = file;
            this.to = to;
            this.before = before;
            this.after = after;
            this.text = text;
            this.secret = secret;
        }
    }

    private final List<Change> changes = new ArrayList<Change>();
    private final Function<Path, String> show;

    /** @param show how paths are written for the admin (relative to the site) */
    public ChangeSet(Function<Path, String> show) {
        this.show = show;
    }

    public boolean isEmpty() {
        return changes.isEmpty();
    }

    public int size() {
        return changes.size();
    }

    /** The files that will be written, made, renamed or removed. */
    public List<Path> files() {
        List<Path> r = new ArrayList<Path>();
        for (Change c : changes) {
            r.add(c.file);
        }
        return r;
    }

    private Change find(Path file) {
        for (Change c : changes) {
            if (c.file.equals(file)) {
                return c;
            }
        }
        return null;
    }

    private static byte[] read(Path file) throws IOException {
        return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
    }

    /** A settings file with its new text (a later call for the same file replaces the earlier one). */
    public void edit(Path file, SettingsFile f, boolean secret) throws IOException {
        text(file, f.text(), secret);
    }

    /** A text file with its new content. */
    public void text(Path file, String content, boolean secret) throws IOException {
        put(file, content.getBytes(StandardCharsets.UTF_8), true, secret);
    }

    /** A file with new bytes (a key store). */
    public void bytes(Path file, byte[] content, boolean secret) throws IOException {
        put(file, content, false, secret);
    }

    private void put(Path file, byte[] content, boolean text, boolean secret) throws IOException {
        Path f = file.toAbsolutePath().normalize();
        Change c = find(f);
        if (c != null && c.kind == Kind.WRITE) {
            c.after = content;
            c.secret |= secret;
            return;
        }
        byte[] b = read(f);
        if (b != null && Arrays.equals(b, content)) {
            return;
        }
        changes.add(new Change(Kind.WRITE, f, null, b, content, text, secret));
    }

    /** A file to remove (it goes to the backup). */
    public void remove(Path file) throws IOException {
        Path f = file.toAbsolutePath().normalize();
        changes.add(new Change(Kind.REMOVE, f, null, read(f), null, true, false));
    }

    /** A file to rename. */
    public void rename(Path from, Path to) {
        changes.add(new Change(Kind.RENAME, from.toAbsolutePath().normalize(), to.toAbsolutePath().normalize(), null, null, true, false));
    }

    /** Drops every change. */
    public void clear() {
        changes.clear();
    }

    // ---- preview ----------------------------------------------------------------------------------------

    /** Keys whose values a preview does not show. */
    static boolean hidden(String line) {
        String l = line.toLowerCase(Locale.ROOT);
        int eq = l.indexOf('=');
        String key = eq < 0 ? l : l.substring(0, eq);
        return key.contains("pwd") || key.contains("password") || key.contains("secret");
    }

    static String mask(String line) {
        if (!hidden(line)) {
            return line;
        }
        int eq = line.indexOf('=');
        return eq < 0 ? line : line.substring(0, eq + 1) + "********";
    }

    static List<String> lines(byte[] b) {
        if (b == null) {
            return Collections.emptyList();
        }
        String s = new String(b, StandardCharsets.UTF_8).replace("\r\n", "\n");
        if (s.endsWith("\n")) {
            s = s.substring(0, s.length() - 1);
        }
        return s.isEmpty() ? Collections.<String>emptyList() : Arrays.asList(s.split("\n", -1));
    }

    /** The lines that differ: "- old", "+ new" (a longest common subsequence of the lines). */
    static List<String> diff(List<String> a, List<String> b) {
        int n = a.size();
        int m = b.size();
        int[][] l = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                l[i][j] = a.get(i).equals(b.get(j)) ? l[i + 1][j + 1] + 1 : Math.max(l[i + 1][j], l[i][j + 1]);
            }
        }
        List<String> r = new ArrayList<String>();
        int i = 0;
        int j = 0;
        while (i < n || j < m) {
            if (i < n && j < m && a.get(i).equals(b.get(j))) {
                i++;
                j++;
            } else if (i < n && (j == m || l[i + 1][j] >= l[i][j + 1])) {
                r.add("- " + mask(a.get(i++)));
            } else {
                r.add("+ " + mask(b.get(j++)));
            }
        }
        return r;
    }

    /** What will be done, as lines for the admin. */
    public List<String> describe() {
        List<String> r = new ArrayList<String>();
        for (Change c : changes) {
            String f = show.apply(c.file);
            switch (c.kind) {
                case REMOVE:
                    r.add("Remove " + f + " (a copy goes to the backup)");
                    break;
                case RENAME:
                    r.add("Rename " + f + " to " + show.apply(c.to));
                    break;
                default:
                    if (!c.text) {
                        r.add((c.before == null ? "New file " : "Replace ") + f + " (" + c.after.length + " bytes"
                                + (c.secret ? ", only the server's account may read it" : "") + ")");
                    } else if (c.before == null) {
                        r.add("New file " + f + " (" + lines(c.after).size() + " lines"
                                + (c.secret ? ", only the server's account may read it" : "") + ")");
                    } else {
                        r.add("Changes to " + f + ":");
                        for (String d : diff(lines(c.before), lines(c.after))) {
                            r.add("  " + d);
                        }
                    }
            }
        }
        return r;
    }

    /**
     * Shows the changes and asks whether to write them; writes them when the answer is yes.
     *
     * @return true when written
     */
    public boolean confirmAndWrite(Terminal t, Backups backups) throws IOException {
        if (changes.isEmpty()) {
            t.println("Nothing to write: no changes.");
            return false;
        }
        t.println();
        for (String l : describe()) {
            t.diff(l);
        }
        while (true) {
            t.println();
            String a = t.menu("Write these changes? y / n / s", Arrays.asList("y", "n", "s"),
                    Arrays.asList("yes, write them", "no, leave them out", "show the whole new files"));
            if (a.equals("y")) {
                Path b = write(backups);
                t.ok("Written. Backup of the old files: " + show.apply(b) + " (\"Undo the last change\" puts them back).");
                return true;
            }
            if (a.equals("n")) {
                t.println("Nothing written.");
                return false;
            }
            for (Change c : changes) {
                if (c.kind == Kind.WRITE && c.text) {
                    t.println("---- " + show.apply(c.file));
                    for (String l : lines(c.after)) {
                        t.println(mask(l));
                    }
                }
            }
        }
    }

    /** Writes every change, each file backed up first; returns the backup folder. */
    public Path write(Backups backups) throws IOException {
        Backups.Entry e = backups.begin();
        try {
            for (Change c : changes) {
                switch (c.kind) {
                    case REMOVE:
                        if (Files.exists(c.file)) {
                            e.removed(c.file);
                            Files.delete(c.file);
                        }
                        break;
                    case RENAME:
                        if (Files.exists(c.to)) {
                            throw new IOException(show.apply(c.to) + " already exists");
                        }
                        e.renamed(c.file, c.to);
                        Files.move(c.file, c.to);
                        break;
                    default:
                        if (Files.exists(c.file)) {
                            e.changed(c.file);
                        } else {
                            e.created(c.file);
                        }
                        AtomicWriter.write(c.file, c.after, c.secret);
                }
            }
        } finally {
            e.close();
        }
        changes.clear();
        return e.dir();
    }
}
