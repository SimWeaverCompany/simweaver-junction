package com.simweaver.rift.admin;

import com.simweaver.common.config.SimwProperties;
import com.simweaver.rift.Version;
import com.simweaver.rift.admin.check.CheckContext;
import com.simweaver.rift.admin.check.CheckRunner;
import com.simweaver.rift.admin.check.Code;
import com.simweaver.rift.admin.check.Findings;
import com.simweaver.rift.admin.check.Report;
import com.simweaver.rift.admin.flow.Admin;
import com.simweaver.rift.admin.flow.DatasourceFlow;
import com.simweaver.rift.admin.flow.ServerFlow;
import com.simweaver.rift.admin.flow.TokenFlow;
import com.simweaver.rift.admin.term.Terminal;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.attribute.UserPrincipal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 0.14.7: {@code --setup}, the setup wizard: a menu of the parts of the configuration; each part asks its questions,
 * shows what it will write, writes it with a backup and checks it.
 *
 * <pre>
 * --setup                  the main menu
 * --setup=server | check | datasources | tokens | junctions | j2j   straight to one part
 * --plain                  no colour
 * </pre>
 */
public final class SetupCommand {

    static final List<String> PARTS = Arrays.asList("server", "check", "junctions", "j2j", "datasources", "tokens");

    private final Admin a;
    private final Terminal t;

    public SetupCommand(Terminal t, Site site) {
        this.t = t;
        this.a = new Admin(t, site);
    }

    /** Runs the wizard from the command line; returns the exit code. */
    public static int run(Site site, SimwProperties args) {
        String part = args.getString("setup", "").trim().toLowerCase(Locale.ROOT);
        if (part.equals("true") || part.equals("all")) {
            part = "";
        }
        if (!part.isEmpty() && !PARTS.contains(part)) {
            System.err.println("--setup=" + part + ": the parts are " + String.join(", ", PARTS));
            return 3;
        }
        Terminal t = Terminal.system(CheckCommand.colour(args));
        try {
            return new SetupCommand(t, site).run(part);
        } catch (IOException e) {
            System.err.println("The wizard stopped: " + e.getMessage());
            return 2;
        }
    }

    /** The wizard: one part, or the main menu. */
    public int run(String part) throws IOException {
        t.println(Version.PRODUCT_NAME + " " + Version.getVersion() + ": setup");
        owner();
        t.conventions();
        if (!part.isEmpty()) {
            try {
                part(part);
            } catch (Terminal.Back | Terminal.Quit e) {
                // done
            }
            return 0;
        }
        while (true) {
            CheckContext ctx = a.freshContext();
            Findings f = CheckRunner.standard().run(ctx, Collections.<String>emptySet());
            t.println();
            List<String> head = Report.header(ctx, "");
            for (String l : head.subList(1, head.size())) {
                t.println("  " + l);
            }
            t.println("  Check:   " + f.summary() + (f.count(Code.Severity.ERROR) + f.count(Code.Severity.WARN) > 0 ? " (2 for details)" : ""));
            t.println();
            String k;
            try {
                k = t.menu("Choose", Arrays.asList("1", "2", "3", "4", "5", "6", "u", "q"), Arrays.asList(
                        ServerFlow.pad("Server settings") + "port " + ctx.settings().getString("webserver.port", "8843")
                                + ", API authentication " + (ctx.settings().getBoolean("api.auth.enabled", false) ? "on" : "off"),
                        "Check the configuration",
                        ServerFlow.pad("Junction gateways") + gateways(ctx),
                        ServerFlow.pad("J2J network") + (ctx.j2j().isEnabled() ? ctx.j2j().members().size() + " members" : "off"),
                        ServerFlow.pad("Rift datasources") + ctx.datasources().size() + " configurations",
                        "API tokens",
                        "Undo the last change",
                        "Quit"));
            } catch (Terminal.Back | Terminal.Quit e) {
                return 0;
            }
            if (k.equals("q")) {
                return 0;
            }
            try {
                switch (k) {
                    case "1":
                        part("server");
                        break;
                    case "2":
                        part("check");
                        break;
                    case "3":
                        part("junctions");
                        break;
                    case "4":
                        part("j2j");
                        break;
                    case "5":
                        part("datasources");
                        break;
                    case "6":
                        part("tokens");
                        break;
                    default:
                        a.undo();
                        break;
                }
            } catch (Terminal.Back | Terminal.Quit e) {
                // back to the menu
            }
        }
    }

    private static String gateways(CheckContext ctx) {
        if (!ctx.settings().getBoolean("junction.enabled", ctx.settings().getBoolean("junktion.enabled", true))) {
            return "Junction off";
        }
        com.simweaver.junction.config.ConfigLoader.Result r = ctx.junctions();
        if (r == null) {
            return "no folder";
        }
        int bad = 0;
        for (com.simweaver.junction.config.GatewayConfig g : r.getGateways()) {
            if (!g.isValid()) {
                bad++;
            }
        }
        return r.getGateways().size() + " configurations" + (bad > 0 ? ", " + bad + " with errors" : "");
    }

    private void part(String p) throws IOException {
        switch (p) {
            case "server":
                new ServerFlow(a).run();
                break;
            case "check": {
                CheckContext ctx = a.freshContext();
                Findings f = CheckRunner.standard().run(ctx, Collections.<String>emptySet());
                Report.text(ctx, f, "Configuration check", t.colour(), t.out());
                t.pause();
                break;
            }
            case "datasources":
                new DatasourceFlow(a).run();
                break;
            case "tokens":
                new TokenFlow(a).run();
                break;
            default:
                t.heading(p.equals("j2j") ? "J2J network" : "Junction gateways");
                t.println("This part of the wizard comes in a later release. Until then: the "
                        + (p.equals("j2j") ? "J2J page of the Web UI and the install guide, section 2.8"
                        : "Config Assistant of the Junction page and junction.md") + ";");
                t.println("the check (2) already checks " + (p.equals("j2j") ? "the member list and key." : "every gateway and kit file."));
                t.pause();
        }
    }

    /** Warns when the wizard runs as another account than the site's owner (root for a service's site). */
    private void owner() {
        try {
            UserPrincipal o = Files.getOwner(a.site.root);
            String me = System.getProperty("user.name");
            if (o != null && me != null && !o.getName().equals(me) && !o.getName().endsWith("\\" + me)) {
                t.warn("The site belongs to " + o.getName() + ", the wizard runs as " + me + ": files it writes may not be readable by the server.");
                t.warn("Run it as the site's owner, e.g.  sudo -u " + o.getName() + " " + "run.sh --root=" + a.site.root + " --setup");
            }
        } catch (IOException | UnsupportedOperationException e) {
            // no owner to compare
        }
    }
}
