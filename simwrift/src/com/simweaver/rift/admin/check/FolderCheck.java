package com.simweaver.rift.admin.check;

import com.simweaver.common.config.SimwPaths;
import com.simweaver.common.config.SiteFolders;
import com.simweaver.junction.config.ConfigLoader;
import com.simweaver.rift.admin.Site;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 0.14.7: the site's folders: can the server write them, is there room, which files hide delivered ones, which
 * files in the configuration folders are not read because of their names.
 */
final class FolderCheck implements Check {

    /** Below this much free space (bytes) the disk is low. */
    static final long LOW_DISK = 512L * 1024 * 1024;

    @Override
    public String area() {
        return "Folders";
    }

    @Override
    public String part() {
        return "server";
    }

    @Override
    public void run(CheckContext ctx, Findings out) throws IOException {
        Site site = ctx.site;
        if (!Files.isDirectory(site.root)) {
            out.add(Codes.FLD_SITE_NOT_WRITABLE, site.root.toString(), 0, null, "the site folder " + site.root + " does not exist",
                    "Make it, or start with --root=<the site folder>");
            return;
        }
        if (!Files.isWritable(site.root)) {
            out.add(Codes.FLD_SITE_NOT_WRITABLE, site.root.toString(), 0, null, "the site folder " + site.root + " cannot be written by "
                    + System.getProperty("user.name"));
        } else {
            out.ok("site " + site.root + " can be written");
        }
        if (SimwPaths.isMoved()) {
            out.add(Codes.FLD_ETCDIR, site.show(site.etc), 0, "etcdir", "the configuration folder is " + site.etc + " (etcdir)");
        }
        if (!Files.isDirectory(site.etc)) {
            out.add(Codes.FLD_NO_ETC, site.show(site.etc), 0, null, site.show(site.etc) + " does not exist yet");
        } else {
            out.ok("configuration " + site.show(site.etc));
        }
        changedSinceStart(ctx, out);
        disk(site, out);
        logFolder(ctx, out);
        shadowed(ctx, out);
        names(ctx, out);
    }

    private static void changedSinceStart(CheckContext ctx, Findings out) throws IOException {
        if (ctx.running == null || ctx.running.started == null) {
            return;
        }
        List<Path> files = new ArrayList<Path>(ctx.serverSettingsFiles());
        files.add(ctx.site.keyStore());
        for (Path f : files) {
            if (Files.isRegularFile(f) && Files.getLastModifiedTime(f).toInstant().isAfter(ctx.running.started)) {
                out.add(Codes.FLD_CHANGED_SINCE_START, ctx.site.show(f), 0, null,
                        ctx.site.show(f) + " was changed after the server started: the server still uses what it read then");
            }
        }
    }

    private static void disk(Site site, Findings out) {
        try {
            FileStore fs = Files.getFileStore(site.root);
            long free = fs.getUsableSpace();
            if (free >= 0 && free < LOW_DISK) {
                out.add(Codes.FLD_LOW_DISK, site.root.toString(), 0, null, "only " + (free / (1024 * 1024)) + " MB free on the site's disk");
            }
        } catch (IOException e) {
            // no answer from the file system: nothing to say
        }
    }

    private static void logFolder(CheckContext ctx, Findings out) {
        Path logs = ctx.site.path("logdir", "logs");
        if (Files.isDirectory(logs)) {
            if (!Files.isWritable(logs)) {
                out.add(Codes.FLD_LOG_FOLDER, ctx.site.show(logs), 0, "logdir", "the log folder " + logs + " cannot be written");
            } else {
                out.ok("logs " + ctx.site.show(logs));
            }
            return;
        }
        Path p = logs.toAbsolutePath().getParent();
        while (p != null && !Files.exists(p)) {
            p = p.getParent();
        }
        if (p == null || !Files.isDirectory(p) || !Files.isWritable(p)) {
            out.add(Codes.FLD_LOG_FOLDER, ctx.site.show(logs), 0, "logdir", "the log folder " + logs + " does not exist and cannot be made");
        } else {
            out.ok("logs " + ctx.site.show(logs) + " (made at the first start)");
        }
    }

    private static void shadowed(CheckContext ctx, Findings out) {
        Path program = ctx.site.program;
        List<SiteFolders.Shadow> all = new ArrayList<SiteFolders.Shadow>();
        all.addAll(SiteFolders.shadowed(SimwPaths.etc("fom"), program.resolve("fom")));
        all.addAll(SiteFolders.shadowed(SimwPaths.etc("enumerations"), program.resolve("enumerations")));
        all.addAll(SiteFolders.shadowed(SimwPaths.etc("junctions", "mappings"), program.resolve("mappings")));
        int same = 0;
        for (SiteFolders.Shadow s : all) {
            if (s.identical) {
                same++;
            }
        }
        if (same > 0) {
            StringBuilder b = new StringBuilder();
            for (SiteFolders.Shadow s : all) {
                if (s.identical) {
                    b.append(b.length() == 0 ? "" : ", ").append(ctx.site.show(s.site));
                }
            }
            out.add(Codes.FLD_SHADOWED, null, 0, null, same + (same == 1 ? " file is" : " files are")
                    + " the same as the delivered one and hide its updates: " + b);
        }
        if (all.size() > same) {
            out.ok((all.size() - same) + " own " + (all.size() - same == 1 ? "file is" : "files are") + " used instead of delivered ones");
        }
    }

    /** Files in the configuration folders that are not read because of their names. */
    private static void names(CheckContext ctx, Findings out) throws IOException {
        Path j = ctx.site.junctionsDir();
        misnamed(ctx, out, j, ConfigLoader.GATEWAY_SUFFIX, "junction");
        misnamed(ctx, out, j.resolve("endpoints"), ConfigLoader.ENDPOINT_SUFFIX, "endpoint");
        misnamed(ctx, out, j.resolve("routers"), ConfigLoader.ROUTER_SUFFIX, "router");
    }

    private static void misnamed(CheckContext ctx, Findings out, Path dir, String suffix, String kind) throws IOException {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path f : ds) {
                String n = f.getFileName().toString();
                if (!Files.isRegularFile(f) || n.endsWith(suffix) || laidAside(n)) {
                    continue;
                }
                String l = n.toLowerCase(Locale.ROOT);
                if (l.contains(".settings") || l.contains("." + kind) || l.endsWith(".setting") || l.endsWith(".properties")) {
                    String fix = suffixFix(n, suffix);
                    out.add(Codes.FLD_NOT_READ, ctx.site.show(f), 0, n, n + " is not read: " + kind + " files end with " + suffix,
                            fix == null ? null : "Rename it " + fix);
                }
            }
        }
    }

    /** Names an admin uses to lay a file aside on purpose. */
    static boolean laidAside(String n) {
        String l = n.toLowerCase(Locale.ROOT);
        return SiteFolders.isLaidAside(n) || l.endsWith(".md") || l.endsWith(".txt") && !l.contains(".settings");
    }

    /** The name the file probably should have, or null. */
    static String suffixFix(String n, String suffix) {
        String l = n.toLowerCase(Locale.ROOT);
        String sfx = suffix.toLowerCase(Locale.ROOT);
        int i = l.indexOf(sfx);
        if (i > 0) {
            return n.substring(0, i) + suffix;                          // x.junction.settings.txt, x.Junction.Settings
        }
        String kind = suffix.substring(0, suffix.length() - ".settings".length());   // .junction
        i = l.indexOf(kind);
        if (i > 0) {
            return n.substring(0, i) + suffix;                          // x.junction.setting, x.junction.properties
        }
        i = l.lastIndexOf(".settings");
        if (i > 0) {
            return n.substring(0, i) + suffix;                          // x.settings
        }
        return null;
    }
}
