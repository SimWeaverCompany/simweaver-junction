package com.simweaver.rift.admin.check;

import com.simweaver.common.config.SimwProperties;
import com.simweaver.common.rest.auth.ApiAuth;
import com.simweaver.common.rest.auth.ApiTokens;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 0.14.7: who can use the server: API authentication and its tokens, MCP, files with secrets that other accounts
 * can read, the log leaving the computer unencrypted.
 */
final class SecurityCheck implements Check {

    @Override
    public String area() {
        return "Security";
    }

    @Override
    public String part() {
        return "server";
    }

    @Override
    public void run(CheckContext ctx, Findings out) throws IOException {
        SimwProperties s = ctx.settings();
        boolean auth = s.getBoolean("api.auth.enabled", false);
        Path tokenFile = ApiAuth.tokenFile(s, ctx.site.root);
        if (!auth) {
            out.add(Codes.SEC_AUTH_OFF, null, 0, "api.auth.enabled", "API authentication is off");
        }
        if (s.getBoolean("mcp.enabled", false) && !auth && s.getBoolean("mcp.allowremotewithoutauth", false)) {
            out.add(Codes.SEC_MCP_OPEN, null, 0, "mcp.allowremotewithoutauth",
                    "mcp.enabled and mcp.allowremotewithoutauth are on, API authentication is off");
        }
        if (Files.isRegularFile(tokenFile)) {
            ApiTokens t = new ApiTokens(tokenFile);
            String shown = ctx.site.show(tokenFile);
            for (String p : t.problems()) {
                out.add(Codes.SEC_TOKEN_FILE, shown, lineOf(p), null, p);
            }
            int valid = 0;
            List<String> expired = new ArrayList<String>();
            for (ApiTokens.Token k : t.tokens()) {
                if (k.expiredAt(ctx.now)) {
                    expired.add(k.name());
                } else {
                    valid++;
                }
            }
            if (!expired.isEmpty()) {
                out.add(Codes.SEC_TOKENS_EXPIRED, shown, 0, null, "expired: " + String.join(", ", expired));
            }
            if (auth && valid == 0) {
                out.add(Codes.SEC_NO_TOKENS, shown, 0, null, shown + " holds no valid token");
            } else if (auth) {
                out.ok("API authentication on, " + valid + (valid == 1 ? " valid token" : " valid tokens") + " in " + shown);
            }
        } else if (auth) {
            out.add(Codes.SEC_NO_TOKENS, ctx.site.show(tokenFile), 0, null, ctx.site.show(tokenFile) + " does not exist");
        }
        // the default key store password with a certificate of one's own
        TlsCheck.Loaded l = TlsCheck.load(ctx);
        if (l != null && l.chain != null && !TlsCheck.madeByServer(l.chain[0])
                && "password".equals(s.getString("webserver.keystore.pwd", "password"))) {
            X509Certificate c = l.chain[0];
            out.add(Codes.SEC_DEFAULT_PASSWORD, ctx.site.show(ctx.site.keyStore()), 0, "webserver.keystore.pwd",
                    "the key store of " + c.getSubjectX500Principal().getName() + " has the password 'password'");
        }
        if (s.getBoolean("syslog.enabled", false) && !"tls".equalsIgnoreCase(s.getString("syslog.protocol", "udp").trim())) {
            out.add(Codes.SEC_SYSLOG_PLAIN, null, 0, "syslog.protocol", "syslog.protocol is " + s.getString("syslog.protocol", "udp").trim()
                    + " to " + s.getString("syslog.host", "?"));
        }
        readableSecrets(ctx, out, tokenFile);
    }

    /** Whether a settings file sets a password other than the default 'password'. */
    static boolean holdsSecret(Path f) {
        try {
            com.simweaver.common.config.SettingsFile sf = com.simweaver.common.config.SettingsFile.read(f);
            for (String k : new String[] {"webserver.keystore.pwd", "j2j.fallback.keystorepwd", "syslog.tls.truststorepassword"}) {
                String v = sf.get(k);
                if (v != null && !v.trim().isEmpty() && !v.trim().equals("password") && !v.contains("${")) {
                    return true;
                }
            }
        } catch (IOException e) {
            return false;
        }
        return false;
    }

    /** "line 12: …" → 12, else 0. */
    static int lineOf(String problem) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)\\bline (\\d+)").matcher(problem);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private static void readableSecrets(CheckContext ctx, Findings out, Path tokenFile) throws IOException {
        if (!FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            return;
        }
        Set<Path> files = new LinkedHashSet<Path>();
        files.add(ctx.site.keyStore());
        files.add(tokenFile);
        files.add(ctx.j2jKeyFile());
        String fb = ctx.settings().getString("j2j.fallback.keystore", "").trim();
        if (!fb.isEmpty()) {
            files.add(ctx.site.path("j2j.fallback.keystore", fb));
        }
        files.addAll(ctx.serverSettingsFiles());       // it may hold the key store's password
        for (Path f : files) {
            if (!Files.isRegularFile(f)) {
                continue;
            }
            Set<PosixFilePermission> p = Files.getPosixFilePermissions(f);
            if (p.contains(PosixFilePermission.OTHERS_READ)) {
                boolean settings = f.getFileName().toString().equals("server.root.settings");
                if (settings && !holdsSecret(f)) {
                    continue;                                   // no secrets in it
                }
                out.add(Codes.SEC_SECRET_READABLE, ctx.site.show(f), 0, null, ctx.site.show(f) + " can be read by every account on this computer"
                        + (settings ? " (it holds a password)" : ""));
            }
        }
    }
}
