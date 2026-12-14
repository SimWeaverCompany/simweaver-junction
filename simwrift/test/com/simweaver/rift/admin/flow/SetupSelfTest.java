package com.simweaver.rift.admin.flow;

import com.simweaver.common.config.SettingsFile;
import com.simweaver.common.config.SimwProperties;
import com.simweaver.common.config.SiteFolders;
import com.simweaver.common.rest.auth.ApiTokens;
import com.simweaver.common.tls.ServerKeyStore;
import com.simweaver.rift.Server;
import com.simweaver.rift.admin.SetupCommand;
import com.simweaver.rift.admin.Site;
import com.simweaver.rift.admin.files.Backups;
import com.simweaver.rift.admin.files.ChangeSet;
import com.simweaver.rift.admin.term.Terminal;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * 0.14.7: the setup wizard, answered from a script: each part writes what it showed, keeps the rest of the files
 * as they were, makes a backup that undo puts back, and writes nothing when the admin leaves.
 *
 * <pre>java -cp out/classes:out/test com.simweaver.rift.admin.flow.SetupSelfTest   (from the repository root)</pre>
 */
public final class SetupSelfTest {

    private static final Path PROGRAM = Paths.get("simwrift/rtdir").toAbsolutePath().normalize();
    private static final List<Path> TEMP = new ArrayList<Path>();
    private static int checks;
    private static int failures;
    private static String lastOutput = "";

    private SetupSelfTest() {
    }

    public static void main(String[] args) throws Exception {
        if (!Files.isDirectory(PROGRAM.resolve("etc.dist"))) {
            System.out.println("run from the repository root (needs simwrift/rtdir/etc.dist)");
            System.exit(1);
        }
        changeSet();
        port();
        leaveWritesNothing();
        back();
        newOwnKey();
        pem();
        access();
        tokens();
        datasources();
        more();
        mainMenu();
        TEMP.forEach(SetupSelfTest::delete);
        System.out.println(checks + " checks, " + failures + " failures");
        System.exit(failures == 0 ? 0 : 1);
    }

    // ---- helpers ------------------------------------------------------------------------------------

    private static Path site() throws IOException {
        Path root = Files.createTempDirectory("simw-setup-").toRealPath();
        TEMP.add(root);
        SiteFolders.seed(PROGRAM, root.resolve("etc"));
        ServerKeyStore.ensure(root.resolve("etc/tls/server.p12"), "password".toCharArray(), "");
        return root;
    }

    private static Site load(Path root) {
        String[] args = {"--root=" + root};
        SimwProperties p = Server.readSettings(PROGRAM, root, args);
        return new Site(PROGRAM, root, "root", p, args);
    }

    /** Runs a part of the wizard with these answers (one per line); returns what it printed. */
    private static String wizard(Path root, String part, String... answers) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(b, true, "UTF-8");
        Terminal t = new Terminal(new BufferedReader(new StringReader(String.join("\n", answers) + "\n")), out, null, false);
        new SetupCommand(t, load(root)).run(part);
        lastOutput = b.toString("UTF-8");
        return lastOutput;
    }

    private static String read(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    private static List<String> diffLines(String a, String b) {
        List<String> x = new ArrayList<String>(Arrays.asList(a.split("\n", -1)));
        List<String> y = new ArrayList<String>(Arrays.asList(b.split("\n", -1)));
        List<String> r = new ArrayList<String>();
        for (String l : y) {
            if (!x.remove(l)) {
                r.add("+" + l);
            }
        }
        for (String l : x) {
            r.add("-" + l);
        }
        return r;
    }

    // ---- scenarios ----------------------------------------------------------------------------------

    private static void changeSet() throws IOException {
        Path root = site();
        Path f = root.resolve("etc/server.root.settings");
        String before = read(f);
        ChangeSet cs = new ChangeSet(p -> root.relativize(p).toString());
        SettingsFile sf = SettingsFile.read(f);
        sf.set("webserver.port", "9443");
        sf.set("webserver.keystore.pwd", "topsecret");
        cs.edit(f, sf, true);
        List<String> d = cs.describe();
        check("diff: the old line, then the new one", d.indexOf("  - webserver.port=8843") >= 0
                && d.indexOf("  - webserver.port=8843") + 1 == d.indexOf("  + webserver.port=9443"));
        check("diff: no password shown", d.stream().noneMatch(l -> l.contains("topsecret")));
        Backups backups = new Backups(root, root.resolve("etc"));
        Path bdir = cs.write(backups);
        check("written", read(f).contains("webserver.port=9443"));
        check("only the changed lines differ", diffLines(before, read(f)).size() == 3 || diffLines(before, read(f)).size() == 2);
        check("backup of the old file", read(bdir.resolve("etc/server.root.settings")).equals(before));
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            check("a file with a password: rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(f)).equals("rw-------"));
        }
        check("undo puts it back", !backups.undoLast().isEmpty() && read(f).equals(before));
        check("undo removes its backup", backups.list().isEmpty());
        // a new file and its undo; a rename and its undo
        Path n = root.resolve("etc/datasources/new.datasource.settings");
        cs.text(n, "datasource.name=New\n", false);
        cs.write(backups);
        check("a new file", Files.isRegularFile(n));
        backups.undoLast();
        check("undo removes a new file", !Files.exists(n));
        Path s = root.resolve("etc/datasources/dis6.datasource.settings");
        cs.rename(s, s.resolveSibling("dis6.datasource.settings.off"));
        cs.write(backups);
        backups.undoLast();
        check("undo renames back", Files.isRegularFile(s));
        // at most KEEP backups
        for (int i = 0; i < Backups.KEEP + 3; i++) {
            cs.text(n, "datasource.name=N" + i + "\n", false);
            cs.write(backups);
        }
        check("at most " + Backups.KEEP + " backups", backups.list().size() == Backups.KEEP);
    }

    private static void port() throws IOException {
        Path root = site();
        Path f = root.resolve("etc/server.root.settings");
        String before = read(f);
        wizard(root, "server", "1", "9443", "w", "y", "q");
        String after = read(f);
        check("server: the port is written", after.contains("webserver.port=9443") && !after.contains("webserver.port=8843"));
        check("server: every other line kept", diffLines(before, after).size() == 2);
        check("server: the check runs after writing", lastOutput.contains("Check: "));
        check("server: says when it takes effect", lastOutput.contains("when it starts"));
        Backups b = new Backups(root, root.resolve("etc"));
        check("server: a backup", b.list().size() == 1);
        wizard(root, "server", "u", "y", "q");
        check("server: undo from the menu", read(f).equals(before));
    }

    private static void leaveWritesNothing() throws IOException {
        Path root = site();
        Path f = root.resolve("etc/server.root.settings");
        String before = read(f);
        wizard(root, "server", "1", "9443", "q", "y");
        check("leaving writes nothing", read(f).equals(before));
        wizard(root, "server", "1", "9443", "w", "n", "q", "y");
        check("no to the preview writes nothing", read(f).equals(before));
        wizard(root, "server", "1", "q", "y");
        check("q in a question writes nothing", read(f).equals(before));
        // the end of the input: as q
        wizard(root, "server", "1", "9443");
        check("the end of the input writes nothing", read(f).equals(before));
    }

    private static void back() throws IOException {
        Path root = site();
        Path f = root.resolve("etc/server.root.settings");
        String before = read(f);
        wizard(root, "server", "3", "<", "w", "q");
        check("< goes back to the menu, nothing changed", read(f).equals(before) && lastOutput.contains("no changes"));
        wizard(root, "server", "1", "?", "<", "q");
        check("? shows the help", lastOutput.contains("Default: 8843") && lastOutput.contains("install and configuration guide, section 2.1"));
    }

    private static void newOwnKey() throws IOException {
        Path root = site();
        Path ks = root.resolve("etc/tls/server.p12");
        byte[] before = Files.readAllBytes(ks);
        wizard(root, "server", "2", "2", "junction.example.org", "w", "y", "q");
        check("HTTPS: a new key", !Arrays.equals(before, Files.readAllBytes(ks)));
        X509Certificate[] c = ServerFlow.chain(ks, "password".toCharArray());
        check("HTTPS: with the name given", c != null && ServerFlow.names(c[0]).contains("junction.example.org"));
        check("HTTPS: the name in the settings", read(root.resolve("etc/server.root.settings")).contains("webserver.tls.san=junction.example.org"));
        check("HTTPS: the old key in the backup", new Backups(root, root.resolve("etc")).list().size() == 1);
    }

    private static String pem(String type, byte[] der) {
        String b = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der);
        return "-----BEGIN " + type + "-----\n" + b + "\n-----END " + type + "-----\n";
    }

    private static void pem() throws Exception {
        Path root = site();
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(256);
        KeyPair kp = g.generateKeyPair();
        java.lang.reflect.Method m = ServerKeyStore.class.getDeclaredMethod("certificate", KeyPair.class, String.class, List.class);
        m.setAccessible(true);
        X509Certificate cert = (X509Certificate) m.invoke(null, kp, "ops.example.org", Collections.singletonList("ops.example.org"));
        Path crt = root.resolve("ops.crt");
        Path key = root.resolve("ops.key");
        Files.write(crt, pem("CERTIFICATE", cert.getEncoded()).getBytes(StandardCharsets.US_ASCII));
        Files.write(key, pem("PRIVATE KEY", kp.getPrivate().getEncoded()).getBytes(StandardCharsets.US_ASCII));
        wizard(root, "server", "2", "4", crt + ";" + key, "", "y", "w", "y", "q");
        Path ks = root.resolve("etc/tls/server.p12");
        SettingsFile sf = SettingsFile.read(root.resolve("etc/server.root.settings"));
        String pwd = sf.get("webserver.keystore.pwd");
        check("PEM: a random password", pwd != null && pwd.length() >= 20);
        X509Certificate[] c = ServerFlow.chain(ks, pwd.toCharArray());
        check("PEM: the key store holds the certificate", c != null && c[0].equals(cert));
        check("PEM: warns that no CA certificates came with it", lastOutput.contains("CA"));
        check("PEM: the password is not shown", !lastOutput.contains(pwd));
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            check("PEM: settings and key store rw-------",
                    PosixFilePermissions.toString(Files.getPosixFilePermissions(root.resolve("etc/server.root.settings"))).equals("rw-------")
                            && PosixFilePermissions.toString(Files.getPosixFilePermissions(ks)).equals("rw-------"));
        }
    }

    private static void access() throws IOException {
        Path root = site();
        wizard(root, "server", "4", "y", "y", "first", "", "", "", "n", "w", "y", "q");
        Path tf = root.resolve("etc/auth/api-tokens.settings");
        check("access: API authentication on", read(root.resolve("etc/server.root.settings")).contains("api.auth.enabled=true"));
        check("access: the first token's hash in the token file", Files.isRegularFile(tf) && new ApiTokens(tf).tokens().size() == 1);
        java.util.regex.Matcher mt = java.util.regex.Pattern.compile("swt_[A-Za-z0-9_-]{43}").matcher(lastOutput);
        check("access: the token shown once, after writing", mt.find() && lastOutput.indexOf(mt.group()) > lastOutput.indexOf("Written"));
        check("access: the token is valid", mt.find(0) && new ApiTokens(tf).match(mt.group()) != null);
    }

    private static void tokens() throws IOException {
        Path root = site();
        Path tf = root.resolve("etc/auth/api-tokens.settings");
        wizard(root, "tokens", "1", "ops", "2099-12-31", "wall screen", "y", "q");
        check("tokens: made", Files.isRegularFile(tf) && new ApiTokens(tf).tokens().size() == 1
                && "2099-12-31".equals(String.valueOf(new ApiTokens(tf).tokens().get(0).expires())));
        wizard(root, "tokens", "1", "ops", "second", "", "", "y", "q");
        check("tokens: a name in use is refused", lastOutput.contains("there is a token named ops already") && new ApiTokens(tf).tokens().size() == 2);
        wizard(root, "tokens", "2", "1", "y", "q");
        List<ApiTokens.Token> left = new ApiTokens(tf).tokens();
        check("tokens: revoked", left.size() == 1 && left.get(0).name().equals("second"));
        wizard(root, "tokens", "3", "y", "q");
        check("tokens: authentication on", read(root.resolve("etc/server.root.settings")).contains("api.auth.enabled=true"));
    }

    private static List<String> datasourceFiles(Path root) throws IOException {
        List<String> r = new ArrayList<String>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(root.resolve("etc/datasources"))) {
            for (Path p : ds) {
                r.add(p.getFileName().toString());
            }
        }
        Collections.sort(r);
        return r;
    }

    private static int index(Path root, String name, boolean withOff) throws IOException {
        List<String> on = new ArrayList<String>();
        List<String> off = new ArrayList<String>();
        for (String n : datasourceFiles(root)) {
            (SiteFolders.isLaidAside(n) ? off : on).add(n);
        }
        if (withOff) {
            on.addAll(off);
        }
        return on.indexOf(name) + 1;
    }

    private static void datasources() throws IOException {
        Path root = site();
        Path dir = root.resolve("etc/datasources");
        wizard(root, "datasources", "2", "4", "My DIS", "", "", "3001", "7", "y", "q");
        Path mine = dir.resolve("my-dis.datasource.settings");
        SettingsFile f = SettingsFile.read(mine);
        check("datasources: new from scratch", "My DIS".equals(f.get("datasource.name")) && "dis7".equals(f.get("datasource.standard"))
                && "3001".equals(f.get("datasource.dis.port")) && "7".equals(f.get("datasource.dis.exid")));
        check("datasources: checked after writing", lastOutput.contains("Check: "));

        wizard(root, "datasources", "2", "4", "My DIS", "x", "q");
        check("datasources: a name in use is refused", lastOutput.contains("there is a configuration named My DIS already"));

        wizard(root, "datasources", "1", "2", "", "", "", "", "", "y", "q");
        check("datasources: from a sample", Files.isRegularFile(dir.resolve("dis6-2.datasource.settings"))
                && "DIS6-2".equals(SettingsFile.read(dir.resolve("dis6-2.datasource.settings")).get("datasource.name")));
        check("datasources: the sample's comments kept", read(dir.resolve("dis6-2.datasource.settings")).startsWith("#"));

        int i = index(root, "my-dis.datasource.settings", false);
        wizard(root, "datasources", "3", String.valueOf(i), "5", "3002", "8", "y", "q");
        check("datasources: edited", "3002".equals(SettingsFile.read(mine).get("datasource.dis.port")));

        wizard(root, "datasources", "4", String.valueOf(index(root, "my-dis.datasource.settings", true)), "y", "q");
        Path off = dir.resolve("my-dis.datasource.settings.off");
        check("datasources: turned off", Files.isRegularFile(off) && !Files.exists(mine));
        check("datasources: the server does not read it", lastOutput.matches("(?s).*my-dis\\.datasource\\.settings\\.off +off.*"));
        wizard(root, "datasources", "4", String.valueOf(index(root, "my-dis.datasource.settings.off", true)), "y", "q");
        check("datasources: on again", Files.isRegularFile(mine) && !Files.exists(off));

        wizard(root, "datasources", "5", String.valueOf(index(root, "my-dis.datasource.settings", true)), "y", "q");
        check("datasources: removed", !Files.exists(mine));
        wizard(root, "datasources", "u", "y", "q");
        check("datasources: undo puts it back", Files.isRegularFile(mine));
    }

    private static void more() throws IOException {
        Path root = site();
        // the groups in catalog order: find "map" and in it "map.threads"
        List<String> groups = new ArrayList<String>();
        List<String> inMap = new ArrayList<String>();
        for (com.simweaver.common.config.catalog.Setting s : com.simweaver.common.config.catalog.Catalogs.SERVER.all()) {
            if (s.isInternal() || s.isCommandLineOnly() || s.isPattern()) {
                continue;
            }
            String g = s.key().indexOf('.') < 0 ? "general" : s.key().substring(0, s.key().indexOf('.'));
            if (!groups.contains(g)) {
                groups.add(g);
            }
            if (g.equals("map")) {
                inMap.add(s.key());
            }
        }
        wizard(root, "server", "7", String.valueOf(groups.indexOf("map") + 1), String.valueOf(inMap.indexOf("map.threads") + 1), "4", "<", "<",
                "w", "y", "q");
        check("more settings: map.threads", "4".equals(SettingsFile.read(root.resolve("etc/server.root.settings")).get("map.threads")));
        wizard(root, "server", "7", String.valueOf(groups.indexOf("map") + 1), String.valueOf(inMap.indexOf("map.threads") + 1), "lots", "<", "<", "<",
                "q");
        check("more settings: a bad value is refused", lastOutput.contains("'lots' is not a whole number"));
    }

    private static void mainMenu() throws IOException {
        Path root = site();
        wizard(root, "", "2", "", "3", "", "q");
        check("main menu: the check", lastOutput.contains("Summary: "));
        check("main menu: Junction gateways come later", lastOutput.contains("later release"));
        check("main menu: the site", lastOutput.contains("Site:    " + root));
        check("main menu: ASCII only", lastOutput.chars().allMatch(c -> c < 128));
        check("user-facing text never says talk", !lastOutput.toLowerCase(java.util.Locale.ROOT).contains("talk"));
    }

    static void delete(Path p) {
        try (Stream<Path> s = Files.walk(p)) {
            s.sorted(Comparator.reverseOrder()).forEach(x -> x.toFile().delete());
        } catch (IOException e) {
            // a temp folder
        }
    }

    private static void check(String what, boolean ok) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL " + what);
            System.out.println("---- output:\n" + lastOutput.substring(Math.max(0, lastOutput.length() - 2500)));
        }
    }
}
