package com.simweaver.rift.admin.check;

import com.simweaver.common.config.SimwProperties;
import com.simweaver.common.config.SiteFolders;
import com.simweaver.common.config.catalog.Catalogs;
import com.simweaver.common.config.catalog.SettingsCatalog;
import com.simweaver.junction.config.ConfigLoader;
import com.simweaver.junction.config.EndpointConfig;
import com.simweaver.junction.config.GatewayConfig;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 0.14.7: the Junction gateways: what the Junction page would say about each (errors, warnings), every key of the
 * gateway and kit files against the catalog, gateways that start by themselves but cannot, gateways started
 * together that join the same two places, kits nobody uses, samples of this release the site lacks.
 */
final class JunctionCheck implements Check {

    static final CheckContext.KeyCodes CODES = new CheckContext.KeyCodes(Codes.JNC_UNKNOWN_KEY, Codes.JNC_OLD_NAME,
            Codes.JNC_BAD_VALUE, null, null, Codes.JNC_FOLDER_PROBLEM);

    @Override
    public String area() {
        return "Junction";
    }

    @Override
    public String part() {
        return "junctions";
    }

    @Override
    public void run(CheckContext ctx, Findings out) throws IOException {
        SimwProperties s = ctx.settings();
        if (!s.getBoolean("junction.enabled", s.getBoolean("junktion.enabled", true))) {
            out.add(Codes.JNC_OFF, null, 0, "junction.enabled", "Junction is off: the gateways are not checked");
            return;
        }
        if (!Files.isDirectory(ctx.site.etc)) {
            out.ok("none yet: the first start (or --init) makes " + ctx.site.show(ctx.site.etc) + " with the delivered samples");
            return;
        }
        Path dir = ctx.site.junctionsDir();
        ConfigLoader.Result r = ctx.junctions();
        if (r == null) {
            out.add(Codes.JNC_NO_FOLDER, ctx.site.show(dir), 0, null, ctx.site.show(dir) + " does not exist");
            return;
        }
        for (String p : r.getProblems()) {
            out.add(Codes.JNC_FOLDER_PROBLEM, ctx.site.show(dir), 0, null, p);
        }
        // the keys of every file
        keys(ctx, out, dir, ConfigLoader.GATEWAY_SUFFIX, Catalogs.GATEWAY);
        keys(ctx, out, dir.resolve("endpoints"), ConfigLoader.ENDPOINT_SUFFIX, Catalogs.ENDPOINT);
        keys(ctx, out, dir.resolve("routers"), ConfigLoader.ROUTER_SUFFIX, Catalogs.ROUTER);
        // each gateway as the page shows it
        int valid = 0;
        List<GatewayConfig> auto = new ArrayList<GatewayConfig>();
        for (GatewayConfig g : r.getGateways()) {
            String file = ctx.site.show(dir.resolve(g.getId() + ConfigLoader.GATEWAY_SUFFIX));
            if (g.isAutostart()) {
                auto.add(g);
                if (!g.isValid() || !g.getUnresolved().isEmpty()) {
                    out.add(Codes.JNC_AUTOSTART_FAILS, file, 0, g.getId(), g.getId() + " starts with the server but cannot: "
                            + (!g.getErrors().isEmpty() ? String.join("; ", g.getErrors())
                            : "no value for " + String.join(", ", g.getUnresolved())),
                            g.getErrors().isEmpty() ? "Give the variables defaults (junction.groupvar.<name>=...), or set junction.autostart=false" : null);
                }
            }
            if (g.isValid()) {
                valid++;
                foms(ctx, out, file, g);
            } else if (!g.isAutostart()) {
                out.add(Codes.JNC_INVALID, file, 0, g.getId(), g.getId() + ": " + String.join("; ", g.getErrors()));
            }
            for (String w : g.getWarnings()) {
                out.add(Codes.JNC_WARNING, file, 0, g.getId(), g.getId() + ": " + w);
            }
        }
        sameTargets(ctx, out, dir, auto);
        unusedKits(ctx, out, dir, r);
        newSamples(ctx, out, dir);
        out.ok(ctx.site.show(dir) + ": " + r.getGateways().size() + " gateways (" + valid + " can start, "
                + auto.size() + " start with the server), " + r.getEndpointKits().size() + " endpoint kits, "
                + r.getRouterKits().size() + " router kits");
    }

    private static void keys(CheckContext ctx, Findings out, Path dir, String suffix, SettingsCatalog cat) throws IOException {
        if (!Files.isDirectory(dir)) {
            return;
        }
        List<Path> files = new ArrayList<Path>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*" + suffix)) {
            for (Path f : ds) {
                if (Files.isRegularFile(f)) {
                    files.add(f);
                }
            }
        }
        Collections.sort(files);
        for (Path f : files) {
            ctx.checkKeys(out, f, cat, CODES);
        }
    }

    /** Where an endpoint connects, for comparing gateways; null when it has no fixed place. */
    static String place(EndpointConfig e) {
        if (e.getType() == null) {
            return null;
        }
        if (e.getType().isHla()) {
            String fed = e.getFederation() == null ? "" : e.getFederation().trim();
            return fed.isEmpty() ? null : "HLA federation " + fed + (e.getRtiAddress() == null || e.getRtiAddress().trim().isEmpty()
                    ? "" : " at " + e.getRtiAddress().trim());
        }
        if (e.getType().isDis() || e.getType().isCdis()) {
            String nif = e.getDisInterface() == null ? "" : e.getDisInterface().trim();
            return e.getType().name() + " port " + e.getDisPort() + (nif.isEmpty() || "0.0.0.0".equals(nif) ? "" : " on " + nif);
        }
        return null;
    }

    /** Two gateways that start together and connect the same two places move the same traffic twice. */
    private static void sameTargets(CheckContext ctx, Findings out, Path dir, List<GatewayConfig> auto) {
        for (int i = 0; i < auto.size(); i++) {
            Set<String> a = places(auto.get(i));
            for (int j = i + 1; j < auto.size(); j++) {
                Set<String> both = new LinkedHashSet<String>(places(auto.get(j)));
                both.retainAll(a);
                if (both.size() >= 2) {
                    GatewayConfig g = auto.get(j);
                    out.add(Codes.JNC_SAME_TARGET, ctx.site.show(dir.resolve(g.getId() + ConfigLoader.GATEWAY_SUFFIX)), 0, g.getId(),
                            auto.get(i).getId() + " and " + g.getId() + " both start with the server and both connect "
                                    + String.join(" and ", both),
                            "Start only one of them (junction.autostart=false on the other)");
                }
            }
        }
    }

    private static Set<String> places(GatewayConfig g) {
        Set<String> r = new LinkedHashSet<String>();
        for (EndpointConfig e : g.getEndpoints().values()) {
            String p = place(e);
            if (p != null) {
                r.add(p);
            }
        }
        return r;
    }

    private static Path canonical(Path p) {
        try {
            return p.toRealPath();
        } catch (IOException e) {
            return p.toAbsolutePath().normalize();
        }
    }

    private static void unusedKits(CheckContext ctx, Findings out, Path dir, ConfigLoader.Result r) throws IOException {
        Set<Path> used = new LinkedHashSet<Path>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*" + ConfigLoader.GATEWAY_SUFFIX)) {
            for (Path g : ds) {
                SimwProperties p = new SimwProperties().setExpandVariables(false);
                try {
                    p.load(g);
                } catch (IOException | RuntimeException e) {
                    continue;
                }
                for (String k : p.getKeys()) {
                    if (k.matches("junction\\.endpoint\\.[A-Za-z0-9_-]+") || k.equals("junction.router")) {
                        String v = p.getString(k, "").trim();
                        if (!v.isEmpty()) {
                            File f = new File(v);
                            used.add(canonical(f.isAbsolute() ? f.toPath() : dir.resolve(v)));
                        }
                    }
                }
            }
        }
        List<String> unused = new ArrayList<String>();
        for (String sub : new String[] {"endpoints", "routers"}) {
            Path d = dir.resolve(sub);
            if (!Files.isDirectory(d)) {
                continue;
            }
            String suffix = sub.equals("endpoints") ? ConfigLoader.ENDPOINT_SUFFIX : ConfigLoader.ROUTER_SUFFIX;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(d, "*" + suffix)) {
                for (Path f : ds) {
                    if (!used.contains(canonical(f))) {
                        unused.add(sub + "/" + f.getFileName());
                    }
                }
            }
        }
        if (!unused.isEmpty()) {
            Collections.sort(unused);
            out.add(Codes.JNC_UNUSED_KITS, ctx.site.show(dir), 0, null, unused.size() + (unused.size() == 1 ? " kit" : " kits")
                    + " no gateway uses: " + (unused.size() <= 6 ? String.join(", ", unused)
                    : String.join(", ", unused.subList(0, 6)) + " and " + (unused.size() - 6) + " more"));
        }
    }

    /** Samples a new site gets that this site's folder lacks (a site made with an older release). */
    private static void newSamples(CheckContext ctx, Findings out, Path dir) throws IOException {
        Path samples = ctx.site.program.resolve(SiteFolders.TEMPLATES).resolve("junctions");
        if (!Files.isDirectory(samples) || canonical(samples).equals(canonical(dir))) {
            return;
        }
        List<String> missing = new ArrayList<String>();
        try (Stream<Path> st = Files.walk(samples)) {
            st.filter(Files::isRegularFile).forEach(f -> {
                Path rel = samples.relativize(f);
                if (!Files.exists(dir.resolve(rel.toString()))) {
                    missing.add(rel.toString().replace('\\', '/'));
                }
            });
        }
        if (!missing.isEmpty()) {
            Collections.sort(missing);
            String list = missing.size() <= 6 ? String.join(", ", missing)
                    : String.join(", ", missing.subList(0, 6)) + " and " + (missing.size() - 6) + " more";
            out.add(Codes.JNC_NEW_SAMPLES, ctx.site.show(dir), 0, null, missing.size() + " delivered sample files are not in "
                    + ctx.site.show(dir) + ": " + list, "They are in " + samples + "; copy the ones you want");
        }
    }

    /** The FOMs of a gateway's HLA endpoints (and J2J object endpoints): can they be read and merged. */
    private static void foms(CheckContext ctx, Findings out, String file, GatewayConfig g) {
        for (EndpointConfig e : g.getEndpoints().values()) {
            if (e.getType() == null) {
                continue;
            }
            List<List<String>> sets = new ArrayList<List<String>>();
            if (e.getType().isHla()) {
                sets.add(e.isDynamicFom() ? e.getCreateFomPaths() : e.getFomPaths());
            } else if (e.getType().isJ2j() && e.isJ2jObjects()) {
                sets.add(e.getJ2jFomPaths());
            }
            for (List<String> fom : sets) {
                if (fom == null || fom.isEmpty()) {
                    continue;
                }
                String p = ctx.fomProblem(fom, e.getType().isHla() && e.isHla4());
                if (p != null) {
                    out.add(Codes.FOM_UNREADABLE, file, 0, g.getId() + "/" + e.getId(), g.getId() + ", endpoint " + e.getId() + ": " + p);
                }
            }
        }
    }
}
