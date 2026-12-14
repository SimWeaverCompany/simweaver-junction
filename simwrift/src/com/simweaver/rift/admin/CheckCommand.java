package com.simweaver.rift.admin;

import com.simweaver.common.config.SimwProperties;
import com.simweaver.rift.Version;
import com.simweaver.rift.admin.check.CheckContext;
import com.simweaver.rift.admin.check.CheckRunner;
import com.simweaver.rift.admin.check.Findings;
import com.simweaver.rift.admin.check.Report;

import java.io.PrintStream;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 0.14.7: {@code --check}: checks the site's configuration as the server would read it, prints a report and stops.
 * Nothing is changed and nothing connects to other computers unless {@code --probe} is given.
 *
 * <pre>
 * --check                    everything
 * --check=junctions,j2j      parts: server, junctions, datasources, j2j
 * --json                     the report as JSON (for monitoring)
 * --strict                   warnings count as errors (exit 2)
 * --probe                    also try the ports and resolve the J2J members' names
 * --plain                    no colour
 * </pre>
 *
 * Exit code: 0 nothing to do, 1 warnings, 2 errors (3: the check itself could not run).
 */
public final class CheckCommand {

    private CheckCommand() {
    }

    /** The parts named by {@code --check=…} (empty: all). */
    static Set<String> parts(SimwProperties args) {
        Set<String> r = new LinkedHashSet<String>();
        String v = args.getString("check", "").trim().toLowerCase(Locale.ROOT);
        if (v.isEmpty() || v.equals("true") || v.equals("all")) {
            return r;
        }
        for (String p : v.split("[,;\\s]+")) {
            if (!p.isEmpty()) {
                r.add(p.equals("datasource") ? "datasources" : p.equals("junction") || p.equals("gateways") ? "junctions" : p);
            }
        }
        return r;
    }

    /** Whether to colour the text: a terminal, no --plain, no NO_COLOR. */
    public static boolean colour(SimwProperties args) {
        if (args.getBoolean("plain", false) || System.getenv("NO_COLOR") != null || System.console() == null) {
            return false;
        }
        String term = System.getenv("TERM");
        if (term != null && term.equals("dumb")) {
            return false;
        }
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
        return !windows || System.getenv("WT_SESSION") != null || System.getenv("ConEmuANSI") != null || term != null;
    }

    /** Runs the check; returns the exit code. */
    public static int run(Site site, SimwProperties args, PrintStream out, PrintStream err) {
        Set<String> parts = parts(args);
        CheckContext ctx = new CheckContext(site, args.getBoolean("probe", false));
        Findings f;
        try {
            f = CheckRunner.standard().run(ctx, parts);
        } catch (IllegalArgumentException e) {
            err.println("--check: " + e.getMessage());
            return 3;
        }
        if (args.getBoolean("json", false)) {
            out.println(Report.json(ctx, f));
        } else {
            Report.text(ctx, f, Version.PRODUCT_NAME + " " + Version.getVersion() + ": configuration check"
                    + (parts.isEmpty() ? "" : " (" + String.join(", ", parts) + ")"), colour(args), out);
        }
        out.flush();
        return f.exitCode(args.getBoolean("strict", false));
    }
}
