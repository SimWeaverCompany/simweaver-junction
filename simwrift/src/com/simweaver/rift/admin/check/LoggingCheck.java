package com.simweaver.rift.admin.check;

import com.simweaver.common.config.SimwPaths;
import com.simweaver.common.config.SimwProperties;
import com.simweaver.common.logging.SyslogSettings;
import com.simweaver.common.siso.SisoEnumerations;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 0.14.7: syslog (its settings, its trust store) and SISO-REF-010 (the entity type names).
 */
final class LoggingCheck implements Check {

    @Override
    public String area() {
        return "Logging and enumerations";
    }

    @Override
    public String part() {
        return "server";
    }

    @Override
    public void run(CheckContext ctx, Findings out) {
        SimwProperties s = ctx.settings();
        SyslogSettings sys = new SyslogSettings(s);
        for (String p : sys.problems()) {
            out.add(Codes.LOG_SYSLOG, null, 0, "syslog", p);
        }
        if (sys.isEnabled()) {
            String ts = s.getString("syslog.tls.truststore", "").trim();
            if (sys.protocol() == SyslogSettings.Protocol.TLS && !ts.isEmpty() && !Files.isRegularFile(SimwPaths.site(ts))) {
                out.add(Codes.LOG_TRUSTSTORE, ctx.site.show(SimwPaths.site(ts)), 0, "syslog.tls.truststore",
                        "syslog.tls.truststore " + SimwPaths.site(ts) + " not found");
            }
            out.ok("syslog: " + sys.describe());
        } else if (sys.problems().isEmpty()) {
            out.ok("syslog off");
        }
        // as Server.loadEnumerations finds the file
        String name = s.isSet("enumerations.siso.file") ? s.getString("enumerations.siso.file", "").trim()
                : SimwPaths.findDelivered(SimwPaths.etc("enumerations", "SISO-REF-010.xml"),
                        SimwPaths.delivered("enumerations", "SISO-REF-010.xml")).toString();
        if (name.isEmpty()) {
            out.ok("SISO-REF-010: none (enumerations.siso.file is empty)");
            return;
        }
        Path f = SimwPaths.site(name);
        if (!Files.isRegularFile(f)) {
            out.add(Codes.LOG_SISO, ctx.site.show(f), 0, "enumerations.siso.file", f + " not found");
            return;
        }
        try {
            SisoEnumerations.load(f);
            out.ok("SISO-REF-010: " + ctx.site.show(f));
        } catch (Exception e) {
            out.add(Codes.LOG_SISO, ctx.site.show(f), 0, "enumerations.siso.file", f + " cannot be read: " + e.getMessage());
        }
    }
}
