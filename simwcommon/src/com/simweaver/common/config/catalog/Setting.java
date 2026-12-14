package com.simweaver.common.config.catalog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 0.14.7: one setting of a settings file, as the catalog knows it: its key (which may have variable parts such as
 * {@code member.<id>.name}), the kind of value, the default, the allowed values, a help text and where the docs
 * describe it. The code still reads its settings where it uses them; the catalog is what the setup wizard, the
 * configuration check and the docs know about them (kept in step by a self test).
 */
public final class Setting {

    /** The kinds of values. */
    public enum Kind {
        /** Any text. */
        TEXT,
        /** A whole number. */
        INT,
        /** A number. */
        DECIMAL,
        /** true / false (also yes / no, on / off, 1 / 0). */
        BOOL,
        /** One of a few words. */
        CHOICE,
        /** A file or folder: relative to the site folder, or absolute. */
        PATH,
        /** A list, {@code ;} between the items. */
        LIST,
        /** A password or other secret: never shown. */
        SECRET
    }

    private final String key;
    private final String[] segments;
    private final Kind kind;
    private String def = "";
    private Double min;
    private Double max;
    private List<String> choices = Collections.emptyList();
    private List<String> quietChoices = Collections.emptyList();
    private boolean openChoice;
    private String help = "";
    private String doc = "";
    private String since = "";
    private final List<String> aliases = new ArrayList<String>();
    private boolean internal;
    private boolean commandLineOnly;
    private boolean restMatch;

    private Setting(String key, Kind kind) {
        this.key = key;
        this.segments = key.split("\\.");
        this.kind = kind;
    }

    public static Setting text(String key) {
        return new Setting(key, Kind.TEXT);
    }

    public static Setting integer(String key) {
        return new Setting(key, Kind.INT);
    }

    public static Setting decimal(String key) {
        return new Setting(key, Kind.DECIMAL);
    }

    public static Setting bool(String key) {
        return new Setting(key, Kind.BOOL);
    }

    public static Setting path(String key) {
        return new Setting(key, Kind.PATH);
    }

    public static Setting list(String key) {
        return new Setting(key, Kind.LIST);
    }

    public static Setting secret(String key) {
        return new Setting(key, Kind.SECRET);
    }

    /** One of the words given (case ignored). */
    public static Setting choice(String key, String... words) {
        Setting s = new Setting(key, Kind.CHOICE);
        s.choices = Collections.unmodifiableList(Arrays.asList(words));
        return s;
    }

    // ---- builder ----

    /** The default, as text (what the code uses when the key is not set; "" when there is none). */
    public Setting def(Object d) {
        this.def = String.valueOf(d);
        return this;
    }

    public Setting range(double lo, double hi) {
        this.min = lo;
        this.max = hi;
        return this;
    }

    public Setting help(String h) {
        this.help = h;
        return this;
    }

    /** Where the docs describe it, e.g. {@code install 2.1}, {@code junction 4}. */
    public Setting doc(String d) {
        this.doc = d;
        return this;
    }

    public Setting since(String v) {
        this.since = v;
        return this;
    }

    /** An older name of this key that is still read. */
    public Setting alias(String old) {
        aliases.add(old);
        return this;
    }

    /**
     * 0.14.7: older words a choice still takes but no longer names (messages and the wizard list only the
     * others): {@code talk} for {@code comms}.
     */
    public Setting quiet(String... words) {
        quietChoices = Collections.unmodifiableList(Arrays.asList(words));
        return this;
    }

    /** A choice that also takes values outside the list (e.g. a syslog facility as a number). */
    public Setting open() {
        this.openChoice = true;
        return this;
    }

    /** The last variable part may hold dots too (a channel name). */
    public Setting rest() {
        this.restMatch = true;
        return this;
    }

    /** Set by the server itself, not by people: not offered, not documented. */
    public Setting internal() {
        this.internal = true;
        return this;
    }

    /** Only on the command line, never in a settings file (e.g. {@code root}). */
    public Setting commandLineOnly() {
        this.commandLineOnly = true;
        return this;
    }

    // ---- reading ----

    public String key() {
        return key;
    }

    public Kind kind() {
        return kind;
    }

    public String defaultValue() {
        return def;
    }

    public List<String> choices() {
        return choices;
    }

    public String help() {
        return help;
    }

    public String doc() {
        return doc;
    }

    public String since() {
        return since;
    }

    public List<String> aliases() {
        return Collections.unmodifiableList(aliases);
    }

    public boolean isInternal() {
        return internal;
    }

    public boolean isCommandLineOnly() {
        return commandLineOnly;
    }

    public Double min() {
        return min;
    }

    public Double max() {
        return max;
    }

    /** True when the key has variable parts ({@code <id>}). */
    public boolean isPattern() {
        return key.indexOf('<') >= 0;
    }

    /** True when the last variable part may hold dots. */
    public boolean isRest() {
        return restMatch;
    }

    /**
     * Whether a key is this setting. A variable part ({@code <id>}) stands for one part of the key; the last one
     * stands for one part or more when the setting is marked {@link #rest()} (names that may contain dots).
     */
    public boolean matches(String k) {
        if (!isPattern()) {
            return key.equals(k);
        }
        String[] p = k.split("\\.", -1);
        for (int i = 0; i < segments.length; i++) {
            String s = segments[i];
            boolean last = i == segments.length - 1;
            if (last && restMatch && s.startsWith("<")) {
                return p.length > i && !p[i].isEmpty();
            }
            if (i >= p.length) {
                return false;
            }
            if (s.startsWith("<") && s.endsWith(">")) {
                if (p[i].isEmpty()) {
                    return false;
                }
                continue;
            }
            if (!s.equals(p[i])) {
                return false;
            }
        }
        return p.length == segments.length;
    }

    /**
     * What is wrong with a value, in plain words, or null when it is fine. Values with {@code ${...}} references
     * or group variables ({@code GROUPVAR1}) are taken as they are: they are only known when the server reads
     * them.
     */
    public String check(String value) {
        String v = value == null ? "" : value.trim();
        if (v.contains("${") || v.matches(".*GROUPVAR\\d+.*") || v.isEmpty()) {
            return null;
        }
        switch (kind) {
            case INT: {
                Long n = parseLong(v);
                if (n == null) {
                    return "'" + v + "' is not a whole number";
                }
                return rangeProblem(n);
            }
            case DECIMAL: {
                double d;
                try {
                    d = Double.parseDouble(v);
                } catch (NumberFormatException e) {
                    return "'" + v + "' is not a number";
                }
                return rangeProblem(d);
            }
            case BOOL: {
                String b = v.toLowerCase(Locale.ROOT);
                if (!Arrays.asList("true", "t", "yes", "y", "on", "1", "enabled", "enable", "false", "f", "no", "n", "off", "0",
                        "disabled", "disable").contains(b)) {
                    return "'" + v + "' is not true or false";
                }
                return null;
            }
            case CHOICE: {
                if (openChoice) {
                    return null;
                }
                for (String c : choices) {
                    if (c.equalsIgnoreCase(v)) {
                        return null;
                    }
                }
                for (String c : quietChoices) {
                    if (c.equalsIgnoreCase(v)) {
                        return null;
                    }
                }
                return "'" + v + "' is not " + words(choices);
            }
            default:
                return null;
        }
    }

    private String rangeProblem(double n) {
        if (min != null && n < min || max != null && n > max) {
            return fmt(n) + " is not " + fmt(min) + " to " + fmt(max);
        }
        return null;
    }

    private static String fmt(Double d) {
        if (d == null) {
            return "";
        }
        return d == Math.rint(d) && Math.abs(d) < 1e15 ? String.valueOf(d.longValue()) : String.valueOf(d);
    }

    /** "a, b or c". */
    static String words(List<String> w) {
        if (w.size() == 1) {
            return w.get(0);
        }
        return String.join(", ", w.subList(0, w.size() - 1)) + " or " + w.get(w.size() - 1);
    }

    /** Whole numbers as the server reads them: a sign, {@code _} separators, {@code 0x} hex. */
    static Long parseLong(String v) {
        String s = v.replace("_", "");
        try {
            if (s.startsWith("0x") || s.startsWith("0X")) {
                return Long.parseLong(s.substring(2), 16);
            }
            if (s.endsWith("L") || s.endsWith("l")) {
                s = s.substring(0, s.length() - 1);
            }
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Override
    public String toString() {
        return key;
    }
}
