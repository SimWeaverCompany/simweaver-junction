package com.simweaver.common.tls;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 0.14.7: an HTTPS key store (PKCS12) from the PEM files a CA delivers: the certificate, its private key and the
 * intermediate certificates. Without OpenSSL, so it works on Windows as it is.
 *
 * <p>Keys: PKCS#8 ({@code BEGIN PRIVATE KEY}, RSA or EC), PKCS#1 ({@code BEGIN RSA PRIVATE KEY}) and SEC1
 * ({@code BEGIN EC PRIVATE KEY}). Encrypted keys ({@code BEGIN ENCRYPTED PRIVATE KEY}, or {@code Proc-Type:
 * 4,ENCRYPTED}) are refused with the OpenSSL command that makes the key store instead. The certificate that
 * belongs to the key is found among the certificates given (checked by signing with the key); the others become
 * its chain, ordered from the issuer up.</p>
 */
public final class PemImport {

    private static final Pattern BLOCK = Pattern.compile(
            "-----BEGIN ([A-Z0-9 ]+)-----(.*?)-----END \\1-----", Pattern.DOTALL);

    /** What was imported. */
    public static final class Result {
        public final X509Certificate certificate;
        public final List<X509Certificate> chain;
        public final String keyAlgorithm;
        public final List<String> warnings;

        Result(X509Certificate certificate, List<X509Certificate> chain, String keyAlgorithm, List<String> warnings) {
            this.certificate = certificate;
            this.chain = chain;
            this.keyAlgorithm = keyAlgorithm;
            this.warnings = warnings;
        }
    }

    /** A PEM file that cannot be used, said in plain words. */
    public static final class ImportException extends Exception {
        private static final long serialVersionUID = 1L;

        public ImportException(String message) {
            super(message);
        }
    }

    private PemImport() {
    }

    /**
     * Reads the PEM files (any of them may hold certificates, the key, or both) and writes a PKCS12 key store.
     *
     * @param pemFiles the certificate, key and chain files, in any order
     * @param out      the key store to write (replaced when it exists)
     * @param password its password, also the key's
     */
    public static Result toPkcs12(List<Path> pemFiles, Path out, char[] password) throws ImportException, IOException {
        List<X509Certificate> certs = new ArrayList<X509Certificate>();
        PrivateKey key = null;
        String keyFile = null;
        for (Path f : pemFiles) {
            String text = new String(Files.readAllBytes(f), StandardCharsets.US_ASCII);
            if (text.contains("ENCRYPTED")) {
                throw new ImportException(f.getFileName() + " holds an encrypted private key. Make the key store with OpenSSL instead:\n"
                        + "  openssl pkcs12 -export -in <certificate> -inkey " + f.getFileName() + " -certfile <chain> -name server -out server.p12");
            }
            Matcher m = BLOCK.matcher(text);
            boolean any = false;
            while (m.find()) {
                any = true;
                String type = m.group(1);
                byte[] der;
                try {
                    der = Base64.getMimeDecoder().decode(m.group(2).replaceAll("(?m)^[A-Za-z-]+:.*$", "").trim());
                } catch (IllegalArgumentException e) {
                    throw new ImportException(f.getFileName() + ": the " + type + " block is not valid base64");
                }
                switch (type) {
                    case "CERTIFICATE":
                    case "X509 CERTIFICATE":
                    case "TRUSTED CERTIFICATE":
                        certs.add(certificate(der, f));
                        break;
                    case "PRIVATE KEY":
                    case "RSA PRIVATE KEY":
                    case "EC PRIVATE KEY":
                        if (key != null) {
                            throw new ImportException("more than one private key (" + keyFile + ", " + f.getFileName() + "): give only the server's");
                        }
                        key = privateKey(type, der, f);
                        keyFile = f.getFileName().toString();
                        break;
                    case "EC PARAMETERS":
                        break;
                    default:
                        throw new ImportException(f.getFileName() + ": a " + type + " block is neither a certificate nor a private key");
                }
            }
            if (!any) {
                throw new ImportException(f.getFileName() + " is not a PEM file (no -----BEGIN ...----- block)");
            }
        }
        if (key == null) {
            throw new ImportException("no private key in the files given (a block -----BEGIN PRIVATE KEY-----)");
        }
        if (certs.isEmpty()) {
            throw new ImportException("no certificate in the files given (a block -----BEGIN CERTIFICATE-----)");
        }
        X509Certificate leaf = null;
        for (X509Certificate c : certs) {
            if (belongs(key, c.getPublicKey())) {
                leaf = c;
                break;
            }
        }
        if (leaf == null) {
            throw new ImportException("none of the certificates belongs to the private key in " + keyFile);
        }
        List<String> warnings = new ArrayList<String>();
        List<X509Certificate> chain = order(leaf, certs, warnings);
        try {
            leaf.checkValidity();
        } catch (GeneralSecurityException e) {
            warnings.add("the certificate is not valid now (" + leaf.getNotBefore() + " to " + leaf.getNotAfter() + ")");
        }
        try {
            KeyStore ks = KeyStore.getInstance("PKCS12");
            ks.load(null, null);
            List<Certificate> all = new ArrayList<Certificate>();
            all.add(leaf);
            all.addAll(chain);
            ks.setKeyEntry(ServerKeyStore.ALIAS, key, password, all.toArray(new Certificate[0]));
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            ks.store(bo, password);
            Path dir = out.toAbsolutePath().getParent();
            if (dir != null) {
                Files.createDirectories(dir);
            }
            Path tmp = out.resolveSibling(out.getFileName() + ".tmp");
            Files.write(tmp, bo.toByteArray());
            try {
                Files.setPosixFilePermissions(tmp, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException ignored) {
                // Windows: the folder's permissions apply
            }
            com.simweaver.common.config.SiteFolders.move(tmp, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (GeneralSecurityException e) {
            throw new IOException("the key store could not be made: " + e.getMessage(), e);
        }
        return new Result(leaf, chain, key.getAlgorithm(), warnings);
    }

    private static X509Certificate certificate(byte[] der, Path f) throws ImportException {
        try {
            return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
        } catch (GeneralSecurityException e) {
            throw new ImportException(f.getFileName() + ": a certificate cannot be read (" + e.getMessage() + ")");
        }
    }

    private static PrivateKey privateKey(String type, byte[] der, Path f) throws ImportException {
        byte[] pkcs8;
        String alg;
        try {
            if (type.equals("RSA PRIVATE KEY")) {
                // PrivateKeyInfo { version 0, AlgorithmIdentifier { rsaEncryption, NULL }, OCTET STRING pkcs1 }
                pkcs8 = Der.sequence(Der.integer(0), Der.sequence(Der.oid("1.2.840.113549.1.1.1"), Der.tlv(Der.NULL, new byte[0])),
                        Der.octets(der));
                alg = "RSA";
            } else if (type.equals("EC PRIVATE KEY")) {
                // SEC1 ECPrivateKey { version 1, OCTET STRING key, [0] curve OID, [1] public key }: the curve goes into
                // the PKCS#8 AlgorithmIdentifier
                byte[] curve = sec1Curve(der);
                if (curve == null) {
                    throw new ImportException(f.getFileName() + ": the EC key does not name its curve");
                }
                pkcs8 = Der.sequence(Der.integer(0), Der.sequence(Der.oid("1.2.840.10045.2.1"), curve), Der.octets(der));
                alg = "EC";
            } else {
                pkcs8 = der;
                alg = pkcs8Algorithm(der);
            }
            return KeyFactory.getInstance(alg).generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        } catch (ImportException e) {
            throw e;
        } catch (GeneralSecurityException | RuntimeException e) {
            throw new ImportException(f.getFileName() + ": the private key cannot be read (" + e.getMessage() + ")");
        }
    }

    /** "RSA" or "EC" from a PKCS#8 PrivateKeyInfo. */
    private static String pkcs8Algorithm(byte[] der) {
        String hex = hex(der);
        if (hex.contains("06092a864886f70d010101")) {
            return "RSA";
        }
        if (hex.contains("06072a8648ce3d0201")) {
            return "EC";
        }
        return "RSA";
    }

    /** The [0] curve OID TLV of a SEC1 ECPrivateKey, or null. */
    static byte[] sec1Curve(byte[] der) {
        int[] pos = {0};
        int[] seq = header(der, pos);
        if (seq == null || seq[0] != 0x30) {
            return null;
        }
        int end = pos[0] + seq[1];
        while (pos[0] < end) {
            int start = pos[0];
            int[] h = header(der, pos);
            if (h == null) {
                return null;
            }
            if (h[0] == 0xa0) {
                int[] inner = {pos[0]};
                int[] oid = header(der, inner);
                if (oid != null && oid[0] == 0x06) {
                    int len = inner[0] - pos[0] + oid[1];
                    byte[] out = new byte[len];
                    System.arraycopy(der, pos[0], out, 0, len);
                    return out;
                }
                return null;
            }
            pos[0] = pos[0] + h[1];
            if (pos[0] <= start) {
                return null;
            }
        }
        return null;
    }

    /** Reads a TLV header at pos: {tag, length}; pos moves to the value. */
    private static int[] header(byte[] d, int[] pos) {
        if (pos[0] + 2 > d.length) {
            return null;
        }
        int tag = d[pos[0]++] & 0xff;
        int len = d[pos[0]++] & 0xff;
        if (len >= 0x80) {
            int n = len & 0x7f;
            if (n == 0 || n > 3 || pos[0] + n > d.length) {
                return null;
            }
            len = 0;
            for (int i = 0; i < n; i++) {
                len = (len << 8) | (d[pos[0]++] & 0xff);
            }
        }
        if (pos[0] + len > d.length) {
            return null;
        }
        return new int[] {tag, len};
    }

    /** Whether the private key belongs to the public key: a signature made with one verifies with the other. */
    private static boolean belongs(PrivateKey key, PublicKey pub) {
        if (!key.getAlgorithm().equals(pub.getAlgorithm())) {
            return false;
        }
        try {
            String alg = key.getAlgorithm().equals("EC") ? "SHA256withECDSA" : "SHA256withRSA";
            byte[] data = "simweaver".getBytes(StandardCharsets.US_ASCII);
            Signature s = Signature.getInstance(alg);
            s.initSign(key);
            s.update(data);
            byte[] sig = s.sign();
            Signature v = Signature.getInstance(alg);
            v.initVerify(pub);
            v.update(data);
            return v.verify(sig);
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    /** The other certificates from the leaf's issuer upwards; those that are not in the chain give a warning. */
    private static List<X509Certificate> order(X509Certificate leaf, List<X509Certificate> certs, List<String> warnings) {
        List<X509Certificate> rest = new ArrayList<X509Certificate>(certs);
        rest.remove(leaf);
        List<X509Certificate> chain = new ArrayList<X509Certificate>();
        X509Certificate cur = leaf;
        while (!cur.getIssuerX500Principal().equals(cur.getSubjectX500Principal())) {
            X509Certificate next = null;
            for (X509Certificate c : rest) {
                if (c.getSubjectX500Principal().equals(cur.getIssuerX500Principal())) {
                    next = c;
                    break;
                }
            }
            if (next == null) {
                break;
            }
            chain.add(next);
            rest.remove(next);
            cur = next;
        }
        if (chain.isEmpty() && !leaf.getIssuerX500Principal().equals(leaf.getSubjectX500Principal())) {
            warnings.add("no CA certificates were given with it: if the CA uses intermediate certificates, browsers that"
                    + " lack them will not trust the server");
        }
        for (X509Certificate c : rest) {
            warnings.add("left out, not in the chain: " + c.getSubjectX500Principal().getName());
        }
        return chain;
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            sb.append(String.format(Locale.ROOT, "%02x", x & 0xff));
        }
        return sb.toString();
    }
}
