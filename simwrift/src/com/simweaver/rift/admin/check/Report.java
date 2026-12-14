package com.simweaver.rift.admin.check;

import com.simweaver.common.rest.Jsons;
import com.simweaver.rift.admin.Site;

import java.io.PrintStream;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 0.14.7: the report of {@code --check}: text for people (with colour on a terminal), or JSON for monitoring
 * ({@code --json}).
 */
public final class Report {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private Report() {
    }

    private static final String RESET = "\u001b[0m";

    private static String paint(boolean colour, String code, String s) {
        return colour ? "\u001b[" + code + "m" + s + RESET : s;
    }

    private static String label(Code.Severity s, boolean colour) {
        switch (s) {
            case ERROR:
                return paint(colour, "1;31", "ERROR");
            case WARN:
                return paint(colour, "33", "WARN ");
            default:
                return paint(colour, "36", "NOTE ");
        }
    }

    /** The lines about the site, also the wizard's header. */
    public static List<String> header(CheckContext ctx, String product) {
        Site site = ctx.site;
        List<String> l = new ArrayList<String>();
        l.add(product);
        l.add("Program: " + site.program);
        l.add("Site:    " + site.root + " (" + site.source + ")");
        if (!site.etc.normalize().equals(site.root.resolve("etc").normalize())) {
            l.add("Config:  " + site.etc + " (etcdir)");
        }
        Site.Running r = ctx.running;
        l.add("Server:  " + (r == null ? "not running on this site"
                : "running" + (r.pid > 0 ? ", process " + r.pid : "") + (r.started == null ? "" : ", started " + TIME.format(r.started))));
        return l;
    }

    /** The text report. */
    public static void text(CheckContext ctx, Findings f, String product, boolean colour, PrintStream out) {
        for (String line : header(ctx, product)) {
            out.println(line);
        }
        for (Findings.Section s : f.sections()) {
            out.println();
            out.println(paint(colour, "1", s.area));
            for (String ok : s.ok) {
                out.println("  " + paint(colour, "32", "ok   ") + " " + ok);
            }
            for (Finding x : s.findings) {
                String w = x.where();
                out.println("  " + label(x.code.severity, colour) + " " + x.code.id + (w.isEmpty() ? "" : "  " + w));
                out.println("        " + x.text);
                if (x.fix != null && !x.fix.isEmpty()) {
                    out.println("        " + paint(colour, "2", "-> " + x.fix));
                }
            }
        }
        out.println();
        int e = f.count(Code.Severity.ERROR);
        int w = f.count(Code.Severity.WARN);
        String sum = "Summary: " + f.summary();
        out.println(e > 0 ? paint(colour, "1;31", sum) : w > 0 ? paint(colour, "33", sum) : paint(colour, "32", sum));
        if (ctx.running != null && !f.all().isEmpty()) {
            out.println("The check reads the files as they are now; the running server uses what it read when it started.");
        }
    }

    /** The JSON report: {@code {site, program, checked, server, summary:{errors, warnings, infos}, findings:[…]}}. */
    public static String json(CheckContext ctx, Findings f) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("site", ctx.site.root.toString());
        m.put("program", ctx.site.program.toString());
        m.put("config", ctx.site.etc.toString());
        m.put("checked", ctx.now.toString());
        Map<String, Object> server = new LinkedHashMap<String, Object>();
        server.put("running", ctx.running != null);
        if (ctx.running != null) {
            server.put("pid", ctx.running.pid);
            server.put("started", ctx.running.started == null ? null : ctx.running.started.toString());
        }
        m.put("server", server);
        Map<String, Object> sum = new LinkedHashMap<String, Object>();
        sum.put("errors", f.count(Code.Severity.ERROR));
        sum.put("warnings", f.count(Code.Severity.WARN));
        sum.put("infos", f.count(Code.Severity.INFO));
        m.put("summary", sum);
        List<Object> list = new ArrayList<Object>();
        for (Finding x : f.all()) {
            Map<String, Object> j = new LinkedHashMap<String, Object>();
            j.put("severity", x.code.severity.name());
            j.put("code", x.code.id);
            j.put("area", x.area);
            j.put("file", x.file);
            j.put("line", x.line > 0 ? x.line : null);
            j.put("subject", x.subject);
            j.put("text", x.text);
            j.put("fix", x.fix == null || x.fix.isEmpty() ? null : x.fix);
            list.add(j);
        }
        m.put("findings", list);
        List<Object> ok = new ArrayList<Object>();
        for (Findings.Section s : f.sections()) {
            for (String line : s.ok) {
                Map<String, Object> j = new LinkedHashMap<String, Object>();
                j.put("area", s.area);
                j.put("text", line);
                ok.add(j);
            }
        }
        m.put("ok", ok);
        return Jsons.toJson(m);
    }
}
