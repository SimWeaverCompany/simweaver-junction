package com.simweaver.rift.admin.check;

import com.simweaver.common.config.SettingsFile;
import com.simweaver.common.config.SimwProperties;
import com.simweaver.common.config.catalog.Catalogs;
import com.simweaver.j2j.config.J2jConfig;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 0.14.7: {@code etc/server.root.settings}: every key against the catalog (unknown, older names, values, command
 * line only, set twice), and the ports the server listens on.
 */
final class ServerSettingsCheck implements Check {

    static final CheckContext.KeyCodes CODES = new CheckContext.KeyCodes(Codes.SET_UNKNOWN, Codes.SET_OLD_NAME,
            Codes.SET_BAD_VALUE, Codes.SET_COMMAND_LINE_ONLY, Codes.SET_NO_EFFECT, Codes.SET_BAD_VALUE);

    @Override
    public String area() {
        return "Server settings";
    }

    @Override
    public String part() {
        return "server";
    }

    @Override
    public void run(CheckContext ctx, Findings out) {
        List<Path> files = ctx.serverSettingsFiles();
        if (files.isEmpty()) {
            out.ok("no settings file: every setting has its default");
        }
        for (Path f : files) {
            int before = out.all().size();
            SettingsFile sf = ctx.checkKeys(out, f, Catalogs.SERVER, CODES);
            if (sf != null && out.all().size() == before) {
                out.ok(ctx.site.show(f) + ": " + sf.entries().size() + " settings, all known");
            }
        }
        ports(ctx, out);
    }

    /** A port the server listens on. */
    static final class Port {
        final String setting;
        final int port;
        final boolean udp;

        Port(String setting, int port, boolean udp) {
            this.setting = setting;
            this.port = port;
            this.udp = udp;
        }
    }

    /** The ports the server listens on with these settings. */
    static List<Port> listening(CheckContext ctx) {
        SimwProperties s = ctx.settings();
        List<Port> r = new ArrayList<Port>();
        r.add(new Port("webserver.port", s.getInt("webserver.port", 8843), false));
        J2jConfig j = ctx.j2j();
        if (j.isEnabled()) {
            r.add(new Port("j2j.port", j.port(), false));
            if (j.udpEnabled()) {
                r.add(new Port("j2j.port", j.port(), true));
            }
            if (j.fallbackPort() > 0) {
                r.add(new Port("j2j.fallback.port", j.fallbackPort(), false));
            }
        }
        return r;
    }

    private static void ports(CheckContext ctx, Findings out) {
        List<Port> ports = listening(ctx);
        Map<String, Port> seen = new LinkedHashMap<String, Port>();
        boolean linux = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
        for (Port p : ports) {
            String k = (p.udp ? "udp/" : "tcp/") + p.port;
            Port other = seen.put(k, p);
            if (other != null && !other.setting.equals(p.setting)) {
                out.add(Codes.SET_PORT_TWICE, null, 0, p.setting, other.setting + " and " + p.setting + " are both " + p.port);
            }
            if (!p.udp && p.port > 0 && p.port < 1024 && linux) {
                out.add(Codes.SET_LOW_PORT, null, 0, p.setting, p.setting + " is " + p.port);
            }
        }
        StringBuilder b = new StringBuilder();
        for (Port p : ports) {
            b.append(b.length() == 0 ? "" : ", ").append(p.setting).append(' ').append(p.port).append(p.udp ? "/udp" : "/tcp");
        }
        out.ok("listens on " + b);
        if (!ctx.probe) {
            return;
        }
        if (ctx.running != null) {
            out.ok("ports not tried: the server runs on this site and holds them");
            return;
        }
        for (Port p : ports) {
            String busy = tryBind(p, ctx.j2j().bind());
            if (busy != null) {
                out.add(Codes.SET_PORT_TAKEN, null, 0, p.setting, p.setting + " " + p.port + (p.udp ? "/udp" : "/tcp")
                        + " cannot be opened: " + busy);
            }
        }
    }

    /** Null when the port can be opened now (it is closed again at once), else why not. */
    static String tryBind(Port p, String bind) {
        InetSocketAddress a = bind == null || bind.isEmpty() || !p.setting.startsWith("j2j")
                ? new InetSocketAddress(p.port) : new InetSocketAddress(bind, p.port);
        try {
            if (p.udp) {
                try (DatagramSocket d = new DatagramSocket(null)) {
                    d.bind(a);
                }
            } else {
                try (ServerSocket s = new ServerSocket()) {
                    s.bind(a);
                }
            }
            return null;
        } catch (IOException | SecurityException e) {
            String m = e.getMessage();
            return m == null ? e.getClass().getSimpleName() : m;
        }
    }
}
