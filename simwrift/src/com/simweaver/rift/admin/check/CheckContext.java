package com.simweaver.rift.admin.check;

import com.simweaver.common.config.SettingsFile;
import com.simweaver.common.config.SimwPaths;
import com.simweaver.common.config.SimwProperties;
import com.simweaver.common.config.catalog.Setting;
import com.simweaver.common.config.catalog.SettingsCatalog;
import com.simweaver.junction.config.ConfigLoader;
import com.simweaver.rift.admin.Site;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 0.14.7: what the checks share: the site, whether they may probe (bind ports, resolve names), and what more than
 * one check needs, read once (the Junction configurations, the settings files).
 */
public final class CheckContext {

    public final Site site;
    /** {@code --probe}: the checks may bind ports and resolve host names. Off by default: a check only reads. */
    public final boolean probe;
    /** The running server on the site, or null; read once. */
    public final Site.Running running;
    public final Instant now = Instant.now();

    private ConfigLoader.Result junctions;
    private com.simweaver.j2j.config.J2jConfig j2j;
    private List<DatasourceFile> datasources;
    private final Map<String, String> fomProblems = new java.util.HashMap<String, String>();

    public CheckContext(Site site, boolean probe) {
        this.site = site;
        this.probe = probe;
        this.running = site.running();
    }

    public SimwProperties settings() {
        return site.settings;
    }

    /** The Junction configurations as the server reads them; null when the folder does not exist. */
    public ConfigLoader.Result junctions() {
        if (junctions == null) {
            Path dir = site.junctionsDir();
            if (!Files.isDirectory(dir)) {
                return null;
            }
            junctions = new ConfigLoader(dir.toFile(), site.root.toFile()).load();
        }
        return junctions;
    }

    /** One file of the datasource folder, as the server reads it. */
    public static final class DatasourceFile {
        public final Path file;
        public final SimwProperties props;
        /** {@code datasource.name}, or null. */
        public final String name;
        /** {@code datasource.standard} in upper case (C-DIS as CDIS), or null. */
        public final String standard;
        /** Why the server skips the file, or null when it is used. */
        public final String skipped;

        DatasourceFile(Path file, SimwProperties props, String name, String standard, String skipped) {
            this.file = file;
            this.props = props;
            this.name = name;
            this.standard = standard;
            this.skipped = skipped;
        }

        public boolean isHla() {
            return "IEEE1516-2010".equals(standard) || "IEEE1516-2025".equals(standard);
        }
    }

    /** The datasource folder. */
    public Path datasourceDir() {
        return SimwPaths.etc("datasources").toAbsolutePath().normalize();
    }

    /** The files of the datasource folder, sorted, as {@link com.simweaver.rift.DatasourceManager} reads them. */
    public List<DatasourceFile> datasources() {
        if (datasources != null) {
            return datasources;
        }
        List<DatasourceFile> r = new ArrayList<DatasourceFile>();
        Path dir = datasourceDir();
        if (Files.isDirectory(dir)) {
            List<Path> files = new ArrayList<Path>();
            try (java.nio.file.DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
                for (Path f : ds) {
                    if (Files.isRegularFile(f) && Files.isReadable(f)
                            && !com.simweaver.common.config.SiteFolders.isLaidAside(f.getFileName().toString())) {
                        files.add(f);
                    }
                }
            } catch (IOException e) {
                // an unreadable folder: no files
            }
            java.util.Collections.sort(files);
            for (Path f : files) {
                SimwProperties p = new SimwProperties();
                String skipped = null;
                try {
                    p.load(f);
                } catch (IOException | RuntimeException e) {
                    skipped = "it cannot be read: " + e.getMessage();
                }
                String name = p.hasValue("datasource.name") ? p.getString("datasource.name").trim() : null;
                String std = p.hasValue("datasource.standard") ? p.getString("datasource.standard").trim().toUpperCase(java.util.Locale.ROOT) : null;
                if ("C-DIS".equals(std)) {
                    std = "CDIS";
                }
                if (skipped == null && name == null) {
                    skipped = "it has no datasource.name";
                } else if (skipped == null && std == null) {
                    skipped = "it has no datasource.standard";
                } else if (skipped == null && !java.util.Arrays.asList("IEEE1516-2010", "IEEE1516-2025", "DIS6", "DIS7", "CDIS").contains(std)) {
                    skipped = "datasource.standard " + p.getString("datasource.standard").trim() + " is not IEEE1516-2010, IEEE1516-2025, DIS6, DIS7 or CDIS";
                }
                r.add(new DatasourceFile(f, p, name, std, skipped));
            }
        }
        datasources = r;
        return r;
    }

    /**
     * Whether a FOM (its modules, in merge order) can be read; null when it can, else why not. Each FOM is read
     * once.
     */
    public String fomProblem(List<String> modules, boolean hla4) {
        String key = (hla4 ? "4|" : "3|") + String.join("|", modules);
        if (fomProblems.containsKey(key)) {
            return fomProblems.get(key);
        }
        String problem = null;
        try {
            if (hla4) {
                com.simweaver.common.iem.InformationExchangeModel.fromHla4(modules);
            } else {
                com.simweaver.common.iem.InformationExchangeModel.fromHlaEvolved(modules);
            }
        } catch (Exception e) {
            problem = e.getMessage() == null ? e.toString() : e.getMessage();
        }
        fomProblems.put(key, problem);
        return problem;
    }

    /** The J2J member list file. */
    public Path j2jNetworkFile() {
        return SimwPaths.etc("j2j", "network.settings").toAbsolutePath().normalize();
    }

    /** The J2J key file. */
    public Path j2jKeyFile() {
        return SimwPaths.etc("j2j", "network.key").toAbsolutePath().normalize();
    }

    /** The J2J configuration as the server reads it (also when J2J is off: then without members). */
    public com.simweaver.j2j.config.J2jConfig j2j() {
        if (j2j == null) {
            j2j = com.simweaver.j2j.config.J2jConfig.load(site.settings, j2jNetworkFile(), j2jKeyFile());
        }
        return j2j;
    }

    /**
     * The server settings files that were read, in the order read: the site's {@code etc/server.root.settings},
     * then the {@code etcdir} folder's when it is another one.
     */
    public List<Path> serverSettingsFiles() {
        List<Path> r = new ArrayList<Path>();
        Path own = site.root.resolve(SimwPaths.DEFAULT_ETC).resolve("server.root.settings");
        if (Files.isReadable(own)) {
            r.add(own);
        }
        if (SimwPaths.isMoved()) {
            Path moved = SimwPaths.etcAbsolute().resolve("server.root.settings");
            if (Files.isReadable(moved) && !moved.normalize().equals(own.normalize())) {
                r.add(moved);
            }
        }
        return r;
    }

    /** The codes a settings file's keys are checked with (null: that kind of finding is not made). */
    public static final class KeyCodes {
        final Code unknown;
        final Code oldName;
        final Code badValue;
        final Code commandLineOnly;
        final Code twice;
        final Code unreadable;

        public KeyCodes(Code unknown, Code oldName, Code badValue, Code commandLineOnly, Code twice, Code unreadable) {
            this.unreadable = unreadable;
            this.unknown = unknown;
            this.oldName = oldName;
            this.badValue = badValue;
            this.commandLineOnly = commandLineOnly;
            this.twice = twice;
        }
    }

    /**
     * Checks every key of a settings file against a catalog: unknown keys (with the nearest known one), older
     * names, values the setting does not take, command-line-only settings, keys set twice.
     *
     * @return the file as read, or null when it cannot be read (said with {@code codes.unreadable})
     */
    public SettingsFile checkKeys(Findings out, Path file, SettingsCatalog catalog, KeyCodes codes) {
        SettingsFile sf;
        try {
            sf = SettingsFile.read(file);
            sf.entries();
        } catch (IOException | RuntimeException e) {
            out.add(codes.unreadable, site.show(file), 0, null, site.show(file) + " cannot be read: " + e.getMessage());
            return null;
        }
        String shown = site.show(file);
        Map<String, SettingsFile.Entry> last = new LinkedHashMap<String, SettingsFile.Entry>();
        for (SettingsFile.Entry e : sf.entries()) {
            SettingsFile.Entry before = last.put(e.key, e);
            if (before != null && codes.twice != null) {
                out.add(codes.twice, shown, before.line(), e.key,
                        e.key + " is set again on line " + e.line() + ": this line has no effect", "Remove one of the lines");
            }
        }
        for (SettingsFile.Entry e : last.values()) {
            SettingsCatalog.Found f = catalog.find(e.key);
            if (f == null) {
                if (codes.unknown != null) {
                    String near = catalog.suggest(e.key);
                    out.add(codes.unknown, shown, e.line(), e.key, e.key + " is not a known setting"
                            + (near == null ? "" : " (did you mean " + near + "?)"));
                }
                continue;
            }
            Setting s = f.setting;
            if (s.isCommandLineOnly() && codes.commandLineOnly != null) {
                out.add(codes.commandLineOnly, shown, e.line(), e.key, e.key + " works only on the command line (--" + e.key + ")");
                continue;
            }
            if (f.oldName != null && codes.oldName != null) {
                String now = currentName(e.key, f);
                out.add(codes.oldName, shown, e.line(), e.key, e.key + " is an older name of " + now, "Write it " + now);
            }
            String problem = s.check(e.value);
            if (problem != null && codes.badValue != null) {
                out.add(codes.badValue, shown, e.line(), e.key, e.key + ": " + problem
                        + (s.defaultValue() == null || s.defaultValue().isEmpty() ? "" : " (the default is " + s.defaultValue() + ")"));
            }
        }
        return sf;
    }

    /**
     * The current name of a key written with an older one, with the key's own variable parts:
     * {@code junction.talk.enabled} → {@code junction.comms.enabled}. When the names do not line up, the
     * setting's name as the catalog has it.
     */
    static String currentName(String key, SettingsCatalog.Found f) {
        Setting s = f.setting;
        String alias = null;
        for (String a : s.aliases()) {
            Setting t = Setting.text(a);
            if (s.isRest()) {
                t.rest();
            }
            if (a.equals(f.as) || a.indexOf('<') >= 0 && t.matches(f.as)) {
                alias = a;
                break;
            }
        }
        if (alias == null) {
            return s.key();
        }
        String[] ks = key.split("\\.", -1);
        String[] as = f.as.split("\\.", -1);
        String[] al = alias.split("\\.", -1);
        String[] sk = s.key().split("\\.", -1);
        int off = ks.length - as.length;
        if (off < 0 || al.length != sk.length || as.length < al.length || as.length > al.length && !s.isRest()) {
            return s.key();
        }
        String[] r = ks.clone();
        for (int i = 0; i < al.length; i++) {
            boolean va = al[i].startsWith("<");
            boolean vs = sk[i].startsWith("<");
            if (va != vs) {
                return s.key();
            }
            if (!va && !al[i].equals(sk[i])) {
                r[off + i] = sk[i];
            }
        }
        return String.join(".", r);
    }
}
