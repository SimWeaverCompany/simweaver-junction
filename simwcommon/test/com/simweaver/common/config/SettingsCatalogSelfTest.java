package com.simweaver.common.config;

import com.simweaver.common.config.catalog.Catalogs;
import com.simweaver.common.config.catalog.Setting;
import com.simweaver.common.config.catalog.SettingsCatalog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 0.14.7: the settings catalog, the code and the docs say the same.
 * <ul>
 *   <li>every setting key the code reads ({@code getString("…")}, {@code getInt("…")} …) is in a catalog;</li>
 *   <li>every key in the docs' setting tables is in a catalog;</li>
 *   <li>every setting of a catalog (not internal, not command line only) is named in the docs.</li>
 * </ul>
 * Run from the top folder: <pre>java -cp out/classes:out/test com.simweaver.common.config.SettingsCatalogSelfTest</pre>
 */
public final class SettingsCatalogSelfTest {

    /** The files' key spaces: other keys in the code (tests of SimwProperties, events) are not settings. */
    private static final Pattern SETTING = Pattern.compile(
            "^(webserver|syslog|junction|junktion|infra|map|j2j|enumerations|api|mcp|datasource|endpoint|router|comms|talk|network|member)\\..+|^(logdir|etcdir)$");

    private static final Pattern READ = Pattern.compile(
            "\\.(?:getString|getInt|getBoolean|getLong|getDouble|getFloat|getMillis|getByteSize|getStringArray|getIntArray|isSet|hasValue|requireString|getShort|getChar|getDoubleArray)\\(\\s*\"([^\"]+)\"");

    private static int checks;
    private static int failures;

    private SettingsCatalogSelfTest() {
    }

    public static void main(String[] args) throws IOException {
        Path top = Paths.get(args.length > 0 ? args[0] : ".");
        code(top);
        docs(top);
        System.out.println(checks + " checks, " + failures + " failures");
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void code(Path top) throws IOException {
        Set<String> keys = new TreeSet<String>();
        for (String module : new String[] {"simwcommon/src", "simwjunction/src", "simwrift/src"}) {
            List<Path> files;
            try (Stream<Path> s = Files.walk(top.resolve(module))) {
                files = s.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList());
            }
            for (Path f : files) {
                Matcher m = READ.matcher(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
                while (m.find()) {
                    String k = m.group(1);
                    if (SETTING.matcher(k).matches() && !k.endsWith(".")) {
                        keys.add(k);
                    }
                }
            }
        }
        check("the code reads setting keys (found " + keys.size() + ")", keys.size() > 100);
        List<String> missing = new ArrayList<String>();
        for (String k : keys) {
            if (find(k) == null) {
                missing.add(k);
            }
        }
        check("every key the code reads is in a catalog: missing " + missing, missing.isEmpty());
    }

    private static void docs(Path top) throws IOException {
        Path doc = top.resolve("simwrift/rtdir/doc");
        String text = read(doc.resolve("simweaver-rift-install-and-config.md")) + "\n" + read(doc.resolve("junction.md"));
        // keys in the first column of the setting tables (tables whose first header is Key)
        Set<String> documented = new TreeSet<String>();
        String[] lines = text.split("\n");
        boolean inKeyTable = false;
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            if (!l.startsWith("|")) {
                inKeyTable = false;
                continue;
            }
            if (i + 1 < lines.length && lines[i + 1].startsWith("|---")) {
                inKeyTable = l.startsWith("| Key ");
                continue;
            }
            if (inKeyTable && !l.startsWith("|---")) {
                Matcher row = Pattern.compile("^\\| ([^|]+) \\|").matcher(l);
                if (row.find()) {
                    documented.addAll(keysOfCell(row.group(1)));
                }
            }
        }
        List<String> unknown = new ArrayList<String>();
        for (String k : documented) {
            if (find(k) == null) {
                unknown.add(k);
            }
        }
        check("the docs' tables name settings (found " + documented.size() + ")", documented.size() > 150);
        check("every key in the docs' tables is in a catalog: unknown " + unknown, unknown.isEmpty());

        List<String> undocumented = new ArrayList<String>();
        for (SettingsCatalog c : Catalogs.all()) {
            for (Setting s : c.all()) {
                if (s.isInternal() || s.isCommandLineOnly() || s.aliases().contains(s.key())) {
                    continue;
                }
                if (!mentioned(text, s.key())) {
                    undocumented.add(s.key());
                }
            }
        }
        check("every setting of the catalogs is in the docs: not found " + undocumented, undocumented.isEmpty());
    }

    /**
     * The keys of a table cell such as {@code `endpoint.hla.fddclass` / `fddattribute`},
     * {@code `router.objects.allow` / `.block`}, {@code `router.names.template[.<endpoint>]`}.
     */
    static List<String> keysOfCell(String cell) {
        List<String> out = new ArrayList<String>();
        Matcher m = Pattern.compile("`([^`]+)`").matcher(cell);
        String base = null;
        while (m.find()) {
            String t = m.group(1).trim();
            if (t.startsWith("[") && t.endsWith("]")) {
                // `[.<endpoint>]` after the keys: each of them, also with it
                String opt = t.substring(1, t.length() - 1);
                int n = out.size();
                for (int i = 0; i < n; i++) {
                    out.add(out.get(i) + opt);
                }
                continue;
            }
            if (t.contains("*") || t.contains(" ") || t.contains("/") || t.contains("=")) {
                continue;
            }
            String opt = null;
            int br = t.indexOf('[');
            if (br > 0 && t.endsWith("]")) {
                opt = t.substring(br + 1, t.length() - 1);
                t = t.substring(0, br);
            }
            String full = base == null ? t : relative(base, t);
            if (!SETTING.matcher(full).matches()) {
                continue;
            }
            out.add(full);
            if (opt != null) {
                out.add(full + opt);
            }
            if (base == null) {
                base = full;
            }
        }
        return out;
    }

    /**
     * A name written relative to the key before it in the same cell: {@code .block} and {@code .except.classes}
     * replace as many last parts; {@code fddattribute} the last part; {@code sasl.password} from its first part on.
     */
    static String relative(String base, String t) {
        if (SETTING.matcher(t).matches()) {
            return t;
        }
        String[] b = base.split("\\.");
        if (t.startsWith(".")) {
            String[] r = t.substring(1).split("\\.");
            int keep = Math.max(0, b.length - r.length);
            return String.join(".", java.util.Arrays.copyOf(b, keep)) + t;
        }
        String[] r = t.split("\\.");
        for (int i = b.length - 1; i >= 0; i--) {
            if (b[i].equals(r[0])) {
                return String.join(".", java.util.Arrays.copyOf(b, i)) + "." + t;
            }
        }
        return String.join(".", java.util.Arrays.copyOf(b, b.length - 1)) + "." + t;
    }

    /** Whether the docs name a catalog key: as it is, as {@code base[.<x>]}, or as an overlay / filter family. */
    static boolean mentioned(String text, String key) {
        if (text.contains("`" + key + "`") || text.contains(key + "=") || text.contains(key + " ") || text.contains(key + "`")) {
            return true;
        }
        int lastDot = key.lastIndexOf('.');
        if (lastDot > 0 && key.substring(lastDot + 1).startsWith("<")) {
            String base = key.substring(0, lastDot);
            if (text.contains(base + "[" + key.substring(lastDot) + "]")) {
                return true;
            }
            // `a.b.c` / `.x.c` `[.<endpoint>]`: the base named in a row that has the optional part
            StringBuilder rows = new StringBuilder();
            for (String l : text.split("\\n")) {
                if (l.startsWith("|") && l.contains("[" + key.substring(lastDot) + "]")) {
                    rows.append(l).append('\n');
                }
            }
            if (rows.length() > 0 && mentioned(rows.toString(), base)) {
                return true;
            }
        }
        if (key.startsWith("map.overlay.<id>.")) {
            return text.contains("map.overlay.<id>.*") && text.contains("`" + key.substring("map.overlay.<id>.".length()) + "`");
        }
        if (key.startsWith("endpoint.filter.<dir>.")) {
            return text.contains("endpoint.filter.in.*");
        }
        if (key.indexOf('<') >= 0) {
            // a pattern: an example of it, such as junction.endpoint.blue=… or junction.groupvar.GROUPVAR1.desc=…
            String rx = Pattern.quote(key).replaceAll("<[^>]+>", "\\\\E[A-Za-z0-9_-]+\\\\Q");
            if (Pattern.compile("(?<![A-Za-z0-9_.])" + rx + "[=`.]").matcher(text).find()) {
                return true;
            }
        }
        // in a table row: `a.b.c` / `.d`, `a.b.c` / `d`, `a.b.c.x` / `c.d`
        String[] seg = key.split("\\.");
        for (int k = 1; k < seg.length; k++) {
            String tail = String.join(".", java.util.Arrays.copyOfRange(seg, seg.length - k, seg.length));
            String head = key.substring(0, key.length() - tail.length());
            Matcher m = Pattern.compile("(?m)^\\|[^|\\n]*`" + Pattern.quote(head) + "[^`]*`[^|\\n]*`(?:\\.|[A-Za-z0-9_]+\\.)?"
                    + Pattern.quote(tail) + "`").matcher(text);
            if (m.find()) {
                return true;
            }
        }
        return false;
    }

    private static SettingsCatalog.Found find(String key) {
        for (SettingsCatalog c : Catalogs.all()) {
            SettingsCatalog.Found f = c.find(key);
            if (f != null) {
                return f;
            }
        }
        return null;
    }

    private static String read(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL: " + what);
        }
    }
}
