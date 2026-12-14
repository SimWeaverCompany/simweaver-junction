package com.simweaver.rift.admin.check;

import com.simweaver.common.config.SimwPaths;
import com.simweaver.common.config.SimwProperties;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 0.14.7: the map view's files, found as {@link com.simweaver.rift.map.MapService} finds them, without opening the
 * rasters (that starts tile makers and takes long for large maps).
 */
public final class MapCheck implements Check {

    @Override
    public String area() {
        return "Maps";
    }

    @Override
    public String part() {
        return "server";
    }

    static boolean isImage(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        return f.isFile() && (n.endsWith(".tif") || n.endsWith(".tiff") || n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg"));
    }

    static String id(File f) {
        return f.getName().replaceFirst("\\.[^.]+$", "").replaceAll("[^A-Za-z0-9_.-]", "_");
    }

    private static File resolve(File base, String path) {
        File f = new File(path);
        return f.isAbsolute() ? f : new File(base, path);
    }

    /** The ids of the maps the server finds with these settings (map.file, map.files, map.dir), in its order. */
    public static Set<String> mapIds(SimwProperties s, File site) {
        Findings ignore = new Findings();
        return find(s, site, ignore, null);
    }

    @Override
    public void run(CheckContext ctx, Findings out) {
        SimwProperties s = ctx.settings();
        if (!s.getBoolean("map.enabled", true)) {
            out.ok("the map view is off (map.enabled=false)");
            return;
        }
        find(s, ctx.site.root.toFile(), out, ctx);
    }

    private static Set<String> find(SimwProperties s, File site, Findings out, CheckContext ctx) {
        java.util.function.Function<File, String> show = f -> ctx == null ? f.getPath() : ctx.site.show(f.toPath());
        Set<String> ids = new LinkedHashSet<String>();
        String file = s.getString("map.file", "").trim();
        if (!file.isEmpty()) {
            File f = resolve(site, file);
            if (isImage(f)) {
                ids.add(id(f));
            } else {
                out.add(Codes.MAP_FILE_MISSING, show.apply(f), 0, "map.file", "map.file " + f
                        + (f.isFile() ? " is not a .tif, .tiff, .png or .jpg" : " not found"));
            }
        }
        for (String x : s.getString("map.files", "").split(";")) {
            if (x.trim().isEmpty()) {
                continue;
            }
            File f = resolve(site, x.trim());
            if (isImage(f)) {
                ids.add(id(f));
            } else {
                out.add(Codes.MAP_FILE_MISSING, show.apply(f), 0, "map.files", "map.files: " + f
                        + (f.isFile() ? " is not a .tif, .tiff, .png or .jpg" : " not found"));
            }
        }
        List<File> dirs = new ArrayList<File>();
        String mapDir = s.getString("map.dir", "").trim();
        if (!mapDir.isEmpty()) {
            File d = resolve(site, mapDir);
            if (!d.isDirectory()) {
                out.add(Codes.MAP_FOLDER_MISSING, show.apply(d), 0, "map.dir", "map.dir " + d + " does not exist");
            }
            dirs.add(d);
        } else {
            dirs.add(new File(site, "maps/raster"));
            dirs.add(SimwPaths.delivered("maps", "raster").toFile());
        }
        for (File d : dirs) {
            File[] top = d.listFiles();
            if (top == null) {
                continue;
            }
            Arrays.sort(top, Comparator.comparing(File::getName));
            for (File f : top) {
                if (f.isDirectory()) {
                    File[] inner = f.listFiles();
                    if (inner != null) {
                        Arrays.sort(inner, Comparator.comparing(File::getName));
                        for (File g : inner) {
                            if (isImage(g)) {
                                ids.add(id(g));
                                break;
                            }
                        }
                    }
                } else if (isImage(f)) {
                    ids.add(id(f));
                }
            }
        }
        String def = s.getString("map.default", "").trim();
        if (!def.isEmpty() && file.isEmpty() && !ids.contains(def)) {
            out.add(Codes.MAP_DEFAULT_UNKNOWN, null, 0, "map.default", "map.default=" + def + " is not one of the maps"
                    + (ids.isEmpty() ? "" : " (" + String.join(", ", ids) + ")"));
        }
        if (ids.isEmpty()) {
            out.add(Codes.MAP_NONE, null, 0, null, "no background map found");
        } else {
            out.ok(ids.size() + (ids.size() == 1 ? " map: " : " maps: ") + String.join(", ", ids));
        }
        for (String x : s.getString("map.overlays", "").split(";")) {
            if (x.trim().isEmpty()) {
                continue;
            }
            File f = resolve(site, x.trim());
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (!f.isFile() || !(n.endsWith(".shp") || n.endsWith(".zip"))) {
                out.add(Codes.MAP_OVERLAY_MISSING, show.apply(f), 0, "map.overlays", "map.overlays: " + f
                        + (f.isFile() ? " is not a .shp or .zip file" : " not found"));
            }
        }
        String ov = s.getString("map.overlays.dir", "").trim();
        if (!ov.isEmpty() && !resolve(site, ov).isDirectory()) {
            out.add(Codes.MAP_FOLDER_MISSING, show.apply(resolve(site, ov)), 0, "map.overlays.dir",
                    "map.overlays.dir " + resolve(site, ov) + " does not exist");
        }
        return ids;
    }
}
