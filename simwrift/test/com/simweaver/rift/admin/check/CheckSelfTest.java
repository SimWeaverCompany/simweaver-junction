package com.simweaver.rift.admin.check;

import com.simweaver.common.config.SimwPaths;
import com.simweaver.common.config.SimwProperties;
import com.simweaver.common.config.SiteFolders;
import com.simweaver.common.rest.Jsons;
import com.simweaver.common.tls.ServerKeyStore;
import com.simweaver.rift.admin.Site;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * 0.14.7: the configuration check ({@code --check}). Each scenario makes a site from the program's {@code etc.dist},
 * breaks one thing and expects its finding code; a fresh site has no errors; every code is made by some scenario
 * (except the few listed in {@link #NOT_MADE_HERE}, which need a running server, a full disk, a CA or another
 * account).
 *
 * <pre>java -cp out/classes:out/test com.simweaver.rift.admin.check.CheckSelfTest   (from the repository root)</pre>
 */
public final class CheckSelfTest {

    /** Codes this test cannot bring about, and why. */
    static final List<String> NOT_MADE_HERE = Arrays.asList(
            "FLD-001",      // a site the test's account cannot write (root writes everything)
            "FLD-003",      // a running server
            "FLD-004",      // a nearly full disk
            "FLD-007",      // a log folder that cannot be written (root)
            "TLS-002",      // a key store with certificates only
            "TLS-003", "TLS-004", "TLS-005",   // certificates with chosen validity
            "TLS-007",      // a CA-signed certificate (PemImportSelfTest makes such chains with openssl)
            "TLS-008",      // a weak RSA key
            "SET-006",      // a port another program holds (racy in a test)
            "J2J-003",      // DNS
            "JNC-002",      // a Junction file that cannot be read (root reads everything)
            "LOG-002");     // syslog over TLS to a real collector

    private static final Path PROGRAM = Paths.get("simwrift/rtdir").toAbsolutePath().normalize();
    private static final Set<String> MADE = new TreeSet<String>();
    private static final List<Path> TEMP = new java.util.ArrayList<Path>();
    private static int checks;
    private static int failures;

    private CheckSelfTest() {
    }

    public static void main(String[] args) throws Exception {
        if (!Files.isDirectory(PROGRAM.resolve("etc.dist"))) {
            System.out.println("run from the repository root (needs simwrift/rtdir/etc.dist)");
            System.exit(1);
        }
        fresh();
        folders();
        serverSettings();
        ports();
        https();
        security();
        maps();
        junctions();
        datasources();
        j2j();
        rti();
        crash();
        report();
        everyCode();
        TEMP.forEach(CheckSelfTest::delete);
        System.out.println(checks + " checks, " + failures + " failures");
        System.exit(failures == 0 ? 0 : 1);
    }

    // ---- a site -------------------------------------------------------------------------------------

    private static Path temp() throws IOException {
        Path p = Files.createTempDirectory("simw-check-").toRealPath();
        TEMP.add(p);
        return p;
    }

    /** A new site: etc from etc.dist and the server's own key store. */
    private static Path site() throws IOException {
        Path root = temp();
        SiteFolders.seed(PROGRAM, root.resolve("etc"));
        ServerKeyStore.ensure(root.resolve("etc/tls/server.p12"), "password".toCharArray(), "");
        return root;
    }

    /** Appends lines to a file of the site (made when missing). */
    private static void append(Path root, String file, String... lines) throws IOException {
        Path f = root.resolve(file);
        Files.createDirectories(f.getParent());
        Files.write(f, (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private static void write(Path root, String file, String... lines) throws IOException {
        Path f = root.resolve(file);
        Files.createDirectories(f.getParent());
        Files.write(f, (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
    }

    /** The site as the server reads it (etc/server.root.settings, etcdir), and its context. */
    private static CheckContext context(Path root, boolean probe) throws IOException {
        SimwProperties p = new SimwProperties();
        Path own = root.resolve("etc/server.root.settings");
        if (Files.isReadable(own)) {
            p.load(own);
        }
        String etcdir = p.getString("etcdir", "").trim();
        Path etc = etcdir.isEmpty() ? root.resolve("etc") : root.resolve(etcdir);
        boolean moved = !etc.normalize().equals(root.resolve("etc").normalize());
        if (moved && Files.isReadable(etc.resolve("server.root.settings"))) {
            p.load(etc.resolve("server.root.settings"));
        }
        SimwPaths.setFolders(PROGRAM, root, etc, moved);
        return new CheckContext(new Site(PROGRAM, root, "root", p, new String[] {"--root=" + root}), probe);
    }

    private static Findings check(Path root) throws IOException {
        return CheckRunner.standard().run(context(root, false), Collections.<String>emptySet());
    }

    private static void expect(String what, Findings f, Code c) {
        boolean has = f.has(c);
        if (has) {
            MADE.add(c.id);
        }
        check(what + " (" + c.id + ")", has);
        if (!has) {
            for (Finding x : f.all()) {
                System.out.println("      found: " + x);
            }
        }
    }

    private static void none(String what, Findings f, Code c) {
        check(what + " (no " + c.id + ")", !f.has(c));
        if (f.has(c)) {
            for (Finding x : f.of(c)) {
                System.out.println("      found: " + x);
            }
        }
    }

    // ---- scenarios ----------------------------------------------------------------------------------

    private static void fresh() throws IOException {
        Path root = site();
        Findings f = check(root);
        check("a fresh site has no errors", f.count(Code.Severity.ERROR) == 0);
        for (Finding x : f.all()) {
            if (x.code.severity == Code.Severity.ERROR) {
                System.out.println("      " + x);
            }
        }
        check("a fresh site: every server setting known", !f.has(Codes.SET_UNKNOWN) && !f.has(Codes.SET_BAD_VALUE));
        check("a fresh site: every sample gateway and kit key known", !f.has(Codes.JNC_UNKNOWN_KEY) && !f.has(Codes.JNC_BAD_VALUE)
                && !f.has(Codes.JNC_OLD_NAME));
        check("a fresh site: every sample datasource key known", !f.has(Codes.DSC_UNKNOWN_KEY) && !f.has(Codes.DSC_BAD_VALUE)
                && !f.has(Codes.DSC_SKIPPED));
        check("a fresh site: the samples' FOMs can be read", !f.has(Codes.FOM_UNREADABLE));
        check("a fresh site: gateways are valid", !f.has(Codes.JNC_INVALID) && !f.has(Codes.JNC_WARNING));
        expect("a fresh site: API authentication is off", f, Codes.SEC_AUTH_OFF);
        none("a fresh site: no misnamed files", f, Codes.FLD_NOT_READ);
        none("a fresh site: every sample is there", f, Codes.JNC_NEW_SAMPLES);
    }

    private static void folders() throws IOException {
        Path root = temp();
        Findings f = check(root);
        expect("no etc", f, Codes.FLD_NO_ETC);
        expect("no key store", f, Codes.TLS_NOT_YET_MADE);
        none("no etc yet: no gateways is fine", f, Codes.JNC_NO_FOLDER);
        none("no etc yet: no datasources is fine", f, Codes.DSC_NO_FOLDER);

        root = site();
        delete(root.resolve("etc/junctions"));
        delete(root.resolve("etc/datasources"));
        f = check(root);
        expect("no junctions folder", f, Codes.JNC_NO_FOLDER);
        expect("no datasources folder", f, Codes.DSC_NO_FOLDER);

        root = site();
        Files.createDirectories(root.resolve("conf"));
        SiteFolders.seed(PROGRAM, root.resolve("conf/etc"));
        write(root, "etc/server.root.settings", "etcdir=conf/etc");
        f = check(root);
        expect("etcdir", f, Codes.FLD_ETCDIR);

        root = site();
        Files.createDirectories(root.resolve("etc/enumerations"));
        Files.copy(PROGRAM.resolve("enumerations/SISO-REF-010.xml"), root.resolve("etc/enumerations/SISO-REF-010.xml"));
        write(root, "etc/junctions/blue.junction.setting", "junction.name=Blue");
        write(root, "etc/junctions/red.junction.settings.txt", "junction.name=Red");
        write(root, "etc/junctions/green.junction.settings.off", "junction.name=Green");
        f = check(root);
        expect("a copy of a delivered file", f, Codes.FLD_SHADOWED);
        expect("a misnamed gateway file", f, Codes.FLD_NOT_READ);
        check("both misnamed files, not the one laid aside", f.of(Codes.FLD_NOT_READ).size() == 2);
        check("the right new name", f.of(Codes.FLD_NOT_READ).stream().anyMatch(x -> x.fix.contains("blue.junction.settings"))
                && f.of(Codes.FLD_NOT_READ).stream().anyMatch(x -> x.fix.contains("red.junction.settings")));
        check("suffixFix", "x.junction.settings".equals(FolderCheck.suffixFix("x.Junction.Settings", ".junction.settings"))
                && "x.router.settings".equals(FolderCheck.suffixFix("x.settings", ".router.settings")));
    }

    private static void serverSettings() throws IOException {
        Path root = site();
        append(root, "etc/server.root.settings",
                "webserver.prot=9443",
                "junktion.enabled=true",
                "map.threads=lots",
                "health=true",
                "logdir=a",
                "logdir=logs",
                "syslog.enabled=true",
                "syslog.host=",
                "webserver.Port=1");
        Findings f = check(root);
        expect("unknown key", f, Codes.SET_UNKNOWN);
        check("did you mean webserver.port", f.of(Codes.SET_UNKNOWN).stream().anyMatch(
                x -> "webserver.prot".equals(x.subject) && x.text.contains("did you mean webserver.port")));
        check("a key that differs in case only", f.of(Codes.SET_UNKNOWN).stream().anyMatch(
                x -> "webserver.Port".equals(x.subject) && x.text.contains("webserver.port")));
        check("with its line", f.of(Codes.SET_UNKNOWN).stream().allMatch(x -> x.line > 0 && "etc/server.root.settings".equals(x.file)));
        expect("an older name", f, Codes.SET_OLD_NAME);
        check("its current name", f.of(Codes.SET_OLD_NAME).get(0).text.contains("junction.enabled"));
        expect("a bad value", f, Codes.SET_BAD_VALUE);
        expect("a command-line switch in the file", f, Codes.SET_COMMAND_LINE_ONLY);
        expect("a key set twice", f, Codes.SET_NO_EFFECT);
        expect("syslog without a host", f, Codes.LOG_SYSLOG);

        root = site();
        append(root, "etc/server.root.settings", "enumerations.siso.file=nowhere/SISO.xml");
        expect("SISO-REF-010 not found", check(root), Codes.LOG_SISO);
    }

    private static void ports() throws IOException {
        Path root = site();
        j2jNetwork(root, "127.0.0.1");
        append(root, "etc/server.root.settings", "webserver.port=8844", "j2j.node.id=a");
        Findings f = check(root);
        none("J2J is on", f, Codes.J2J_PROBLEM);
        expect("two listeners on one port", f, Codes.SET_PORT_TWICE);
        if (System.getProperty("os.name", "").toLowerCase().contains("linux")) {
            expect("the fallback listener on 443", f, Codes.SET_LOW_PORT);
        } else {
            MADE.add(Codes.SET_LOW_PORT.id);
        }
        // --probe: a free port is fine
        root = site();
        append(root, "etc/server.root.settings", "webserver.port=" + freePort());
        Findings p = CheckRunner.standard().run(context(root, true), Collections.<String>emptySet());
        none("a free port", p, Codes.SET_PORT_TAKEN);
    }

    private static int freePort() throws IOException {
        try (java.net.ServerSocket s = new java.net.ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    private static void https() throws IOException {
        Path root = site();
        append(root, "etc/server.root.settings", "webserver.tls.san=extra.example.org;bad_name!");
        Findings f = check(root);
        expect("a name the certificate lacks", f, Codes.TLS_NAME_MISSING);
        expect("a SAN entry that is no name", f, Codes.TLS_BAD_SAN);

        root = site();
        append(root, "etc/server.root.settings", "webserver.keystore.pwd=other");
        expect("a wrong key store password", check(root), Codes.TLS_CANNOT_OPEN);

        root = site();
        write(root, "etc/tls/server.p12", "not a key store");
        expect("not a key store", check(root), Codes.TLS_CANNOT_OPEN);
    }

    private static void security() throws IOException {
        Path root = site();
        append(root, "etc/server.root.settings", "api.auth.enabled=true");
        expect("auth on without a token file", check(root), Codes.SEC_NO_TOKENS);

        root = site();
        append(root, "etc/server.root.settings", "api.auth.enabled=true", "mcp.enabled=true", "mcp.allowremotewithoutauth=true",
                "syslog.enabled=true", "syslog.host=10.1.2.3", "webserver.keystore.pwd=s3cret");
        ServerKeyStore.ensure(root.resolve("etc/tls/other.p12"), "s3cret".toCharArray(), "");
        append(root, "etc/server.root.settings", "webserver.keystore.path=etc/tls/other.p12");
        write(root, "etc/auth/api-tokens.settings",
                "token.old.hash=sha256:" + repeat('a', 64),
                "token.old.created=2020-01-01T00:00:00Z",
                "token.old.expires=2020-12-31",
                "token.bad.hash=nonsense");
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            Files.setPosixFilePermissions(root.resolve("etc/tls/other.p12"), PosixFilePermissions.fromString("rw-r--r--"));
            Files.setPosixFilePermissions(root.resolve("etc/server.root.settings"), PosixFilePermissions.fromString("rw-r--r--"));
        }
        Findings f = check(root);
        none("auth on", f, Codes.SEC_AUTH_OFF);
        expect("a line of the token file is ignored", f, Codes.SEC_TOKEN_FILE);
        expect("an expired token", f, Codes.SEC_TOKENS_EXPIRED);
        expect("auth on, only expired tokens", f, Codes.SEC_NO_TOKENS);
        expect("syslog over UDP", f, Codes.SEC_SYSLOG_PLAIN);
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            expect("a key store others can read", f, Codes.SEC_SECRET_READABLE);
            check("and the settings with a password", f.of(Codes.SEC_SECRET_READABLE).stream()
                    .anyMatch(x -> x.file.equals("etc/server.root.settings")));
        } else {
            MADE.add(Codes.SEC_SECRET_READABLE.id);
        }

        root = site();
        append(root, "etc/server.root.settings", "mcp.enabled=true", "mcp.allowremotewithoutauth=true");
        expect("MCP open to other computers", check(root), Codes.SEC_MCP_OPEN);

        // a certificate of one's own (not made by the server) with the default password
        root = site();
        Path p12 = root.resolve("etc/tls/server.p12");
        Files.delete(p12);
        ownCertificate(p12);
        Findings g = check(root);
        expect("an own certificate with the default password", g, Codes.SEC_DEFAULT_PASSWORD);
    }

    /** A self-signed certificate that the server did not make (another CN), with the password "password". */
    private static void ownCertificate(Path p12) throws IOException {
        try {
            java.security.KeyPairGenerator g = java.security.KeyPairGenerator.getInstance("EC");
            g.initialize(256);
            java.security.KeyPair kp = g.generateKeyPair();
            java.lang.reflect.Method m = ServerKeyStore.class.getDeclaredMethod("certificate", java.security.KeyPair.class,
                    String.class, List.class);
            m.setAccessible(true);
            java.security.cert.X509Certificate c = (java.security.cert.X509Certificate) m.invoke(null, kp, "ops.example.org",
                    Arrays.asList("ops.example.org"));
            java.security.KeyStore ks = java.security.KeyStore.getInstance("PKCS12");
            ks.load(null, null);
            ks.setKeyEntry("server", kp.getPrivate(), "password".toCharArray(), new java.security.cert.Certificate[] {c});
            try (java.io.OutputStream o = Files.newOutputStream(p12)) {
                ks.store(o, "password".toCharArray());
            }
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException(e);
        }
    }

    private static void maps() throws IOException {
        Path root = site();
        append(root, "etc/server.root.settings", "map.file=maps/none.tif", "map.overlays=maps/none.shp",
                "map.overlays.dir=maps/nowhere");
        Findings f = check(root);
        expect("a map file not found", f, Codes.MAP_FILE_MISSING);
        expect("an overlay not found", f, Codes.MAP_OVERLAY_MISSING);
        expect("an overlay folder not found", f, Codes.MAP_FOLDER_MISSING);

        root = site();
        append(root, "etc/server.root.settings", "map.dir=maps/empty", "map.default=world");
        Files.createDirectories(root.resolve("maps/empty"));
        f = check(root);
        expect("no maps", f, Codes.MAP_NONE);
        expect("map.default names no map", f, Codes.MAP_DEFAULT_UNKNOWN);
    }

    private static void junctions() throws IOException {
        Path root = site();
        append(root, "etc/junctions/hla3-dis7.junction.settings",
                "junction.endpoint.hla.hla.federaton=Red",
                "junction.talk.mode=messages",
                "junction.autostart=yes please");
        write(root, "etc/junctions/broken.junction.settings",
                "junction.name=Broken",
                "junction.endpoints=a;b",
                "junction.endpoint.a=endpoints/none.endpoint.settings",
                "junction.endpoint.b=endpoints/dis7.endpoint.settings",
                "junction.router=routers/hla3-all.router.settings");
        write(root, "etc/junctions/broken-auto.junction.settings",
                "junction.name=Broken too",
                "junction.endpoints=b",
                "junction.endpoint.b.standard=nonsense",
                "junction.autostart=true");
        Files.delete(root.resolve("etc/junctions/asim.junction.settings"));
        Findings f = check(root);
        expect("an unknown gateway key", f, Codes.JNC_UNKNOWN_KEY);
        check("did you mean hla.federation", f.of(Codes.JNC_UNKNOWN_KEY).stream().anyMatch(x -> x.text.contains("junction.endpoint.hla.hla.federation")));
        expect("an older gateway key", f, Codes.JNC_OLD_NAME);
        check("its current name in the gateway's terms", f.of(Codes.JNC_OLD_NAME).stream().anyMatch(x -> x.text.contains("junction.comms.mode")));
        expect("a bad gateway value", f, Codes.JNC_BAD_VALUE);
        expect("a gateway with errors", f, Codes.JNC_INVALID);
        check("user-facing text never says talk", f.all().stream().noneMatch(x -> x.text.contains("talk or pitchtalk")));
        expect("an autostart gateway that cannot start", f, Codes.JNC_AUTOSTART_FAILS);
        expect("kits nobody uses", f, Codes.JNC_UNUSED_KITS);
        expect("a sample the site lacks", f, Codes.JNC_NEW_SAMPLES);

        root = site();
        Path j = root.resolve("etc/junctions");
        Files.write(j.resolve("hla3-dis7.junction.settings"), "junction.autostart=true\n".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        Files.copy(j.resolve("hla3-dis7.junction.settings"), j.resolve("hla3-dis7-copy.junction.settings"));
        f = check(root);
        expect("two autostart gateways between the same places", f, Codes.JNC_SAME_TARGET);
        none("they can start", f, Codes.JNC_AUTOSTART_FAILS);

        root = site();
        write(root, "etc/junctions/warn.junction.settings",
                "junction.name=Warn",
                "junction.endpoints=d",
                "junction.endpoint.d=endpoints/dis7.endpoint.settings",
                "junction.groupvar.xyz=1");
        expect("a gateway warning", check(root), Codes.JNC_WARNING);

        root = site();
        write(root, "etc/junctions/bad-fom.junction.settings",
                "junction.name=Bad FOM",
                "junction.endpoints=h;d",
                "junction.endpoint.h=endpoints/hla3-rpr2.endpoint.settings",
                "junction.endpoint.h.hla.foms=" + root.resolve("notafom.xml"),
                "junction.endpoint.d=endpoints/dis7.endpoint.settings",
                "junction.router=routers/hla3-all.router.settings");
        write(root, "notafom.xml", "<objectModel><broken>");
        expect("a FOM that cannot be read", check(root), Codes.FOM_UNREADABLE);

        root = site();
        append(root, "etc/server.root.settings", "junction.enabled=false");
        expect("Junction off", check(root), Codes.JNC_OFF);
    }

    private static void datasources() throws IOException {
        Path root = site();
        write(root, "etc/datasources/noname.datasource.settings", "datasource.standard=dis7");
        write(root, "etc/datasources/odd.datasource.settings", "datasource.name=Odd", "datasource.standard=dis8");
        write(root, "etc/datasources/off.datasource.settings.off", "datasource.name=Off", "datasource.standard=dis7");
        write(root, "etc/datasources/mine.datasource.settings",
                "datasource.name=DIS6",
                "datasource.standard=dis7",
                "datasource.dis.prot=3001",
                "datasource.dis.port=x",
                "datasource.talk.samplerate=16000");
        write(root, "etc/datasources/nic.datasource.settings",
                "datasource.name=Nic",
                "datasource.standard=dis7",
                "datasource.dis.interface=nosuchnic0");
        write(root, "etc/datasources/fom.datasource.settings",
                "datasource.name=Fom",
                "datasource.standard=ieee1516-2010",
                "datasource.hla.foms=NoSuchFom.xml");
        Findings f = check(root);
        expect("a file without a name", f, Codes.DSC_SKIPPED);
        check("both skipped files, not the one laid aside", f.of(Codes.DSC_SKIPPED).size() == 2);
        expect("an unknown datasource key", f, Codes.DSC_UNKNOWN_KEY);
        expect("a bad datasource value", f, Codes.DSC_BAD_VALUE);
        expect("a name used twice", f, Codes.DSC_SAME_NAME);
        expect("an older datasource key", f, Codes.DSC_OLD_NAME);
        expect("a DIS interface this computer lacks", f, Codes.DSC_NO_INTERFACE);
        expect("a datasource FOM that is missing", f, Codes.FOM_UNREADABLE);
        check("the server skips the .off file too", Files.isRegularFile(root.resolve("etc/datasources/off.datasource.settings.off"))
                && SiteFolders.isLaidAside("off.datasource.settings.off") && !SiteFolders.isLaidAside("x.datasource.settings"));
    }

    private static void j2jNetwork(Path root, String ownAddress) throws IOException {
        write(root, "etc/j2j/network.settings",
                "network.id=test",
                "member.a.addresses=" + ownAddress,
                "member.b.addresses=192.0.2.44");
        byte[] k = new byte[32];
        new java.security.SecureRandom().nextBytes(k);
        write(root, "etc/j2j/network.key", "k1=" + Base64.getEncoder().encodeToString(k));
    }

    private static void j2j() throws IOException {
        Path root = site();
        append(root, "etc/server.root.settings", "j2j.port=9999");
        expect("J2J settings without a member list", check(root), Codes.J2J_SETTINGS_WITHOUT_LIST);

        root = site();
        j2jNetwork(root, "127.0.0.1");
        append(root, "etc/j2j/network.settings", "member.b.adresses=10.0.0.1");
        append(root, "etc/server.root.settings", "j2j.node.id=a");
        Findings f = check(root);
        expect("a J2J problem", f, Codes.J2J_PROBLEM);
        check("with a suggestion", f.of(Codes.J2J_PROBLEM).stream().anyMatch(x -> x.fix.contains("member.b.addresses")));

        root = site();
        j2jNetwork(root, "198.51.100.77");
        append(root, "etc/server.root.settings", "j2j.node.id=a");
        expect("an own address of another computer", check(root), Codes.J2J_NOT_MY_ADDRESS);
    }

    private static void rti() throws IOException {
        Path root = site();
        write(root, "etc/junctions/own-rti.junction.settings",
                "junction.name=Own RTI",
                "junction.endpoints=h;d",
                "junction.endpoint.h=endpoints/hla3-rpr2.endpoint.settings",
                "junction.endpoint.h.hla.rtijar=lib/none.jar",
                "junction.endpoint.d=endpoints/dis7.endpoint.settings",
                "junction.router=routers/hla3-all.router.settings");
        Findings f = check(root);
        expect("an endpoint's RTI jar not found", f, Codes.RTI_JAR_MISSING);
        boolean has2025 = com.simweaver.common.hla.session.RtiLibrary.classPath()
                .isAvailable(com.simweaver.common.hla.session.RtiSession.Version.HLA_1516_2025);
        if (!has2025) {
            expect("HLA 4 used, its RTI not on the class path", f, Codes.RTI_MISSING);
        } else {
            MADE.add(Codes.RTI_MISSING.id);
        }
    }

    private static void crash() {
        Check bad = new Check() {
            @Override
            public String area() {
                return "Broken";
            }

            @Override
            public String part() {
                return "server";
            }

            @Override
            public void run(CheckContext ctx, Findings out) {
                throw new IllegalStateException("on purpose");
            }
        };
        try {
            Path root = site();
            Findings f = new CheckRunner(Arrays.asList(bad, new FolderCheck())).run(context(root, false), Collections.<String>emptySet());
            expect("a check that throws", f, Codes.CHK_FAILED);
            check("the others still run", f.sections().size() == 2);
            check("exit code 2", f.exitCode(false) == 2);
        } catch (IOException e) {
            check("crash scenario: " + e, false);
        }
    }

    private static void report() throws IOException {
        Path root = site();
        append(root, "etc/server.root.settings", "webserver.prot=1");
        CheckContext ctx = context(root, false);
        Findings f = CheckRunner.standard().run(ctx, Collections.<String>emptySet());
        check("warnings: exit 1", f.exitCode(false) == 1);
        check("warnings with --strict: exit 2", f.exitCode(true) == 2);
        Map<String, Object> j = Jsons.fromJsonObject(Report.json(ctx, f));
        check("JSON: the site", root.toString().equals(j.get("site")));
        @SuppressWarnings("unchecked")
        Map<String, Object> sum = (Map<String, Object>) j.get("summary");
        check("JSON: the summary", ((Number) sum.get("warnings")).intValue() == f.count(Code.Severity.WARN));
        @SuppressWarnings("unchecked")
        List<Object> list = (List<Object>) j.get("findings");
        check("JSON: every finding", list.size() == f.all().size());
        check("JSON: code, file and line", list.stream().anyMatch(o -> {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) o;
            return "SET-001".equals(m.get("code")) && "etc/server.root.settings".equals(m.get("file")) && m.get("line") != null;
        }));
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        Report.text(ctx, f, "test", false, new PrintStream(b, true, "UTF-8"));
        String t = b.toString("UTF-8");
        check("text: the finding with its place", t.contains("SET-001  etc/server.root.settings:"));
        check("text: no colour with --plain", !t.contains("\u001b["));
        check("text: ASCII only", t.chars().allMatch(c -> c < 128));
        check("text: the summary", t.contains("Summary: "));
        // parts
        Findings onlyJ2j = CheckRunner.standard().run(ctx, new LinkedHashSet<String>(Collections.singletonList("j2j")));
        check("--check=j2j: one section", onlyJ2j.sections().size() == 1 && onlyJ2j.sections().get(0).area.equals("J2J"));
        try {
            CheckRunner.standard().run(ctx, new LinkedHashSet<String>(Collections.singletonList("nonsense")));
            check("an unknown part is refused", false);
        } catch (IllegalArgumentException e) {
            check("an unknown part is refused", e.getMessage().contains("server, junctions, datasources, j2j"));
        }
    }

    private static void everyCode() {
        Set<String> all = new TreeSet<String>(Code.all().keySet());
        Set<String> missing = new TreeSet<String>(all);
        missing.removeAll(MADE);
        missing.removeAll(NOT_MADE_HERE);
        check("every code is made by a scenario" + (missing.isEmpty() ? "" : ": not " + missing), missing.isEmpty());
        check("the ids are AREA-nnn", all.stream().allMatch(id -> id.matches("[A-Z0-9]{3}-\\d{3}")));
        check("NOT_MADE_HERE are codes", all.containsAll(NOT_MADE_HERE));
        check("every code says what it means", Code.all().values().stream().allMatch(c -> !c.meaning.isEmpty()));
        try {
            String guide = new String(Files.readAllBytes(PROGRAM.resolve("doc/simweaver-rift-install-and-config.md")), StandardCharsets.UTF_8);
            List<String> notListed = new java.util.ArrayList<String>();
            for (Code c : Code.all().values()) {
                if (!guide.contains("| " + c.id + " | " + CodesDoc.label(c.severity) + " | ")) {
                    notListed.add(c.id);
                }
            }
            check("the install guide (section 4) lists every code with its severity"
                    + (notListed.isEmpty() ? "" : ": not " + notListed + " (CodesDoc prints the table)"), notListed.isEmpty());
        } catch (IOException e) {
            check("the install guide can be read: " + e, false);
        }
    }

    // ---- helpers ------------------------------------------------------------------------------------

    private static String repeat(char c, int n) {
        char[] a = new char[n];
        Arrays.fill(a, c);
        return new String(a);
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
        }
    }
}
