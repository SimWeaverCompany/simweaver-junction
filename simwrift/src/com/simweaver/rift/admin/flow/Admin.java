package com.simweaver.rift.admin.flow;

import com.simweaver.common.config.SettingsFile;
import com.simweaver.common.config.SimwPaths;
import com.simweaver.common.config.catalog.Setting;
import com.simweaver.common.config.catalog.SettingsCatalog;
import com.simweaver.rift.admin.Site;
import com.simweaver.rift.admin.check.CheckContext;
import com.simweaver.rift.admin.check.CheckRunner;
import com.simweaver.rift.admin.check.Code;
import com.simweaver.rift.admin.check.Finding;
import com.simweaver.rift.admin.check.Findings;
import com.simweaver.rift.admin.files.Backups;
import com.simweaver.rift.admin.files.ChangeSet;
import com.simweaver.rift.admin.term.Terminal;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * 0.14.7: what the wizard's parts share: the terminal, the site, the backups, catalog-driven questions, and the
 * check and restart advice after writing.
 */
public final class Admin {

    public final Terminal t;
    /** The site; read again ({@link #refresh}) after server settings were written. */
    public Site site;
    public final Backups backups;

    public Admin(Terminal t, Site site) {
        this.t = t;
        this.site = site;
        this.backups = new Backups(site.root, site.etc);
    }

    public ChangeSet changes() {
        return new ChangeSet(site::show);
    }

    /** The server settings file the wizard changes: the configuration folder's (etcdir's when it has one). */
    public Path serverSettingsFile() {
        Path moved = SimwPaths.etcAbsolute().resolve("server.root.settings");
        if (SimwPaths.isMoved() && Files.isRegularFile(moved)) {
            return moved;
        }
        return site.root.resolve(SimwPaths.DEFAULT_ETC).resolve("server.root.settings").toAbsolutePath().normalize();
    }

    /** A settings file as it is now (empty when it does not exist). */
    public static SettingsFile read(Path f) throws IOException {
        return SettingsFile.read(f);
    }

    // ---- questions from the catalog ---------------------------------------------------------------------

    /** The help of a setting: what it does, its values, its default, where the guide has it. */
    static String help(Setting s) {
        StringBuilder b = new StringBuilder(s.help() == null ? s.key() : s.help());
        if (!s.choices().isEmpty()) {
            b.append("\nValues: ").append(String.join(", ", s.choices()));
        }
        if (s.defaultValue() != null && !s.defaultValue().isEmpty()) {
            b.append("\nDefault: ").append(s.defaultValue()).append(" (answer - for the default)");
        }
        if (s.doc() != null) {
            b.append("\nGuide: ").append(s.doc().startsWith("install") ? "install and configuration guide, section "
                    + s.doc().substring("install".length()).trim() : "junction.md, section " + s.doc().replaceAll("^\\D+", ""));
        }
        b.append("\nKey: ").append(s.key());
        return b.toString();
    }

    /**
     * Asks for a setting's value in a settings file and changes the file.
     *
     * @param key      the key (as written in the file)
     * @param catalog  where its setting is
     * @param question the question; null: the setting's help text
     * @return true when the file changed
     */
    public boolean askSetting(SettingsFile f, SettingsCatalog catalog, String key, String question) {
        boolean changed = askSetting0(f, catalog, key, question);
        SettingsCatalog.Found found = catalog.find(key);
        if (changed && found != null && !found.setting.isPattern()) {
            for (String old : found.setting.aliases()) {
                if (old.indexOf('<') < 0) {
                    f.remove(old);                  // the older name would only confuse: the current one wins
                }
            }
        }
        return changed;
    }

    private boolean askSetting0(SettingsFile f, SettingsCatalog catalog, String key, String question) {
        SettingsCatalog.Found found = catalog.find(key);
        if (found == null) {
            throw new IllegalArgumentException(key + " is not in the " + catalog.name() + " catalog");
        }
        Setting s = found.setting;
        String q = question == null ? (s.help() == null ? key : s.help()) : question;
        String now = f.get(key);
        String def = s.defaultValue();
        if (s.kind() == Setting.Kind.BOOL) {
            boolean cur = bool(now != null ? now : def, false);
            String a = t.ask(q + " (y/n)", cur ? "y" : "n", help(s), x -> bool(x, null) == null ? "y or n" : null);
            if (a == null) {
                return set(f, key, null);
            }
            Boolean b = bool(a, null);
            boolean v = b == null ? cur : b;
            String value = Boolean.toString(v);
            if (now == null && def != null && bool(def, false) == v) {
                return false;                                   // the default, not written
            }
            return set(f, key, value);
        }
        String shown = now != null ? now : def;
        if (s.kind() == Setting.Kind.SECRET) {
            String a = t.password(q, now != null && !now.isEmpty());
            return a == null ? false : set(f, key, a);
        }
        String a = t.ask(q + (s.choices().isEmpty() ? "" : " (" + String.join(", ", s.choices()) + ")"), shown, help(s), s::check);
        if (a == null) {
            return set(f, key, null);
        }
        if (now == null && a.equals(def)) {
            return false;
        }
        return set(f, key, a);
    }

    /** Sets (or with null removes) a key; true when the file changed. */
    public static boolean set(SettingsFile f, String key, String value) {
        if (value == null) {
            return f.remove(key);
        }
        return f.set(key, value);
    }

    static Boolean bool(String v, Boolean def) {
        if (v == null) {
            return def;
        }
        String l = v.trim().toLowerCase(Locale.ROOT);
        if (Arrays.asList("true", "t", "yes", "y", "on", "1", "enabled", "enable", "j", "ja").contains(l)) {
            return Boolean.TRUE;
        }
        if (Arrays.asList("false", "f", "no", "n", "off", "0", "disabled", "disable", "nej").contains(l)) {
            return Boolean.FALSE;
        }
        return def;
    }

    // ---- after writing ----------------------------------------------------------------------------------

    /** Reads the settings again (after the wizard wrote them). */
    public void refresh() {
        site = site.reread();
    }

    /** The site's settings as the server would read them now (after a write). */
    public CheckContext freshContext() {
        refresh();
        return new CheckContext(site, false);
    }

    /** Runs the check for some parts and prints its findings (not the fine lines). */
    public Findings checkAfter(String... parts) {
        CheckContext ctx = freshContext();
        Findings f = CheckRunner.standard().run(ctx, new LinkedHashSet<String>(Arrays.asList(parts)));
        List<Finding> shown = new ArrayList<Finding>();
        for (Finding x : f.all()) {
            if (x.code.severity != Code.Severity.INFO) {
                shown.add(x);
            }
        }
        if (shown.isEmpty()) {
            t.ok("Check: " + f.summary() + ".");
        } else {
            t.warn("Check: " + f.summary() + ":");
            for (Finding x : shown) {
                t.println("    " + x.code.severity + " " + x.code.id + (x.where().isEmpty() ? "" : " " + x.where()) + ": " + x.text);
            }
        }
        return f;
    }

    /** Says that server settings take effect at the next start, and how to restart. */
    public void restartNote() {
        Site.Running r = site.running();
        if (r == null) {
            t.println("The server uses them when it starts.");
            return;
        }
        t.warn("The server runs" + (r.pid > 0 ? " (process " + r.pid + ")" : "") + ": it uses these settings after a restart.");
        t.println("  " + restartCommand());
    }

    /** How the server is restarted here, as far as the wizard can tell. */
    String restartCommand() {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
        if (windows) {
            return "Restart: the Windows service (Services, or: <service>.exe restart), or stop and start run.bat.";
        }
        if (Files.isRegularFile(java.nio.file.Paths.get("/.dockerenv"))) {
            return "Restart: docker restart <container>  (or docker compose restart).";
        }
        for (String unit : Collections.singletonList("simweaver-junction")) {
            if (Files.exists(java.nio.file.Paths.get("/etc/systemd/system/" + unit + ".service"))
                    || Files.exists(java.nio.file.Paths.get("/lib/systemd/system/" + unit + ".service"))) {
                return "Restart: sudo systemctl restart " + unit;
            }
        }
        return "Restart: sudo systemctl restart simweaver-junction (the Linux service), or stop and start run.sh.";
    }

    /** Offers to undo the newest change. */
    public void undo() throws IOException {
        List<String> last = backups.last();
        if (last.isEmpty()) {
            t.println("There is nothing to undo.");
            return;
        }
        t.println("The last change:");
        for (String l : last) {
            t.println("  " + l.replace('\t', ' '));
        }
        if (t.yesNo("Undo it?", false)) {
            for (String l : backups.undoLast()) {
                t.ok(l);
            }
        }
    }
}
