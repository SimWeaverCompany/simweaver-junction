package com.simweaver.rift.admin.flow;

import com.simweaver.common.config.SettingsFile;
import com.simweaver.common.rest.auth.ApiAuth;
import com.simweaver.common.rest.auth.ApiTokens;
import com.simweaver.rift.admin.files.ChangeSet;
import com.simweaver.rift.admin.term.Terminal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 0.14.7: the API tokens part of the wizard: the tokens of the token file (it holds their hashes only), a new token
 * (shown once), revoking one, and API authentication on or off.
 */
public final class TokenFlow {

    private final Admin a;
    private final Terminal t;

    public TokenFlow(Admin a) {
        this.a = a;
        this.t = a.t;
    }

    /** A token made into a change set: its name and the token (shown once the file is written). */
    static final class Made {
        final String name;
        final String token;

        Made(String name, String token) {
            this.name = name;
            this.token = token;
        }
    }

    Path tokenFile() {
        return ApiAuth.tokenFile(a.site.settings, a.site.root);
    }

    public void run() throws IOException {
        while (true) {
            Path tf = tokenFile();
            boolean auth = a.site.settings.getBoolean("api.auth.enabled", false);
            t.heading("API tokens: " + a.site.show(tf));
            List<ApiTokens.Token> tokens = Files.isRegularFile(tf) ? new ApiTokens(tf).tokens() : new ArrayList<ApiTokens.Token>();
            if (tokens.isEmpty()) {
                t.println("  no tokens");
            }
            for (ApiTokens.Token k : tokens) {
                t.println("  " + ServerFlow.pad(k.name()) + " made " + (k.created() == null ? "?" : k.created().replace('T', ' ').replace("Z", " UTC"))
                        + (k.expires() == null ? "" : ", " + (k.expiredAt(Instant.now()) ? "EXPIRED " : "valid through ") + k.expires())
                        + (k.description() == null || k.description().isEmpty() ? "" : "  (" + k.description() + ")"));
            }
            t.println("API authentication is " + (auth ? "on." : "off: tokens are not asked for until it is on."));
            t.println();
            String k;
            try {
                k = t.menu("Choose", Arrays.asList("1", "2", "3", "u", "q"), Arrays.asList(
                        "New token", "Revoke a token", "Turn API authentication " + (auth ? "off" : "on"), "Undo the last change", "Back to the main menu"));
            } catch (Terminal.Back | Terminal.Quit e) {
                return;
            }
            try {
                switch (k) {
                    case "1": {
                        ChangeSet cs = a.changes();
                        Made m = make(cs, tf);
                        if (m != null && cs.confirmAndWrite(t, a.backups)) {
                            ServerFlow.showToken(t, m.name, m.token);
                            t.println("Clients send it as  Authorization: Bearer " + m.token.substring(0, 8) + "...  ; a running server takes it at once.");
                        }
                        break;
                    }
                    case "2":
                        revoke(tf, tokens);
                        break;
                    case "3":
                        toggle(!auth);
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

    /** Asks for a new token's name, last day and note, and puts the token file with it into the change set. */
    Made make(ChangeSet cs, Path tf) throws IOException {
        List<String> taken = new ArrayList<String>();
        if (Files.isRegularFile(tf)) {
            for (ApiTokens.Token k : new ApiTokens(tf).tokens()) {
                taken.add(k.name());
            }
        }
        String name = t.require("Token name (who or what uses it)", null,
                "Letters, digits, '.', '_' or '-', at most 64, first a letter or digit: ops-dashboard, alice.", x -> {
                    if (!x.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")) {
                        return "letters, digits, '.', '_' or '-' (at most 64), first a letter or digit";
                    }
                    return taken.contains(x) ? "there is a token named " + x + " already" : null;
                });
        String ex = t.ask("Last valid day, yyyy-mm-dd (Enter: no end)", null, "The token is refused after this day (UTC).", x -> {
            try {
                return LocalDate.parse(x).isBefore(LocalDate.now(ZoneOffset.UTC)) ? "that day is past" : null;
            } catch (DateTimeParseException e) {
                return "a date such as 2027-06-30";
            }
        });
        String note = t.ask("A note (Enter: none)", null, "For people reading the token file.", null);
        Path tmpDir = Files.createTempDirectory("simw-token");
        try {
            Path tmp = tmpDir.resolve("tokens");
            if (Files.isRegularFile(tf)) {
                Files.copy(tf, tmp);
            }
            String token = ApiTokens.addToFile(tmp, name, ex == null || ex.isEmpty() ? null : LocalDate.parse(ex), note);
            cs.text(tf, new String(Files.readAllBytes(tmp), StandardCharsets.UTF_8), true);
            return new Made(name, token);
        } finally {
            ServerFlow.deleteTree(tmpDir);
        }
    }

    private void revoke(Path tf, List<ApiTokens.Token> tokens) throws IOException {
        if (tokens.isEmpty()) {
            t.println("There is no token to revoke.");
            return;
        }
        List<String> names = new ArrayList<String>();
        for (ApiTokens.Token k : tokens) {
            names.add(k.name());
        }
        int c = t.choose("Which token", names, -1);
        SettingsFile f = SettingsFile.read(tf);
        for (String key : new ArrayList<String>(f.keys())) {
            if (key.startsWith("token." + names.get(c) + ".")) {
                f.remove(key);
            }
        }
        ChangeSet cs = a.changes();
        cs.edit(tf, f, true);
        if (cs.confirmAndWrite(t, a.backups)) {
            t.println("A running server refuses the token at once; browsers signed in with it are signed out.");
        }
    }

    private void toggle(boolean on) throws IOException {
        Path file = a.serverSettingsFile();
        SettingsFile f = SettingsFile.read(file);
        Admin.set(f, "api.auth.enabled", Boolean.toString(on));
        ChangeSet cs = a.changes();
        Made m = null;
        if (on) {
            Path tf = tokenFile();
            boolean any = false;
            if (Files.isRegularFile(tf)) {
                for (ApiTokens.Token k : new ApiTokens(tf).tokens()) {
                    any |= !k.expiredAt(Instant.now());
                }
            }
            if (!any) {
                t.warn("There is no valid token: make one now, or nobody can use the API or sign in.");
                m = make(cs, tf);
            }
        }
        cs.edit(file, f, ServerFlow.secretIn(f));
        if (cs.confirmAndWrite(t, a.backups)) {
            if (m != null) {
                ServerFlow.showToken(t, m.name, m.token);
            }
            a.restartNote();
            a.refresh();
        }
    }
}
