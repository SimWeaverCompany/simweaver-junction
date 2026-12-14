package com.simweaver.rift.admin.check;

import com.simweaver.common.config.SimwPaths;
import com.simweaver.common.config.SiteFolders;
import com.simweaver.common.config.catalog.Catalogs;
import com.simweaver.common.dis.DisNetwork;
import com.simweaver.common.hla.session.DynamicFom;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 0.14.7: the Rift datasource configurations ({@code etc/datasources}): files the server skips, every key against
 * the catalog, names used twice, DIS interfaces this computer lacks, FOMs that cannot be read.
 */
final class DatasourceCheck implements Check {

    static final CheckContext.KeyCodes CODES = new CheckContext.KeyCodes(Codes.DSC_UNKNOWN_KEY, Codes.DSC_OLD_NAME,
            Codes.DSC_BAD_VALUE, null, null, Codes.DSC_SKIPPED);

    @Override
    public String area() {
        return "Datasources";
    }

    @Override
    public String part() {
        return "datasources";
    }

    @Override
    public void run(CheckContext ctx, Findings out) {
        if (!Files.isDirectory(ctx.site.etc)) {
            out.ok("none yet: the first start (or --init) makes " + ctx.site.show(ctx.site.etc) + " with the delivered samples");
            return;
        }
        Path dir = ctx.datasourceDir();
        if (!Files.isDirectory(dir)) {
            Path samples = ctx.site.program.resolve(SiteFolders.TEMPLATES).resolve("datasources");
            out.add(Codes.DSC_NO_FOLDER, ctx.site.show(dir), 0, null, ctx.site.show(dir) + " does not exist",
                    Files.isDirectory(samples) ? "Copy " + samples + " there, or set one up with --setup=datasources" : null);
            return;
        }
        Map<String, Path> names = new LinkedHashMap<String, Path>();
        List<String> used = new ArrayList<String>();
        for (CheckContext.DatasourceFile d : ctx.datasources()) {
            String shown = ctx.site.show(d.file);
            if (d.skipped != null) {
                out.add(Codes.DSC_SKIPPED, shown, 0, null, d.file.getFileName() + " is skipped: " + d.skipped);
                continue;
            }
            used.add(d.name);
            ctx.checkKeys(out, d.file, Catalogs.DATASOURCE, CODES);
            Path before = names.put(d.name.toLowerCase(java.util.Locale.ROOT), d.file);
            if (before != null) {
                out.add(Codes.DSC_SAME_NAME, shown, 0, d.name, "'" + d.name + "' is also the name of " + before.getFileName());
            }
            if ("DIS6".equals(d.standard) || "DIS7".equals(d.standard) || "CDIS".equals(d.standard)) {
                String nif = d.props.getString("datasource.dis.interface", "0.0.0.0");
                int port;
                try {
                    port = Integer.parseInt(d.props.getString("datasource.dis.port", "3000").trim());
                } catch (NumberFormatException e) {
                    continue;                                           // said as a bad value
                }
                try {
                    DisNetwork.parse(nif, port);
                } catch (IllegalArgumentException e) {
                    out.add(Codes.DSC_NO_INTERFACE, shown, 0, "datasource.dis.interface", d.name + ": " + e.getMessage());
                }
            }
            if (d.isHla()) {
                String[] fom = d.props.getStringArray("datasource.hla.foms");
                if (DynamicFom.isDynamic(fom) || fom.length == 0) {
                    continue;
                }
                boolean hla4 = "IEEE1516-2025".equals(d.standard);
                List<Path> roots = SimwPaths.fomRoots(hla4 ? "ieee1516-2025" : "ieee1516-2010",
                        d.props.getString("datasource.hla.customfomrootdir", "").trim());
                List<String> paths = new ArrayList<String>();
                for (String f : fom) {
                    if (!f.trim().isEmpty()) {
                        paths.add(SimwPaths.findFom(roots, f.trim(), null).getPath());
                    }
                }
                String p = ctx.fomProblem(paths, hla4);
                if (p != null) {
                    out.add(Codes.FOM_UNREADABLE, shown, 0, "datasource.hla.foms", d.name + ": " + p);
                }
            }
        }
        out.ok(ctx.site.show(dir) + ": " + used.size() + (used.size() == 1 ? " configuration" : " configurations")
                + (used.isEmpty() ? "" : " (" + String.join(", ", used) + ")"));
    }
}
