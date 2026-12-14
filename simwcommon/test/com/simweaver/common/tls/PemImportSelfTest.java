package com.simweaver.common.tls;

import java.io.File;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 0.14.7: {@link PemImport}: PKCS#8, PKCS#1 and SEC1 keys, the key's certificate found among others, refusals in
 * plain words; with OpenSSL on the PATH also a real CA chain (root, intermediate, server) and an encrypted key.
 *
 * <pre>java -cp out/classes:out/test com.simweaver.common.tls.PemImportSelfTest</pre>
 */
public final class PemImportSelfTest {

    private static int checks;
    private static int failures;
    private static Path dir;

    private PemImportSelfTest() {
    }

    public static void main(String[] args) throws Exception {
        dir = Files.createTempDirectory("pem");
        try {
            javaKeys();
            refusals();
            if (openssl()) {
                chain();
            } else {
                System.out.println("OpenSSL not found: the CA chain part is skipped");
            }
        } finally {
            deleteTree(dir.toFile());
        }
        System.out.println(checks + " checks, " + failures + " failures");
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void javaKeys() throws Exception {
        char[] pw = "secret".toCharArray();
        // RSA, PKCS#8
        KeyPairGenerator rg = KeyPairGenerator.getInstance("RSA");
        rg.initialize(2048);
        KeyPair rsa = rg.generateKeyPair();
        X509Certificate rc = ServerKeyStore.certificate(rsa, "rsa.example.org", Arrays.asList("rsa.example.org"));
        Path cert = pem("rsa.crt", "CERTIFICATE", rc.getEncoded());
        Path key8 = pem("rsa.key", "PRIVATE KEY", rsa.getPrivate().getEncoded());
        Path out = dir.resolve("a.p12");
        PemImport.Result r = PemImport.toPkcs12(Arrays.asList(cert, key8), out, pw);
        check("RSA PKCS#8: imported", r.certificate.equals(rc) && "RSA".equals(r.keyAlgorithm) && opens(out, pw, rc));

        // RSA, PKCS#1 (the inner OCTET STRING of the PKCS#8 form), key file first
        Path key1 = pem("rsa1.key", "RSA PRIVATE KEY", pkcs8Inner(rsa.getPrivate().getEncoded()));
        out = dir.resolve("b.p12");
        PemImport.toPkcs12(Arrays.asList(key1, cert), out, pw);
        check("RSA PKCS#1: imported", opens(out, pw, rc));

        // EC, PKCS#8 and SEC1 with the curve named
        KeyPairGenerator eg = KeyPairGenerator.getInstance("EC");
        eg.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair ec = eg.generateKeyPair();
        X509Certificate ecc = ServerKeyStore.certificate(ec, "ec.example.org", Arrays.asList("ec.example.org"));
        Path ecert = pem("ec.crt", "CERTIFICATE", ecc.getEncoded());
        out = dir.resolve("c.p12");
        PemImport.toPkcs12(Arrays.asList(ecert, pem("ec.key", "PRIVATE KEY", ec.getPrivate().getEncoded())), out, pw);
        check("EC PKCS#8: imported", opens(out, pw, ecc));
        byte[] s = unsigned(((ECPrivateKey) ec.getPrivate()).getS(), 32);
        byte[] sec1 = Der.sequence(Der.integer(1), Der.octets(s), Der.context(0, true, Der.oid("1.2.840.10045.3.1.7")));
        out = dir.resolve("d.p12");
        PemImport.toPkcs12(Arrays.asList(ecert, pem("ec1.key", "EC PRIVATE KEY", sec1)), out, pw);
        check("EC SEC1: imported", opens(out, pw, ecc));

        // one file with everything, the key's certificate among another one
        String both = new String(Files.readAllBytes(ecert), StandardCharsets.US_ASCII) + new String(Files.readAllBytes(cert), StandardCharsets.US_ASCII)
                + new String(Files.readAllBytes(key8), StandardCharsets.US_ASCII);
        Path all = dir.resolve("all.pem");
        Files.write(all, both.getBytes(StandardCharsets.US_ASCII));
        out = dir.resolve("e.p12");
        r = PemImport.toPkcs12(Collections.singletonList(all), out, pw);
        check("one file: the key's certificate is found, the other left out with a warning",
                r.certificate.equals(rc) && r.chain.isEmpty() && r.warnings.stream().anyMatch(w -> w.startsWith("left out")));
        if (dir.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            check("readable by the owner only", "rw-------".equals(java.nio.file.attribute.PosixFilePermissions.toString(
                    Files.getPosixFilePermissions(out))));
        }
    }

    private static void refusals() throws Exception {
        KeyPairGenerator rg = KeyPairGenerator.getInstance("RSA");
        rg.initialize(2048);
        KeyPair a = rg.generateKeyPair();
        KeyPair b = rg.generateKeyPair();
        X509Certificate ca = ServerKeyStore.certificate(a, "a", Arrays.asList("a"));
        Path cert = pem("ra.crt", "CERTIFICATE", ca.getEncoded());
        Path otherKey = pem("rb.key", "PRIVATE KEY", b.getPrivate().getEncoded());
        check("a key without its certificate", refused(Arrays.asList(cert, otherKey), "none of the certificates belongs"));
        check("no key", refused(Collections.singletonList(cert), "no private key"));
        check("no certificate", refused(Collections.singletonList(otherKey), "no certificate"));
        Path notPem = dir.resolve("x.txt");
        Files.write(notPem, "hello".getBytes(StandardCharsets.US_ASCII));
        check("not a PEM file", refused(Arrays.asList(cert, notPem), "is not a PEM file"));
        Path enc = dir.resolve("enc.key");
        Files.write(enc, "-----BEGIN ENCRYPTED PRIVATE KEY-----\nMIIB\n-----END ENCRYPTED PRIVATE KEY-----\n".getBytes(StandardCharsets.US_ASCII));
        check("an encrypted key: the OpenSSL command instead", refused(Arrays.asList(cert, enc), "openssl pkcs12 -export"));
        check("nothing written on a refusal", !Files.exists(dir.resolve("refused.p12")));
    }

    private static void chain() throws Exception {
        String sub = dir.toString();
        sh("openssl req -x509 -newkey rsa:2048 -nodes -keyout " + sub + "/root.key -out " + sub + "/root.crt -days 30 -subj /CN=Root"
                + " -addext basicConstraints=critical,CA:true");
        sh("openssl req -newkey rsa:2048 -nodes -keyout " + sub + "/int.key -out " + sub + "/int.csr -subj /CN=Intermediate");
        Files.write(dir.resolve("ca.ext"), "basicConstraints=critical,CA:true\n".getBytes(StandardCharsets.US_ASCII));
        sh("openssl x509 -req -in " + sub + "/int.csr -CA " + sub + "/root.crt -CAkey " + sub + "/root.key -CAcreateserial -out "
                + sub + "/int.crt -days 30 -extfile " + sub + "/ca.ext");
        sh("openssl req -newkey rsa:2048 -nodes -keyout " + sub + "/srv.key -out " + sub + "/srv.csr -subj /CN=junction.example.org");
        Files.write(dir.resolve("srv.ext"), "subjectAltName=DNS:junction.example.org\n".getBytes(StandardCharsets.US_ASCII));
        sh("openssl x509 -req -in " + sub + "/srv.csr -CA " + sub + "/int.crt -CAkey " + sub + "/int.key -CAcreateserial -out "
                + sub + "/srv.crt -days 30 -extfile " + sub + "/srv.ext");
        // the chain file root first, as some CAs deliver it
        String chain = new String(Files.readAllBytes(dir.resolve("root.crt")), StandardCharsets.US_ASCII)
                + new String(Files.readAllBytes(dir.resolve("int.crt")), StandardCharsets.US_ASCII);
        Files.write(dir.resolve("chain.pem"), chain.getBytes(StandardCharsets.US_ASCII));
        Path out = dir.resolve("chain.p12");
        PemImport.Result r = PemImport.toPkcs12(Arrays.asList(dir.resolve("chain.pem"), dir.resolve("srv.key"), dir.resolve("srv.crt")),
                out, "pw".toCharArray());
        check("OpenSSL chain: server, intermediate, root in that order",
                r.chain.size() == 2 && r.chain.get(0).getSubjectX500Principal().getName().contains("Intermediate")
                        && r.chain.get(1).getSubjectX500Principal().getName().contains("Root") && r.warnings.isEmpty());
        KeyStore ks = ServerKeyStore.load(out, "pw".toCharArray());
        Certificate[] c = ks.getCertificateChain(ServerKeyStore.ALIAS);
        check("the key store holds the whole chain", c != null && c.length == 3);
        // without the chain: a warning
        r = PemImport.toPkcs12(Arrays.asList(dir.resolve("srv.key"), dir.resolve("srv.crt")), dir.resolve("nochain.p12"), "pw".toCharArray());
        check("OpenSSL: no chain given, a warning", r.chain.isEmpty() && r.warnings.stream().anyMatch(w -> w.contains("intermediate")));
        // a key encrypted by OpenSSL
        sh("openssl pkcs8 -topk8 -in " + sub + "/srv.key -out " + sub + "/srv-enc.key -passout pass:abc");
        check("OpenSSL: an encrypted key is refused", refused(Arrays.asList(dir.resolve("srv-enc.key"), dir.resolve("srv.crt")), "encrypted"));
    }

    private static boolean refused(List<Path> files, String text) {
        try {
            PemImport.toPkcs12(files, dir.resolve("refused.p12"), "x".toCharArray());
            return false;
        } catch (PemImport.ImportException e) {
            if (!e.getMessage().contains(text)) {
                System.out.println("  message: " + e.getMessage());
            }
            return e.getMessage().contains(text);
        } catch (Exception e) {
            System.out.println("  " + e);
            return false;
        }
    }

    private static boolean opens(Path p12, char[] pw, X509Certificate expected) throws Exception {
        KeyStore ks = ServerKeyStore.load(p12, pw);
        return ks.isKeyEntry(ServerKeyStore.ALIAS) && expected.equals(ks.getCertificate(ServerKeyStore.ALIAS))
                && ks.getKey(ServerKeyStore.ALIAS, pw) != null;
    }

    private static Path pem(String name, String type, byte[] der) throws Exception {
        String b64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der);
        Path p = dir.resolve(name);
        Files.write(p, ("-----BEGIN " + type + "-----\n" + b64 + "\n-----END " + type + "-----\n").getBytes(StandardCharsets.US_ASCII));
        return p;
    }

    /** The private key inside a PKCS#8 PrivateKeyInfo (the last OCTET STRING). */
    private static byte[] pkcs8Inner(byte[] der) {
        // SEQUENCE { INTEGER, SEQUENCE {...}, OCTET STRING } : walk to the third element
        int[] pos = {0};
        next(der, pos, true);
        skip(der, pos);
        skip(der, pos);
        int len = next(der, pos, false);
        return Arrays.copyOfRange(der, pos[0], pos[0] + len);
    }

    private static int next(byte[] d, int[] pos, boolean enter) {
        pos[0]++;
        int len = d[pos[0]++] & 0xff;
        if (len >= 0x80) {
            int n = len & 0x7f;
            len = 0;
            for (int i = 0; i < n; i++) {
                len = (len << 8) | (d[pos[0]++] & 0xff);
            }
        }
        return len;
    }

    private static void skip(byte[] d, int[] pos) {
        int len = next(d, pos, false);
        pos[0] += len;
    }

    private static byte[] unsigned(BigInteger v, int size) {
        byte[] b = v.toByteArray();
        byte[] out = new byte[size];
        int n = Math.min(b.length, size);
        System.arraycopy(b, b.length - n, out, size - n, n);
        return out;
    }

    private static boolean openssl() {
        try {
            Process p = new ProcessBuilder("openssl", "version").redirectErrorStream(true).start();
            return p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static void sh(String cmd) throws Exception {
        Process p = new ProcessBuilder(cmd.split(" ")).redirectErrorStream(true).redirectOutput(dir.resolve("openssl.out").toFile()).start();
        if (!p.waitFor(60, TimeUnit.SECONDS) || p.exitValue() != 0) {
            throw new IllegalStateException(cmd + ": " + new String(Files.readAllBytes(dir.resolve("openssl.out")), StandardCharsets.UTF_8));
        }
    }

    private static void deleteTree(File f) {
        File[] c = f.listFiles();
        if (c != null) {
            for (File x : c) {
                deleteTree(x);
            }
        }
        f.delete();
    }

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL: " + what);
        }
    }
}
