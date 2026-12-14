package com.simweaver.rift.admin.check;

import com.simweaver.common.tls.ServerKeyStore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

/**
 * 0.14.7: the HTTPS key store: can it be opened, does it hold a key, is the certificate valid and long enough,
 * does it carry the names of {@code webserver.tls.san}, does a CA certificate come with its chain.
 */
final class TlsCheck implements Check {

    static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault());
    static final Duration SOON = Duration.ofDays(30);

    @Override
    public String area() {
        return "HTTPS";
    }

    @Override
    public String part() {
        return "server";
    }

    /** The server's certificate and chain, as the key store holds them. */
    static final class Loaded {
        X509Certificate[] chain;
        String problem;          // why it cannot be used, or null
        boolean noKey;
    }

    /** Opens the key store the settings name; null when there is no file. */
    static Loaded load(CheckContext ctx) {
        Path ks = ctx.site.keyStore();
        if (!Files.isRegularFile(ks)) {
            return null;
        }
        Loaded l = new Loaded();
        char[] pwd = ctx.settings().getString("webserver.keystore.pwd", "password").toCharArray();
        KeyStore store;
        try {
            store = ServerKeyStore.load(ks, pwd);
        } catch (java.io.IOException e) {
            l.problem = e.getCause() instanceof java.security.UnrecoverableKeyException
                    || String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT).contains("password")
                    ? "the password (webserver.keystore.pwd) is not the key store's" : String.valueOf(e.getMessage());
            return l;
        } catch (Exception e) {
            l.problem = "it is neither a PKCS12 nor a JKS key store (" + e.getMessage() + ")";
            return l;
        }
        try {
            for (Enumeration<String> e = store.aliases(); e.hasMoreElements(); ) {
                String a = e.nextElement();
                if (store.isKeyEntry(a)) {
                    Certificate[] c = store.getCertificateChain(a);
                    if (c != null && c.length > 0 && c[0] instanceof X509Certificate) {
                        X509Certificate[] x = new X509Certificate[c.length];
                        for (int i = 0; i < c.length; i++) {
                            x[i] = (X509Certificate) c[i];
                        }
                        l.chain = x;
                        try {
                            store.getKey(a, pwd);
                        } catch (Exception k) {
                            l.problem = "the key cannot be opened with the key store's password (the server uses the same password for both)";
                        }
                        return l;
                    }
                }
            }
        } catch (Exception e) {
            l.problem = String.valueOf(e.getMessage());
            return l;
        }
        l.noKey = true;
        return l;
    }

    /** Whether the certificate is one the server made itself (self-signed, "SimWeaver Junction …"). */
    static boolean madeByServer(X509Certificate c) {
        return c.getSubjectX500Principal().equals(c.getIssuerX500Principal())
                && c.getSubjectX500Principal().getName().contains("SimWeaver Junction");
    }

    static boolean selfSigned(X509Certificate c) {
        return c.getSubjectX500Principal().equals(c.getIssuerX500Principal());
    }

    /** The names (DNS and IP) of a certificate, lower case. */
    static List<String> names(X509Certificate c) {
        List<String> r = new ArrayList<String>();
        try {
            Collection<List<?>> sans = c.getSubjectAlternativeNames();
            if (sans != null) {
                for (List<?> s : sans) {
                    if (s.size() >= 2 && s.get(1) instanceof String) {
                        r.add(((String) s.get(1)).toLowerCase(Locale.ROOT));
                    }
                }
            }
        } catch (Exception e) {
            // no names
        }
        return r;
    }

    @Override
    public void run(CheckContext ctx, Findings out) {
        String san = ctx.settings().getString("webserver.tls.san", "");
        List<String> sanEntries = new ArrayList<String>();
        for (String n : san.split("[;,]")) {
            String t = n.trim();
            if (t.isEmpty()) {
                continue;
            }
            String p = ServerKeyStore.sanProblem(t);
            if (p != null) {
                out.add(Codes.TLS_BAD_SAN, null, 0, "webserver.tls.san", "webserver.tls.san: " + p);
            } else {
                sanEntries.add(t.toLowerCase(Locale.ROOT));
            }
        }
        Path ks = ctx.site.keyStore();
        String shown = ctx.site.show(ks);
        Loaded l = load(ctx);
        if (l == null) {
            out.add(Codes.TLS_NOT_YET_MADE, shown, 0, null, shown + " does not exist yet");
            return;
        }
        if (l.noKey) {
            out.add(Codes.TLS_NO_KEY, shown, 0, null, shown + " holds no private key");
            return;
        }
        if (l.problem != null && l.chain == null) {
            out.add(Codes.TLS_CANNOT_OPEN, shown, 0, null, shown + " cannot be opened: " + l.problem);
            return;
        }
        if (l.problem != null) {
            out.add(Codes.TLS_CANNOT_OPEN, shown, 0, null, shown + ": " + l.problem);
        }
        X509Certificate c = l.chain[0];
        Instant until = c.getNotAfter().toInstant();
        Instant from = c.getNotBefore().toInstant();
        if (until.isBefore(ctx.now)) {
            out.add(Codes.TLS_EXPIRED, shown, 0, null, "the certificate expired on " + DAY.format(until));
        } else if (until.isBefore(ctx.now.plus(SOON))) {
            out.add(Codes.TLS_EXPIRES_SOON, shown, 0, null, "the certificate expires on " + DAY.format(until));
        }
        if (from.isAfter(ctx.now)) {
            out.add(Codes.TLS_NOT_YET_VALID, shown, 0, null, "the certificate is valid from " + DAY.format(from));
        }
        if (c.getPublicKey() instanceof RSAPublicKey && ((RSAPublicKey) c.getPublicKey()).getModulus().bitLength() < 2048) {
            out.add(Codes.TLS_WEAK_KEY, shown, 0, null, "the key is RSA " + ((RSAPublicKey) c.getPublicKey()).getModulus().bitLength() + " bits");
        }
        boolean own = madeByServer(c);
        if (own) {
            List<String> has = names(c);
            List<String> missing = new ArrayList<String>();
            for (String n : sanEntries) {
                if (!has.contains(n)) {
                    missing.add(n);
                }
            }
            if (!missing.isEmpty()) {
                out.add(Codes.TLS_NAME_MISSING, shown, 0, "webserver.tls.san", "the certificate lacks " + String.join(", ", missing));
            }
        } else if (!selfSigned(c) && l.chain.length == 1) {
            out.add(Codes.TLS_NO_CHAIN, shown, 0, null, "the certificate of " + c.getSubjectX500Principal().getName()
                    + " comes without the certificates of " + c.getIssuerX500Principal().getName());
        }
        String fp;
        try {
            fp = ServerKeyStore.fingerprint(c);
        } catch (Exception e) {
            fp = "?";
        }
        out.ok(shown + ": " + (own ? "the server's own certificate" : selfSigned(c) ? "a self-signed certificate"
                : "a certificate of " + c.getIssuerX500Principal().getName()) + ", valid until " + DAY.format(until)
                + ", SHA-256 " + fp);
    }
}
