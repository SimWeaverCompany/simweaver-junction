package com.simweaver.rift.admin.flow;

import com.simweaver.common.config.SettingsFile;
import com.simweaver.common.config.SimwPaths;
import com.simweaver.common.config.SimwProperties;
import com.simweaver.common.config.catalog.Catalogs;
import com.simweaver.common.config.catalog.Setting;
import com.simweaver.common.rest.auth.ApiAuth;
import com.simweaver.common.rest.auth.ApiTokens;
import com.simweaver.common.tls.PemImport;
import com.simweaver.common.tls.ServerKeyStore;
import com.simweaver.rift.admin.check.MapCheck;
import com.simweaver.rift.admin.files.ChangeSet;
import com.simweaver.rift.admin.term.Terminal;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 0.14.7: the server settings part of the wizard: the web port, HTTPS (a new key of the server's own, or a
 * certificate of one's own from a key store or PEM files), logs and syslog, access (API authentication, the first
 * token, MCP), Junction and Infra, maps, and every other setting of the catalog. The changes collect until
 * "Write"; then they are shown, written with a backup, and checked.
 */
public final class ServerFlow {

    static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault());

    private final Admin a;
    private final Terminal t;
    private Path file;
    private SettingsFile sf;
    private String original;
    private ChangeSet extra;
    /** Tokens made in this round: shown once the token file is written. */
    private final Map<String, String> newTokens = new LinkedHashMap<String, String>();

    public ServerFlow(Admin a) {
        this.a = a;
        this.t = a.t;
    }

    private void load() throws IOException {
        file = a.serverSettingsFile();
        sf = SettingsFile.read(file);
        original = sf.text();
        extra = a.changes();
        newTokens.clear();
    }

    boolean pending() {
        return !sf.text().equals(original) || !extra.isEmpty();
    }

    /** The value a key has for the server now: this file's, else what the settings read gave, else the default. */
    String value(String key) {
        String v = sf.get(key);
        if (v != null) {
            return v;
        }
        if (a.site.settings.isSet(key) && !fromThisFile(a.site.settings.getSource(key))) {
            return a.site.settings.getString(key);       // from the other settings file (etcdir) or the command line
        }
        Setting s = Catalogs.SERVER.setting(key);
        return s == null ? null : s.defaultValue();
    }

    private boolean fromThisFile(String source) {
        if (source == null || SimwProperties.RUNTIME_SOURCE.equals(source)) {
            return false;
        }
        try {
            return Paths.get(source).toAbsolutePath().normalize().equals(file.toAbsolutePath().normalize());
        } catch (RuntimeException e) {
            return false;
        }
    }

    boolean on(String key) {
        Boolean b = Admin.bool(value(key), Boolean.FALSE);
        return b;
    }

    public void run() throws IOException {
        load();
        t.heading("Server settings: " + a.site.show(file));
        while (true) {
            List<String> keys = Arrays.asList("1", "2", "3", "4", "5", "6", "7", "w", "u", "q");
            List<String> labels = Arrays.asList(
                    pad("Web port") + value("webserver.port"),
                    pad("HTTPS") + httpsSummary(),
                    pad("Logs and syslog") + value("logdir") + ", syslog " + (on("syslog.enabled") ? value("syslog.protocol") + " to " + value("syslog.host") : "off"),
                    pad("Access") + "API authentication " + (on("api.auth.enabled") ? "on" : "off") + ", MCP " + (on("mcp.enabled") ? "on" : "off"),
                    pad("Junction and Infra") + "Junction " + (on("junction.enabled") ? "on" : "off")
                            + ", Infra " + (on("infra.enabled") ? "on" : "off"),
                    pad("Maps") + (on("map.enabled") ? "on" + (value("map.default") == null || value("map.default").isEmpty() ? "" : ", default " + value("map.default")) : "off"),
                    "More settings (every setting, with help)",
                    pending() ? "Write the changes" : "Write the changes (none yet)",
                    "Undo the last change",
                    pending() ? "Back to the main menu (the changes are not written)" : "Back to the main menu");
            t.println();
            String k;
            try {
                k = t.menu("Choose", keys, labels);
            } catch (Terminal.Back | Terminal.Quit e) {
                k = "q";
            }
            try {
                switch (k) {
                    case "1":
                        port();
                        break;
                    case "2":
                        https();
                        break;
                    case "3":
                        logs();
                        break;
                    case "4":
                        access();
                        break;
                    case "5":
                        junction();
                        break;
                    case "6":
                        maps();
                        break;
                    case "7":
                        more();
                        break;
                    case "w":
                        write();
                        break;
                    case "u":
                        if (pending()) {
                            t.warn("Write or leave the changes first.");
                        } else {
                            a.undo();
                            load();
                        }
                        break;
                    default:
                        if (!pending() || t.yesNo("Leave without writing the changes?", false)) {
                            return;
                        }
                }
            } catch (Terminal.Back e) {
                // back to this menu; what was answered so far stays
            } catch (Terminal.Quit e) {
                if (!pending() || t.yesNo("Leave server settings without writing the changes?", false)) {
                    return;
                }
            }
        }
    }

    public static String pad(String s) {
        StringBuilder b = new StringBuilder(s);
        while (b.length() < 20) {
            b.append(' ');
        }
        return b.toString();
    }

    private void write() throws IOException {
        if (!sf.text().equals(original)) {
            extra.edit(file, sf, secretIn(sf));
        }
        if (extra.confirmAndWrite(t, a.backups)) {
            for (Map.Entry<String, String> e : newTokens.entrySet()) {
                showToken(t, e.getKey(), e.getValue());
            }
            a.checkAfter("server");
            a.restartNote();
            load();
        } else {
            extra = a.changes();      // the settings stay as answered; the files made for them are dropped
            newTokens.clear();
            original = SettingsFile.read(file).text();
            if (!sf.text().equals(original)) {
                t.println("(The answers are kept: \"Write\" offers them again.)");
            }
        }
    }

    /** Whether a settings file holds a password (other than the default): then only the server's account may read it. */
    static boolean secretIn(SettingsFile f) {
        for (String k : new String[] {"webserver.keystore.pwd", "j2j.fallback.keystorepwd", "syslog.tls.truststorepassword"}) {
            String v = f.get(k);
            if (v != null && !v.trim().isEmpty() && !v.trim().equals("password")) {
                return true;
            }
        }
        return false;
    }

    // ---- 1 port ------------------------------------------------------------------------------------------

    private void port() {
        t.heading("Web port");
        if (a.askSetting(sf, Catalogs.SERVER, "webserver.port", "HTTPS port of the Web UI and the REST API")) {
            int p = Integer.parseInt(value("webserver.port").trim());
            if (a.site.running() == null) {
                String busy = busy(p);
                if (busy != null) {
                    t.warn("Port " + p + " cannot be opened now: " + busy);
                }
            }
            if (p < 1024 && System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux")) {
                t.warn("Below 1024 the server needs the right to bind it (install guide: CAP_NET_BIND_SERVICE).");
            }
        }
    }

    static String busy(int port) {
        try (ServerSocket s = new ServerSocket()) {
            s.bind(new InetSocketAddress(port));
            return null;
        } catch (IOException e) {
            return e.getMessage();
        }
    }

    // ---- 2 HTTPS -----------------------------------------------------------------------------------------

    Path keyStorePath() {
        return SimwPaths.site(value("webserver.keystore.path") == null ? ServerKeyStore.defaultPath().toString() : value("webserver.keystore.path"));
    }

    Path defaultKeyStore() {
        return SimwPaths.site(ServerKeyStore.defaultPath().toString());
    }

    /** The certificate in a key store, or null. */
    static X509Certificate[] chain(Path ks, char[] pwd) {
        try {
            KeyStore k = ServerKeyStore.load(ks, pwd);
            for (Enumeration<String> e = k.aliases(); e.hasMoreElements(); ) {
                String al = e.nextElement();
                if (k.isKeyEntry(al)) {
                    Certificate[] c = k.getCertificateChain(al);
                    if (c != null && c.length > 0) {
                        X509Certificate[] x = new X509Certificate[c.length];
                        for (int i = 0; i < c.length; i++) {
                            x[i] = (X509Certificate) c[i];
                        }
                        return x;
                    }
                }
            }
        } catch (Exception e) {
            return null;
        }
        return null;
    }

    static List<String> names(X509Certificate c) {
        List<String> r = new ArrayList<String>();
        try {
            Collection<List<?>> sans = c.getSubjectAlternativeNames();
            if (sans != null) {
                for (List<?> s : sans) {
                    if (s.size() >= 2 && s.get(1) instanceof String) {
                        r.add((String) s.get(1));
                    }
                }
            }
        } catch (Exception e) {
            // none
        }
        return r;
    }

    static String describe(X509Certificate c) {
        String subject = c.getSubjectX500Principal().getName();
        boolean self = subject.equals(c.getIssuerX500Principal().getName());
        return subject + (self ? ", self-signed" : ", issued by " + c.getIssuerX500Principal().getName())
                + ", valid until " + DAY.format(c.getNotAfter().toInstant());
    }

    private String httpsSummary() {
        Path ks = keyStorePath();
        if (!Files.isRegularFile(ks) && !extra.files().contains(ks.toAbsolutePath().normalize())) {
            return a.site.show(ks) + " (made at the first start)";
        }
        if (extra.files().contains(ks.toAbsolutePath().normalize())) {
            return a.site.show(ks) + " (new, not written yet)";
        }
        X509Certificate[] c = chain(ks, value("webserver.keystore.pwd").toCharArray());
        if (c == null) {
            return a.site.show(ks) + " (cannot be opened with the password)";
        }
        String subject = c[0].getSubjectX500Principal().getName();
        return (subject.contains("SimWeaver Junction") ? "the server's own key" : subject) + ", until " + DAY.format(c[0].getNotAfter().toInstant());
    }

    private void https() throws IOException {
        t.heading("HTTPS");
        Path ks = keyStorePath();
        char[] pwd = value("webserver.keystore.pwd").toCharArray();
        if (Files.isRegularFile(ks)) {
            X509Certificate[] c = chain(ks, pwd);
            if (c != null) {
                t.println("Now: " + a.site.show(ks) + ": " + describe(c[0]));
                t.println("     names: " + String.join(", ", names(c[0])));
            } else {
                t.warn("Now: " + a.site.show(ks) + " cannot be opened with webserver.keystore.pwd.");
            }
        } else {
            t.println("Now: no key store yet; the server makes " + a.site.show(ks) + " when it starts.");
        }
        int choice = t.choose("What should the server use", Arrays.asList(
                "keep it",
                "a new key of the server's own (self-signed), with the names you give",
                "a certificate of your own from a PKCS12 (.p12, .pfx) or JKS file",
                "a certificate of your own from PEM files (certificate, key, CA chain)"), 0);
        switch (choice) {
            case 1:
                newOwnKey();
                break;
            case 2:
                keyStoreFile();
                break;
            case 3:
                pem();
                break;
            default:
                break;
        }
    }

    private void newOwnKey() throws IOException {
        t.println("The certificate always has localhost, this computer's name and its addresses. Give more names");
        t.println("(the name in the browsers' address bar, a DNS alias, a NAT address), ;-separated.");
        a.askSetting(sf, Catalogs.SERVER, "webserver.tls.san", "More names and addresses");
        Path target = defaultKeyStore();
        Path tmpDir = Files.createTempDirectory("simw-key");
        try {
            Path tmp = tmpDir.resolve("server.p12");
            String pwd = value("webserver.keystore.pwd");
            ServerKeyStore.Result r = ServerKeyStore.ensure(tmp, pwd.toCharArray(), value("webserver.tls.san") == null ? "" : value("webserver.tls.san"));
            extra.bytes(target, Files.readAllBytes(tmp), true);
            if (sf.has("webserver.keystore.path") && !SimwPaths.site(sf.get("webserver.keystore.path")).equals(target)) {
                sf.remove("webserver.keystore.path");
            }
            t.ok("A new key for " + String.join(", ", r.names) + " (SHA-256 " + r.fingerprint + ").");
            t.println("Browsers that trusted the old certificate ask again: the fingerprint is new.");
        } finally {
            deleteTree(tmpDir);
        }
    }

    private void keyStoreFile() {
        String p = t.require("The key store file (.p12, .pfx or .jks)", null, "A PKCS12 or JKS file with the server's key and its certificate chain.",
                x -> Files.isRegularFile(SimwPaths.site(x)) ? null : SimwPaths.site(x) + " not found");
        Path f = SimwPaths.site(p);
        String pwd = t.password("Its password", false);
        X509Certificate[] c = chain(f, pwd.toCharArray());
        if (c == null) {
            t.error("It cannot be opened with that password, or it holds no key with a certificate.");
            return;
        }
        t.println("  " + describe(c[0]));
        t.println("  names: " + String.join(", ", names(c[0])));
        t.println("  " + (c.length == 1 ? "no CA certificates with it" : (c.length - 1) + " CA certificate" + (c.length == 2 ? "" : "s") + " with it"));
        if (!t.yesNo("Use it?", true)) {
            return;
        }
        Path abs = f.toAbsolutePath().normalize();
        Admin.set(sf, "webserver.keystore.path", abs.startsWith(a.site.root) ? a.site.show(abs) : abs.toString());
        Admin.set(sf, "webserver.keystore.pwd", pwd);
        t.println("The server's account must be able to read " + f + ".");
    }

    private void pem() throws IOException {
        t.println("The files as the CA delivered them: the certificate, the private key and the CA's chain");
        t.println("(in one file or several). The key must not be encrypted.");
        String list = t.require("PEM files, ;-separated", null, "e.g. /etc/ssl/junction.crt;/etc/ssl/junction.key;/etc/ssl/ca-chain.pem",
                x -> {
                    for (String s : x.split(";")) {
                        if (!s.trim().isEmpty() && !Files.isRegularFile(SimwPaths.site(s.trim()))) {
                            return SimwPaths.site(s.trim()) + " not found";
                        }
                    }
                    return null;
                });
        List<Path> files = new ArrayList<Path>();
        for (String s : list.split(";")) {
            if (!s.trim().isEmpty()) {
                files.add(SimwPaths.site(s.trim()));
            }
        }
        String pwd = t.password("A password for the key store (Enter: a random one)", false);
        if (pwd.isEmpty()) {
            byte[] r = new byte[18];
            new SecureRandom().nextBytes(r);
            pwd = Base64.getUrlEncoder().withoutPadding().encodeToString(r);
        }
        Path tmpDir = Files.createTempDirectory("simw-pem");
        try {
            Path tmp = tmpDir.resolve("server.p12");
            PemImport.Result r;
            try {
                r = PemImport.toPkcs12(files, tmp, pwd.toCharArray());
            } catch (PemImport.ImportException e) {
                t.error(e.getMessage());
                return;
            }
            t.println("  " + describe(r.certificate) + ", " + r.keyAlgorithm + " key");
            t.println("  names: " + String.join(", ", names(r.certificate)));
            t.println("  " + (r.chain.size() <= 1 ? "no CA certificates with it" : (r.chain.size() - 1) + " CA certificate"
                    + (r.chain.size() == 2 ? "" : "s") + " with it"));
            for (String w : r.warnings) {
                t.warn(w);
            }
            if (!t.yesNo("Use it?", true)) {
                return;
            }
            Path target = defaultKeyStore();
            extra.bytes(target, Files.readAllBytes(tmp), true);
            sf.remove("webserver.keystore.path");
            Admin.set(sf, "webserver.keystore.pwd", pwd);
            t.ok("It becomes " + a.site.show(target) + " (with the password in " + a.site.show(file) + ", which only the server's account may then read).");
        } finally {
            deleteTree(tmpDir);
        }
    }

    static void deleteTree(Path p) throws IOException {
        if (!Files.exists(p)) {
            return;
        }
        try (java.util.stream.Stream<Path> s = Files.walk(p)) {
            List<Path> all = new ArrayList<Path>();
            s.forEach(all::add);
            java.util.Collections.reverse(all);
            for (Path x : all) {
                Files.deleteIfExists(x);
            }
        }
    }

    // ---- 3 logs ------------------------------------------------------------------------------------------

    private void logs() {
        t.heading("Logs and syslog");
        a.askSetting(sf, Catalogs.SERVER, "logdir", "The log folder (relative: in the site)");
        a.askSetting(sf, Catalogs.SERVER, "syslog.enabled", "Also send the log to a syslog server");
        if (!on("syslog.enabled")) {
            return;
        }
        if (value("syslog.host") == null || value("syslog.host").isEmpty()) {
            Admin.set(sf, "syslog.host", t.require("The syslog server's name or address", null, null, null));
        } else {
            a.askSetting(sf, Catalogs.SERVER, "syslog.host", "The syslog server's name or address");
        }
        a.askSetting(sf, Catalogs.SERVER, "syslog.protocol", "Protocol");
        if ("tls".equalsIgnoreCase(value("syslog.protocol")) && !sf.has("syslog.port")) {
            Admin.set(sf, "syslog.port", "6514");
        }
        a.askSetting(sf, Catalogs.SERVER, "syslog.port", "Port");
        a.askSetting(sf, Catalogs.SERVER, "syslog.format", "Format");
        a.askSetting(sf, Catalogs.SERVER, "syslog.level", "Lowest level sent");
        if ("tls".equalsIgnoreCase(value("syslog.protocol"))) {
            a.askSetting(sf, Catalogs.SERVER, "syslog.tls.truststore", "The CA certificate of the syslog server (.jks or .p12; empty: Java's)");
            if (value("syslog.tls.truststore") != null && !value("syslog.tls.truststore").isEmpty()) {
                a.askSetting(sf, Catalogs.SERVER, "syslog.tls.truststorepassword", "Its password");
            }
        }
    }

    // ---- 4 access ----------------------------------------------------------------------------------------

    private void access() throws IOException {
        t.heading("Access");
        a.askSetting(sf, Catalogs.SERVER, "api.auth.enabled", "Require an API token for /api and a sign-in for the Web UI");
        if (on("api.auth.enabled")) {
            SimwProperties p = new SimwProperties();
            p.set("api.auth.tokens", value("api.auth.tokens"));
            Path tf = ApiAuth.tokenFile(p, a.site.root);
            int valid = 0;
            if (Files.isRegularFile(tf)) {
                for (ApiTokens.Token k : new ApiTokens(tf).tokens()) {
                    if (!k.expiredAt(java.time.Instant.now())) {
                        valid++;
                    }
                }
            }
            if (valid == 0 && newTokens.isEmpty()) {
                t.warn("There is no valid token yet: nobody could use the API or sign in.");
                if (t.yesNo("Make the first token now?", true)) {
                    TokenFlow.Made m = new TokenFlow(a).make(extra, tf);
                    if (m != null) {
                        newTokens.put(m.name, m.token);
                        t.println("The token is shown when the changes are written.");
                    }
                }
            } else {
                t.println(valid + " valid token" + (valid == 1 ? "" : "s") + " in " + a.site.show(tf) + " (part 6 of the main menu manages them).");
            }
            a.askSetting(sf, Catalogs.SERVER, "api.auth.origins", "More origins whose pages may change things (a reverse proxy), ;-separated");
        }
        a.askSetting(sf, Catalogs.SERVER, "mcp.enabled", "Tools for AI assistants at /api/mcp");
        if (on("mcp.enabled") && !on("api.auth.enabled")) {
            a.askSetting(sf, Catalogs.SERVER, "mcp.allowremotewithoutauth", "Without API authentication, also answer other computers");
        }
    }

    static void showToken(Terminal t, String name, String token) {
        t.println();
        t.ok("New API token '" + name + "':");
        t.println();
        t.println("    " + token);
        t.println();
        t.println("Copy it now: it is not stored anywhere and cannot be shown again.");
    }

    // ---- 5 Junction and Infra ----------------------------------------------------------------------------

    private void junction() {
        t.heading("Junction and Infra");
        a.askSetting(sf, Catalogs.SERVER, "junction.enabled", "Run Junction gateways");
        if (on("junction.enabled") || value("junction.enabled") == null) {
            a.askSetting(sf, Catalogs.SERVER, "junction.datasourceconfigs", "Show each gateway endpoint as a datasource configuration");
        }
        a.askSetting(sf, Catalogs.SERVER, "infra.enabled", "The Infra page (DIS exercises and HLA federations)");
        if (on("infra.enabled")) {
            a.askSetting(sf, Catalogs.SERVER, "infra.hla.mom", "Ask each joined federation's MOM about its federates");
        }
    }

    // ---- 6 maps ------------------------------------------------------------------------------------------

    private void maps() {
        t.heading("Maps");
        a.askSetting(sf, Catalogs.SERVER, "map.enabled", "The map view");
        if (!on("map.enabled")) {
            return;
        }
        SimwProperties p = new SimwProperties();
        for (String k : new String[] {"map.file", "map.files", "map.dir"}) {
            if (value(k) != null) {
                p.set(k, value(k));
            }
        }
        Set<String> ids = MapCheck.mapIds(p, a.site.root.toFile());
        if (ids.isEmpty()) {
            t.warn("No maps found: put each map in a folder of its own in " + a.site.show(a.site.root.resolve("maps/raster"))
                    + " (install guide 2.4); the map shows a grid until then.");
            return;
        }
        t.println("Maps found: " + String.join(", ", ids));
        if (value("map.file") != null && !value("map.file").isEmpty()) {
            t.println("map.file is set (" + value("map.file") + "): it is the default map.");
            return;
        }
        List<String> opts = new ArrayList<String>(ids);
        opts.add(0, "the first one (no default set)");
        String cur = value("map.default");
        int def = cur == null || cur.isEmpty() ? 0 : Math.max(0, opts.indexOf(cur));
        int c = t.choose("The map shown first", opts, def);
        Admin.set(sf, "map.default", c == 0 ? null : opts.get(c));
    }

    // ---- 7 more ------------------------------------------------------------------------------------------

    private void more() {
        Map<String, List<Setting>> groups = new LinkedHashMap<String, List<Setting>>();
        for (Setting s : Catalogs.SERVER.all()) {
            if (s.isInternal() || s.isCommandLineOnly() || s.isPattern()) {
                continue;
            }
            String g = s.key().indexOf('.') < 0 ? "general" : s.key().substring(0, s.key().indexOf('.'));
            groups.computeIfAbsent(g, x -> new ArrayList<Setting>()).add(s);
        }
        while (true) {
            t.heading("More settings");
            List<String> names = new ArrayList<String>(groups.keySet());
            int g;
            try {
                g = t.choose("Which group (< back)", names, -1);
            } catch (Terminal.Back e) {
                return;
            }
            List<Setting> list = groups.get(names.get(g));
            while (true) {
                List<String> lines = new ArrayList<String>();
                for (Setting s : list) {
                    String v = sf.get(s.key());
                    lines.add(pad(s.key()) + "  " + (v == null ? "(" + (s.defaultValue() == null || s.defaultValue().isEmpty() ? "not set" : s.defaultValue()) + ")"
                            : ChangeSetMask.mask(s.key(), v)));
                }
                int c;
                try {
                    c = t.choose("Which setting (< back)", lines, -1);
                } catch (Terminal.Back e) {
                    break;
                }
                try {
                    a.askSetting(sf, Catalogs.SERVER, list.get(c).key(), null);
                } catch (Terminal.Back e) {
                    // back to the list
                }
            }
        }
    }

    /** Values of secrets are not shown in lists. */
    static final class ChangeSetMask {
        static String mask(String key, String v) {
            String k = key.toLowerCase(Locale.ROOT);
            return k.contains("pwd") || k.contains("password") || k.contains("secret") ? "********" : v;
        }
    }
}
