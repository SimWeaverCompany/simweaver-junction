package com.simweaver.rift.admin.flow;

import com.simweaver.common.config.SettingsFile;
import com.simweaver.common.config.SimwProperties;
import com.simweaver.common.config.SiteFolders;
import com.simweaver.common.config.catalog.Catalogs;
import com.simweaver.common.config.catalog.Setting;
import com.simweaver.rift.admin.check.CheckContext;
import com.simweaver.rift.admin.files.ChangeSet;
import com.simweaver.rift.admin.term.Terminal;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

/**
 * 0.14.7: the Rift datasources part of the wizard ({@code etc/datasources}): the configurations and their state, a
 * new one from a delivered sample or from scratch, editing one, turning one off (renamed {@code .off}) and on,
 * removing one (to the backup). A running server reads the folder again when it lists the configurations.
 */
public final class DatasourceFlow {

    static final String SUFFIX = ".datasource.settings";
    static final List<String> STANDARDS = Arrays.asList("IEEE1516-2010", "IEEE1516-2025", "DIS6", "DIS7", "CDIS");
    static final List<String> STANDARD_LABELS = Arrays.asList("HLA Evolved (IEEE 1516-2010)", "HLA 4 (IEEE 1516-2025)",
            "DIS 6", "DIS 7", "C-DIS");

    private final Admin a;
    private final Terminal t;

    public DatasourceFlow(Admin a) {
        this.a = a;
        this.t = a.t;
    }

    Path dir() {
        return new CheckContext(a.site, false).datasourceDir();
    }

    /** The files of the folder that the server reads, and those laid aside (off). */
    List<Path> files(boolean off) throws IOException {
        List<Path> r = new ArrayList<Path>();
        if (!Files.isDirectory(dir())) {
            return r;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir())) {
            for (Path f : ds) {
                String n = f.getFileName().toString();
                if (Files.isRegularFile(f) && SiteFolders.isLaidAside(n) == off && !n.startsWith(".")) {
                    r.add(f);
                }
            }
        }
        Collections.sort(r);
        return r;
    }

    public void run() throws IOException {
        while (true) {
            t.heading("Rift datasources: " + a.site.show(dir()));
            CheckContext ctx = new CheckContext(a.site, false);
            List<CheckContext.DatasourceFile> list = ctx.datasources();
            if (list.isEmpty()) {
                t.println("  no configurations");
            }
            int w = 20;
            for (CheckContext.DatasourceFile d : list) {
                w = Math.max(w, d.file.getFileName().toString().length());
            }
            for (Path f : files(true)) {
                w = Math.max(w, f.getFileName().toString().length());
            }
            for (CheckContext.DatasourceFile d : list) {
                t.println("  " + pad(d.file.getFileName().toString(), w) + "  "
                        + (d.skipped != null ? "SKIPPED: " + d.skipped : d.name + ", " + d.standard + where(d.props, d.standard)));
            }
            for (Path f : files(true)) {
                t.println("  " + pad(f.getFileName().toString(), w) + "  off");
            }
            t.println();
            String k;
            try {
                k = t.menu("Choose", Arrays.asList("1", "2", "3", "4", "5", "u", "q"), Arrays.asList(
                        "New, from a delivered sample", "New, from scratch", "Edit one", "Turn one off or on",
                        "Remove one (it goes to the backup)", "Undo the last change", "Back to the main menu"));
            } catch (Terminal.Back | Terminal.Quit e) {
                return;
            }
            try {
                switch (k) {
                    case "1":
                        fromSample();
                        break;
                    case "2":
                        fromScratch();
                        break;
                    case "3":
                        edit();
                        break;
                    case "4":
                        toggle();
                        break;
                    case "5":
                        remove();
                        break;
                    case "u":
                        a.undo();
                        break;
                    default:
                        return;
                }
            } catch (Terminal.Back | Terminal.Quit e) {
                // back to the list; nothing written
            }
        }
    }

    static String pad(String s, int n) {
        StringBuilder b = new StringBuilder(s);
        while (b.length() < n) {
            b.append(' ');
        }
        return b.toString();
    }

    static String where(SimwProperties p, String standard) {
        if ("IEEE1516-2010".equals(standard) || "IEEE1516-2025".equals(standard)) {
            String fed = p.getString("datasource.hla.federation", "").trim();
            return fed.isEmpty() ? "" : ", federation " + fed;
        }
        return ", port " + p.getString("datasource.dis.port", "3000").trim() + ", exercise " + p.getString("datasource.dis.exid", "1").trim();
    }

    /** A file name from a configuration name: hla3-blue.datasource.settings. */
    static String fileName(String name) {
        String b = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "-").replaceAll("^-+|-+$", "");
        return (b.isEmpty() ? "datasource" : b) + SUFFIX;
    }

    private List<String> names() {
        List<String> r = new ArrayList<String>();
        for (CheckContext.DatasourceFile d : new CheckContext(a.site, false).datasources()) {
            if (d.name != null) {
                r.add(d.name.toLowerCase(Locale.ROOT));
            }
        }
        return r;
    }

    private String askName(String current) {
        List<String> taken = names();
        return t.require("Name (shown on the Rift page)", current, "The configuration's name, datasource.name.",
                x -> taken.contains(x.toLowerCase(Locale.ROOT)) ? "there is a configuration named " + x + " already" : null);
    }

    private Path askFile(String name) {
        String f = t.require("File name", fileName(name), "In " + a.site.show(dir()) + "; it ends with " + SUFFIX + ".", x -> {
            if (!x.endsWith(SUFFIX) || x.contains("/") || x.contains("\\")) {
                return "a file name ending with " + SUFFIX;
            }
            return Files.exists(dir().resolve(x)) ? x + " exists already" : null;
        });
        return dir().resolve(f);
    }

    private void fromSample() throws IOException {
        Path samples = a.site.program.resolve(SiteFolders.TEMPLATES).resolve("datasources");
        List<Path> list = new ArrayList<Path>();
        if (Files.isDirectory(samples)) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(samples, "*" + SUFFIX)) {
                for (Path f : ds) {
                    list.add(f);
                }
            }
        }
        if (list.isEmpty()) {
            t.warn("The program folder has no samples (" + samples + ").");
            return;
        }
        Collections.sort(list);
        List<String> labels = new ArrayList<String>();
        for (Path f : list) {
            SimwProperties p = new SimwProperties();
            p.load(f);
            labels.add(ServerFlow.pad(f.getFileName().toString()) + "  " + p.getString("datasource.standard", "?").toUpperCase(Locale.ROOT)
                    + where(p, p.getString("datasource.standard", "").toUpperCase(Locale.ROOT)));
        }
        int c = t.choose("Which sample", labels, -1);
        SettingsFile f = SettingsFile.read(list.get(c));
        String name = askName(f.get("datasource.name") + "-2");
        f.set("datasource.name", name);
        Path target = askFile(name);
        questions(f, f.get("datasource.standard").toUpperCase(Locale.ROOT).replace("C-DIS", "CDIS"));
        save(target, f);
    }

    private void fromScratch() throws IOException {
        int s = t.choose("Standard", STANDARD_LABELS, -1);
        String std = STANDARDS.get(s);
        String name = askName(null);
        Path target = askFile(name);
        SettingsFile f = SettingsFile.parse("# " + name + ": made by the setup wizard on " + LocalDate.now() + "\n"
                + "# The keys: install and configuration guide, section 2.2.\n");
        f.set("datasource.name", name);
        f.set("datasource.standard", std.toLowerCase(Locale.ROOT));
        f.set("datasource.hla.foms", std.equals("IEEE1516-2025") ? "RPR_FOM_v2.0_Link16_1516-2025.xml" : "RPR_FOM_v2.0_Link16_1516-2010.xml");
        if (std.startsWith("IEEE")) {
            f.set("datasource.hla.lsd", "default");
        } else {
            f.set("datasource.dis.interface", "0.0.0.0");
            f.set("datasource.dis.port", std.equals("CDIS") ? "3100" : "3000");
            f.set("datasource.dis.exid", "1");
        }
        questions(f, std);
        save(target, f);
    }

    /** The main questions of a standard. */
    private void questions(SettingsFile f, String std) {
        if (std.startsWith("IEEE")) {
            a.askSetting(f, Catalogs.DATASOURCE, "datasource.hla.federation", "The federation to join (the page can choose another)");
            a.askSetting(f, Catalogs.DATASOURCE, "datasource.hla.lsd", "RTI connection (LSD), ;-separated choices, the first the default");
            a.askSetting(f, Catalogs.DATASOURCE, "datasource.hla.foms", "FOM modules, ;-separated (or dynamic: the federation's own)");
        } else {
            t.println("This computer's interfaces: " + interfaces());
            a.askSetting(f, Catalogs.DATASOURCE, "datasource.dis.interface", "Interface (address or name; 0.0.0.0: all; a multicast group: 239.1.2.3@eth0)");
            a.askSetting(f, Catalogs.DATASOURCE, "datasource.dis.port", "UDP port");
            a.askSetting(f, Catalogs.DATASOURCE, "datasource.dis.exid", "Exercise id");
        }
    }

    /** "eth0 10.0.0.5, lo 127.0.0.1". */
    static String interfaces() {
        List<String> r = new ArrayList<String>();
        try {
            for (Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces(); e != null && e.hasMoreElements(); ) {
                NetworkInterface n = e.nextElement();
                if (!n.isUp()) {
                    continue;
                }
                for (Enumeration<InetAddress> ad = n.getInetAddresses(); ad.hasMoreElements(); ) {
                    InetAddress x = ad.nextElement();
                    if (x instanceof Inet4Address) {
                        r.add(n.getName() + " " + x.getHostAddress());
                    }
                }
            }
        } catch (IOException e) {
            // none to show
        }
        return r.isEmpty() ? "(none found)" : String.join(", ", r);
    }

    private void save(Path target, SettingsFile f) throws IOException {
        ChangeSet cs = a.changes();
        cs.edit(target, f, false);
        if (cs.confirmAndWrite(t, a.backups)) {
            after();
        }
    }

    private void after() {
        a.checkAfter("datasources");
        t.println("A running server reads the configurations again when the Rift page lists them.");
    }

    private Path pick(boolean includeOff, String question) throws IOException {
        List<Path> list = files(false);
        if (includeOff) {
            list.addAll(files(true));
        }
        if (list.isEmpty()) {
            t.println("There are no configurations.");
            throw new Terminal.Back();
        }
        List<String> labels = new ArrayList<String>();
        for (Path f : list) {
            labels.add(f.getFileName().toString() + (SiteFolders.isLaidAside(f.getFileName().toString()) ? "  (off)" : ""));
        }
        return list.get(t.choose(question, labels, -1));
    }

    private void edit() throws IOException {
        Path file = pick(false, "Which configuration");
        SettingsFile f = SettingsFile.read(file);
        String std = f.get("datasource.standard") == null ? "" : f.get("datasource.standard").toUpperCase(Locale.ROOT).replace("C-DIS", "CDIS");
        List<Setting> keys = new ArrayList<Setting>();
        for (Setting s : Catalogs.DATASOURCE.all()) {
            String k = s.key();
            if (s.isInternal() || s.isPattern()) {
                continue;
            }
            boolean hla = std.startsWith("IEEE");
            if (k.startsWith("datasource.hla.") && !hla && !k.equals("datasource.hla.foms")
                    || k.startsWith("datasource.dis.") && hla
                    || k.startsWith("datasource.cdis.") && !std.equals("CDIS")
                    || k.startsWith("datasource.comms.") && !hla) {
                continue;
            }
            keys.add(s);
        }
        String before = f.text();
        while (true) {
            List<String> labels = new ArrayList<String>();
            for (Setting s : keys) {
                String v = f.get(s.key());
                labels.add(ServerFlow.pad(s.key().substring("datasource.".length())) + "  "
                        + (v == null ? "(" + (s.defaultValue() == null || s.defaultValue().isEmpty() ? "not set" : s.defaultValue()) + ")" : v));
            }
            labels.add(f.text().equals(before) ? "Done (no changes)" : "Done: show and write the changes");
            int c;
            try {
                c = t.choose("Which setting", labels, labels.size() - 1);
            } catch (Terminal.Back e) {
                c = labels.size() - 1;
            }
            if (c == labels.size() - 1) {
                break;
            }
            try {
                if (keys.get(c).key().equals("datasource.name")) {
                    String n = t.require("Name", f.get("datasource.name"), null, null);
                    f.set("datasource.name", n);
                } else {
                    a.askSetting(f, Catalogs.DATASOURCE, keys.get(c).key(), null);
                }
            } catch (Terminal.Back e) {
                // the list again
            }
        }
        if (!f.text().equals(before)) {
            save(file, f);
        }
    }

    private void toggle() throws IOException {
        Path file = pick(true, "Which configuration");
        String n = file.getFileName().toString();
        boolean off = SiteFolders.isLaidAside(n);
        Path to;
        if (off) {
            if (!n.toLowerCase(Locale.ROOT).endsWith(".off")) {
                t.warn(n + " is laid aside by its name; rename it yourself to use it.");
                return;
            }
            to = file.resolveSibling(n.substring(0, n.length() - 4));
        } else {
            to = file.resolveSibling(n + ".off");
        }
        if (Files.exists(to)) {
            t.error(a.site.show(to) + " exists already.");
            return;
        }
        ChangeSet cs = a.changes();
        cs.rename(file, to);
        if (cs.confirmAndWrite(t, a.backups)) {
            after();
        }
    }

    private void remove() throws IOException {
        Path file = pick(true, "Which configuration");
        ChangeSet cs = a.changes();
        cs.remove(file);
        if (cs.confirmAndWrite(t, a.backups)) {
            after();
        }
    }
}
