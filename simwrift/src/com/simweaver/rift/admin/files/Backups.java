package com.simweaver.rift.admin.files;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * 0.14.7: the wizard's backups: before it changes, renames or removes files, it copies them to
 * {@code etc/.backup/<yyyyMMdd-HHmmss>/} (with their path below the site) and notes what it did in
 * {@code changes.txt} there, so {@link #undoLast()} can put things back. The last {@link #KEEP} are kept.
 */
public final class Backups {

    public static final int KEEP = 20;
    static final String MANIFEST = "changes.txt";
    private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final Path site;
    private final Path folder;

    /**
     * @param site the site folder (paths in the backups are relative to it)
     * @param etc  the configuration folder (the backups are in its {@code .backup})
     */
    public Backups(Path site, Path etc) {
        this.site = site.toAbsolutePath().normalize();
        this.folder = etc.toAbsolutePath().normalize().resolve(".backup");
    }

    public Path folder() {
        return folder;
    }

    /** One change: its backup folder and the lines of its manifest. */
    public final class Entry {
        final Path dir;
        final List<String> lines = new ArrayList<String>();

        Entry(Path dir) {
            this.dir = dir;
        }

        public Path dir() {
            return dir;
        }

        private String rel(Path p) {
            Path a = p.toAbsolutePath().normalize();
            if (!a.startsWith(site)) {
                throw new IllegalArgumentException(p + " is not in the site " + site);
            }
            return site.relativize(a).toString().replace('\\', '/');
        }

        /** Copies a file that is about to change. */
        public void changed(Path file) throws IOException {
            copy(file);
            lines.add("changed " + rel(file));
        }

        /** Notes a file that is about to be made (undo removes it). */
        public void created(Path file) {
            lines.add("created " + rel(file));
        }

        /** Copies a file that is about to be removed. */
        public void removed(Path file) throws IOException {
            copy(file);
            lines.add("removed " + rel(file));
        }

        /** Notes a rename (undo renames it back). */
        public void renamed(Path from, Path to) {
            lines.add("renamed " + rel(from) + "\t" + rel(to));
        }

        private void copy(Path file) throws IOException {
            Path t = dir.resolve(rel(file));
            Files.createDirectories(t.getParent());
            Files.copy(file, t, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
        }

        /** Writes the manifest; call when the change is done. */
        public void close() throws IOException {
            Files.write(dir.resolve(MANIFEST), (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
            prune();
        }
    }

    /** Starts the backup of one change. */
    public Entry begin() throws IOException {
        Files.createDirectories(folder);
        String base = LocalDateTime.now().format(NAME);
        Path d = folder.resolve(base);
        for (int i = 2; Files.exists(d); i++) {
            d = folder.resolve(base + "-" + i);
        }
        Files.createDirectories(d);
        return new Entry(d);
    }

    /** The backup folders, newest first (only complete ones: with a manifest). */
    public List<Path> list() throws IOException {
        List<Path> r = new ArrayList<Path>();
        if (!Files.isDirectory(folder)) {
            return r;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(folder)) {
            for (Path p : ds) {
                if (Files.isRegularFile(p.resolve(MANIFEST))) {
                    r.add(p);
                }
            }
        }
        r.sort(Comparator.comparing((Path p) -> p.getFileName().toString(), Backups::compareNames).reversed());
        return r;
    }

    /** 20261210-101500 before 20261210-101500-2 before 20261210-101501. */
    static int compareNames(String a, String b) {
        String[] x = a.split("-");
        String[] y = b.split("-");
        int c = (x[0] + (x.length > 1 ? x[1] : "")).compareTo(y[0] + (y.length > 1 ? y[1] : ""));
        if (c != 0) {
            return c;
        }
        return Integer.compare(x.length > 2 ? Integer.parseInt(x[2]) : 1, y.length > 2 ? Integer.parseInt(y[2]) : 1);
    }

    /** What the newest change did (its manifest lines), or an empty list. */
    public List<String> last() throws IOException {
        List<Path> l = list();
        return l.isEmpty() ? Collections.<String>emptyList() : Files.readAllLines(l.get(0).resolve(MANIFEST), StandardCharsets.UTF_8);
    }

    /**
     * Puts back what the newest change did, and removes its backup.
     *
     * @return what was put back, for the admin; empty when there was nothing to undo
     */
    public List<String> undoLast() throws IOException {
        List<Path> l = list();
        List<String> done = new ArrayList<String>();
        if (l.isEmpty()) {
            return done;
        }
        Path d = l.get(0);
        List<String> lines = Files.readAllLines(d.resolve(MANIFEST), StandardCharsets.UTF_8);
        Collections.reverse(lines);
        for (String line : lines) {
            int sp = line.indexOf(' ');
            if (sp < 0) {
                continue;
            }
            String what = line.substring(0, sp);
            String rest = line.substring(sp + 1);
            switch (what) {
                case "changed":
                case "removed": {
                    byte[] b = Files.readAllBytes(d.resolve(rest));
                    Path target = site.resolve(rest);
                    boolean secret = posixPrivate(d.resolve(rest));
                    AtomicWriter.write(target, b, secret);
                    done.add((what.equals("changed") ? "restored " : "put back ") + rest);
                    break;
                }
                case "created":
                    if (Files.deleteIfExists(site.resolve(rest))) {
                        done.add("removed " + rest);
                    }
                    break;
                case "renamed": {
                    String[] p = rest.split("\t");
                    if (p.length == 2 && Files.exists(site.resolve(p[1])) && !Files.exists(site.resolve(p[0]))) {
                        Files.move(site.resolve(p[1]), site.resolve(p[0]));
                        done.add("renamed " + p[1] + " back to " + p[0]);
                    }
                    break;
                }
                default:
                    break;
            }
        }
        delete(d);
        return done;
    }

    private static boolean posixPrivate(Path p) {
        try {
            return !Files.getPosixFilePermissions(p).contains(java.nio.file.attribute.PosixFilePermission.OTHERS_READ)
                    && !Files.getPosixFilePermissions(p).contains(java.nio.file.attribute.PosixFilePermission.GROUP_READ);
        } catch (IOException | UnsupportedOperationException e) {
            return false;
        }
    }

    private void prune() throws IOException {
        List<Path> l = list();
        for (int i = KEEP; i < l.size(); i++) {
            delete(l.get(i));
        }
    }

    static void delete(Path p) throws IOException {
        try (Stream<Path> s = Files.walk(p)) {
            List<Path> all = new ArrayList<Path>();
            s.forEach(all::add);
            Collections.reverse(all);
            for (Path x : all) {
                Files.deleteIfExists(x);
            }
        }
    }
}
