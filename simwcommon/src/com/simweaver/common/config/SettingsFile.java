package com.simweaver.common.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 0.14.7: a settings file that can be changed one key at a time, keeping everything else as it was: comments,
 * blank lines, the order, the separators and spacing of untouched lines, the line endings. {@link SimwProperties}
 * reads files; this writes them (the setup wizard).
 *
 * <p>The format is the one {@link SimwProperties} reads ({@link java.util.Properties} rules): {@code #} and
 * {@code !} comments, {@code =}, {@code :} or white space between key and value, backslash continuations and
 * escapes. A changed key keeps its place; a new key goes after a commented-out line of the same key (the samples
 * have those, e.g. {@code #logdir=logs}), else after the last key of its group (the same first part, e.g.
 * {@code syslog.}), else at the end.</p>
 */
public final class SettingsFile {

    /** A commented-out assignment: {@code #key=value}, {@code # key = value}. */
    private static final Pattern COMMENTED = Pattern.compile("^[#!]\\s?([A-Za-z0-9_][A-Za-z0-9_.<>\\-]*)\\s*[=:].*$");

    private final List<String> lines;
    private final String newline;
    private final boolean finalNewline;

    private SettingsFile(List<String> lines, String newline, boolean finalNewline) {
        this.lines = lines;
        this.newline = newline;
        this.finalNewline = finalNewline;
    }

    /** An empty file. */
    public static SettingsFile empty() {
        return new SettingsFile(new ArrayList<String>(), System.lineSeparator(), true);
    }

    /** Reads a file (UTF-8); a missing file is an empty one. */
    public static SettingsFile read(Path file) throws IOException {
        if (!Files.exists(file)) {
            return empty();
        }
        return parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    }

    /** From text. */
    public static SettingsFile parse(String text) {
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }
        String nl = text.contains("\r\n") ? "\r\n" : "\n";
        boolean fin = text.isEmpty() || text.endsWith("\n");
        List<String> l = new ArrayList<String>();
        if (!text.isEmpty()) {
            String[] parts = text.split("\r?\n", -1);
            int n = fin ? parts.length - 1 : parts.length;
            for (int i = 0; i < n; i++) {
                l.add(parts[i]);
            }
        }
        return new SettingsFile(l, nl, fin);
    }

    /** The whole file as text, with its own line endings. */
    public String text() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            sb.append(lines.get(i));
            if (i < lines.size() - 1 || finalNewline) {
                sb.append(newline);
            }
        }
        return sb.toString();
    }

    /** The physical lines (a copy). */
    public List<String> lines() {
        return new ArrayList<String>(lines);
    }

    // ---- reading ----

    /** One assignment: physical lines {@code first..last} (0 based, inclusive). */
    public static final class Entry {
        public final String key;
        public final String value;
        public final int first;
        public final int last;
        final String separator;

        Entry(String key, String value, int first, int last, String separator) {
            this.key = key;
            this.value = value;
            this.first = first;
            this.last = last;
            this.separator = separator;
        }

        /** The 1-based line number of the assignment. */
        public int line() {
            return first + 1;
        }
    }

    /** Every assignment, in file order (a key set twice is listed twice; the last one counts). */
    public List<Entry> entries() {
        List<Entry> out = new ArrayList<Entry>();
        int i = 0;
        while (i < lines.size()) {
            String s = stripLeading(lines.get(i));
            if (s.isEmpty() || s.charAt(0) == '#' || s.charAt(0) == '!') {
                i++;
                continue;
            }
            int first = i;
            StringBuilder logical = new StringBuilder();
            while (true) {
                String t = stripLeading(lines.get(i));
                if (endsWithOddBackslash(t) && i + 1 < lines.size()) {
                    logical.append(t, 0, t.length() - 1);
                    i++;
                    continue;
                }
                logical.append(endsWithOddBackslash(t) ? t.substring(0, t.length() - 1) : t);
                break;
            }
            Entry e = parseLogical(logical.toString(), first, i);
            if (e != null) {
                out.add(e);
            }
            i++;
        }
        return out;
    }

    /** The keys, in file order, each once. */
    public List<String> keys() {
        Map<String, Boolean> m = new LinkedHashMap<String, Boolean>();
        for (Entry e : entries()) {
            m.put(e.key, Boolean.TRUE);
        }
        return new ArrayList<String>(m.keySet());
    }

    /** The value of a key (the last assignment), or null. */
    public String get(String key) {
        Entry e = last(key);
        return e == null ? null : e.value;
    }

    /** The 1-based line of a key's (last) assignment, or -1. */
    public int line(String key) {
        Entry e = last(key);
        return e == null ? -1 : e.line();
    }

    public boolean has(String key) {
        return last(key) != null;
    }

    private Entry last(String key) {
        Entry found = null;
        for (Entry e : entries()) {
            if (e.key.equals(key)) {
                found = e;
            }
        }
        return found;
    }

    // ---- changing ----

    /**
     * Sets a key. An existing assignment is replaced in its place (its separator kept); earlier assignments of
     * the same key, which the last one overrides anyway, are removed. A new key goes after a commented-out line of
     * the same key, else after the last key of its group, else at the end.
     *
     * @return true when the file changed
     */
    public boolean set(String key, String value) {
        List<Entry> all = entries();
        Entry lastOne = null;
        for (Entry e : all) {
            if (e.key.equals(key)) {
                lastOne = e;
            }
        }
        if (lastOne != null) {
            if (value.equals(lastOne.value)) {
                return false;
            }
            String line = escapeKey(key) + lastOne.separator + escapeValue(value);
            replace(lastOne.first, lastOne.last, Collections.singletonList(line));
            // earlier duplicates, bottom up so the indexes stay right
            List<Entry> again = entries();
            for (int i = again.size() - 1; i >= 0; i--) {
                Entry e = again.get(i);
                if (e.key.equals(key) && e.first != lastOne.first) {
                    replace(e.first, e.last, Collections.<String>emptyList());
                }
            }
            return true;
        }
        String line = escapeKey(key) + "=" + escapeValue(value);
        int at = insertionPoint(key, all);
        if (at < 0) {
            if (!lines.isEmpty() && !lines.get(lines.size() - 1).trim().isEmpty()) {
                lines.add("");
            }
            lines.add(line);
        } else {
            lines.add(at, line);
        }
        return true;
    }

    /**
     * Removes every assignment of a key (the default applies again).
     *
     * @return true when the file changed
     */
    public boolean remove(String key) {
        boolean changed = false;
        List<Entry> all = entries();
        for (int i = all.size() - 1; i >= 0; i--) {
            Entry e = all.get(i);
            if (e.key.equals(key)) {
                replace(e.first, e.last, Collections.<String>emptyList());
                changed = true;
            }
        }
        return changed;
    }

    /** Adds lines at the end (a comment block, a section); a blank line first when the file does not end in one. */
    public void append(List<String> block) {
        if (!lines.isEmpty() && !lines.get(lines.size() - 1).trim().isEmpty()) {
            lines.add("");
        }
        lines.addAll(block);
    }

    private void replace(int first, int last, List<String> with) {
        for (int i = last; i >= first; i--) {
            lines.remove(i);
        }
        lines.addAll(first, with);
    }

    private int insertionPoint(String key, List<Entry> all) {
        // after the last commented-out line of the same key
        int commented = -1;
        for (int i = 0; i < lines.size(); i++) {
            java.util.regex.Matcher m = COMMENTED.matcher(lines.get(i).trim());
            if (m.matches() && m.group(1).equals(key)) {
                commented = i;
            }
        }
        if (commented >= 0) {
            return commented + 1;
        }
        // after the last key with the longest common dotted prefix (at least the first part)
        String[] parts = key.split("\\.");
        for (int len = parts.length - 1; len >= 1; len--) {
            String prefix = String.join(".", java.util.Arrays.copyOf(parts, len)) + ".";
            Entry best = null;
            for (Entry e : all) {
                if (e.key.startsWith(prefix)) {
                    best = e;
                }
            }
            if (best != null) {
                return best.last + 1;
            }
        }
        return -1;
    }

    // ---- format ----

    private static Entry parseLogical(String logical, int first, int last) {
        int len = logical.length();
        int i = 0;
        while (i < len) {
            char c = logical.charAt(i);
            if (c == '\\') {
                i += 2;
                continue;
            }
            if (c == ' ' || c == '\t' || c == '\f' || c == '=' || c == ':') {
                break;
            }
            i++;
        }
        int keyEnd = Math.min(i, len);
        int j = keyEnd;
        while (j < len && isSpace(logical.charAt(j))) {
            j++;
        }
        if (j < len && (logical.charAt(j) == '=' || logical.charAt(j) == ':')) {
            j++;
            while (j < len && isSpace(logical.charAt(j))) {
                j++;
            }
        }
        String key = unescape(logical.substring(0, keyEnd), false);
        if (key.isEmpty()) {
            return null;
        }
        String sep = logical.substring(keyEnd, j);
        if (sep.isEmpty()) {
            sep = "=";
        }
        return new Entry(key, unescape(logical.substring(j), true), first, last, sep);
    }

    /** A key as written in a file. */
    public static String escapeKey(String key) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            switch (c) {
                case ' ': case '=': case ':': case '\\':
                    sb.append('\\').append(c);
                    break;
                case '#': case '!':
                    if (i == 0) {
                        sb.append('\\');
                    }
                    sb.append(c);
                    break;
                default:
                    appendControl(sb, c);
            }
        }
        return sb.toString();
    }

    /** A value as written in a file: backslashes doubled, leading and trailing spaces and control characters escaped. */
    public static String escapeValue(String value) {
        StringBuilder sb = new StringBuilder();
        int lastNonSpace = value.length() - 1;
        while (lastNonSpace >= 0 && value.charAt(lastNonSpace) == ' ') {
            lastNonSpace--;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\') {
                sb.append("\\\\");
            } else if (c == ' ' && (i == 0 || i > lastNonSpace)) {
                sb.append("\\ ");
            } else {
                appendControl(sb, c);
            }
        }
        return sb.toString();
    }

    private static void appendControl(StringBuilder sb, char c) {
        switch (c) {
            case '\t': sb.append("\\t"); break;
            case '\n': sb.append("\\n"); break;
            case '\r': sb.append("\\r"); break;
            case '\f': sb.append("\\f"); break;
            default:
                if (c < 0x20) {
                    sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                } else {
                    sb.append(c);
                }
        }
    }

    private static String unescape(String s, boolean trimTrailing) {
        StringBuilder sb = new StringBuilder(s.length());
        int keep = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean escaped = false;
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                escaped = true;
                switch (n) {
                    case 't': c = '\t'; break;
                    case 'n': c = '\n'; break;
                    case 'r': c = '\r'; break;
                    case 'f': c = '\f'; break;
                    case 'u':
                        if (i + 5 <= s.length()) {
                            try {
                                c = (char) Integer.parseInt(s.substring(i + 1, i + 5), 16);
                                i += 4;
                            } catch (NumberFormatException e) {
                                c = 'u';
                            }
                        } else {
                            c = 'u';
                        }
                        break;
                    default:
                        c = n;
                }
            }
            sb.append(c);
            if (!trimTrailing || escaped || !(c == ' ' || c == '\t' || c == '\f' || c == '\n' || c == '\r')) {
                keep = sb.length();
            }
        }
        if (trimTrailing) {
            sb.setLength(keep);
        }
        return sb.toString();
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\f';
    }

    private static String stripLeading(String s) {
        int i = 0;
        while (i < s.length() && isSpace(s.charAt(i))) {
            i++;
        }
        return i == 0 ? s : s.substring(i);
    }

    private static boolean endsWithOddBackslash(String s) {
        int n = 0;
        for (int i = s.length() - 1; i >= 0 && s.charAt(i) == '\\'; i--) {
            n++;
        }
        return (n & 1) == 1;
    }
}
