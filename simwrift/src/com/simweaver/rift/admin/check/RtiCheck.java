package com.simweaver.rift.admin.check;

import com.simweaver.common.config.SimwProperties;
import com.simweaver.common.hla.session.RtiLibrary;
import com.simweaver.common.hla.session.RtiSession;
import com.simweaver.junction.config.ConfigLoader;
import com.simweaver.junction.config.EndpointConfig;
import com.simweaver.junction.config.GatewayConfig;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 0.14.7: the HLA RTI libraries: for each HLA version the datasources and gateways use, is its RTI on the class
 * path (RTI_JAR); can each endpoint's own library (endpoint.hla.rtijar) be found and does it hold that version.
 * Nothing of the RTI is loaded or connected.
 */
final class RtiCheck implements Check {

    @Override
    public String area() {
        return "HLA RTI";
    }

    @Override
    public String part() {
        return "server";
    }

    @Override
    public void run(CheckContext ctx, Findings out) {
        Map<RtiSession.Version, Set<String>> needs = new LinkedHashMap<RtiSession.Version, Set<String>>();
        for (CheckContext.DatasourceFile d : ctx.datasources()) {
            if (d.skipped == null && d.isHla()) {
                need(needs, "IEEE1516-2025".equals(d.standard) ? RtiSession.Version.HLA_1516_2025 : RtiSession.Version.HLA_1516E,
                        "datasource " + d.name);
            }
        }
        SimwProperties s = ctx.settings();
        ConfigLoader.Result r = s.getBoolean("junction.enabled", s.getBoolean("junktion.enabled", true)) ? ctx.junctions() : null;
        if (r != null) {
            for (GatewayConfig g : r.getGateways()) {
                for (EndpointConfig e : g.getEndpoints().values()) {
                    if (e.getType() == null || !e.getType().isHla()) {
                        continue;
                    }
                    RtiSession.Version v = e.isHla4() ? RtiSession.Version.HLA_1516_2025 : RtiSession.Version.HLA_1516E;
                    String rtijar = e.getRtiJar() == null ? "" : e.getRtiJar().trim();
                    if (rtijar.isEmpty()) {
                        need(needs, v, "gateway " + g.getId());
                        continue;
                    }
                    String file = ctx.site.show(ctx.site.junctionsDir().resolve(g.getId() + ConfigLoader.GATEWAY_SUFFIX));
                    try {
                        RtiLibrary lib = RtiLibrary.fromSetting(rtijar, ctx.site.root.toFile());
                        String why = lib.unavailableReason(v);
                        if (why != null) {
                            out.add(Codes.RTI_JAR_MISSING, file, 0, g.getId() + "/" + e.getId(), g.getId() + ", endpoint " + e.getId() + ": " + why);
                        }
                    } catch (IllegalArgumentException | SecurityException x) {
                        out.add(Codes.RTI_JAR_MISSING, file, 0, g.getId() + "/" + e.getId(), g.getId() + ", endpoint " + e.getId()
                                + ": endpoint.hla.rtijar " + rtijar + ": " + x.getMessage());
                    }
                }
            }
        }
        RtiLibrary cp = RtiLibrary.classPath();
        List<String> have = new ArrayList<String>();
        for (RtiSession.Version v : RtiSession.Version.values()) {
            if (cp.isAvailable(v)) {
                have.add(v.label());
            }
        }
        out.ok("on the class path: " + (have.isEmpty() ? "no RTI" : String.join(", ", have)));
        for (Map.Entry<RtiSession.Version, Set<String>> n : needs.entrySet()) {
            if (cp.isAvailable(n.getKey())) {
                continue;
            }
            List<String> users = new ArrayList<String>(n.getValue());
            String who = users.size() <= 4 ? String.join(", ", users) : String.join(", ", users.subList(0, 4)) + " and " + (users.size() - 4) + " more";
            out.add(Codes.RTI_MISSING, null, 0, n.getKey().label(), "no " + n.getKey().label() + " RTI on the class path, used by " + who
                    + missingEntries());
        }
    }

    private static void need(Map<RtiSession.Version, Set<String>> needs, RtiSession.Version v, String who) {
        needs.computeIfAbsent(v, k -> new LinkedHashSet<String>()).add(who);
    }

    /** Class path entries that do not exist (RTI_JAR pointing nowhere), for the message. */
    static String missingEntries() {
        List<String> gone = new ArrayList<String>();
        for (String e : System.getProperty("java.class.path", "").split(File.pathSeparator)) {
            if (!e.trim().isEmpty() && !new File(e.trim()).exists()) {
                gone.add(e.trim());
            }
        }
        return gone.isEmpty() ? "" : " (" + String.join(", ", gone) + (gone.size() == 1 ? " does" : " do") + " not exist)";
    }
}
