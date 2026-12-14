package com.simweaver.rift.admin.check;

import com.simweaver.common.config.catalog.Catalogs;
import com.simweaver.j2j.config.J2jConfig;
import com.simweaver.j2j.config.J2jMember;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 0.14.7: J2J, the network of Junction servers: the member list and key as the server reads them, this server's own
 * entry, and (with {@code --probe}) whether the members' names resolve.
 */
final class J2jCheck implements Check {

    private static final Pattern UNKNOWN_MEMBER_KEY = Pattern.compile("^member\\.([^.]+)\\.(\\S+) is not a member setting");

    @Override
    public String area() {
        return "J2J";
    }

    @Override
    public String part() {
        return "j2j";
    }

    @Override
    public void run(CheckContext ctx, Findings out) {
        Path net = ctx.j2jNetworkFile();
        J2jConfig c = ctx.j2j();
        if (!c.isConfigured()) {
            List<String> set = new ArrayList<String>();
            for (String k : ctx.settings().getKeysWithPrefix("j2j.")) {
                set.add(k);
            }
            if (!set.isEmpty()) {
                out.add(Codes.J2J_SETTINGS_WITHOUT_LIST, ctx.site.show(net), 0, null, String.join(", ", set) + " set, but "
                        + ctx.site.show(net) + (Files.isRegularFile(net) ? " lists no members" : " does not exist"));
            } else {
                out.ok("off (no members in " + ctx.site.show(net) + ")");
            }
            return;
        }
        String shown = ctx.site.show(net);
        for (String p : c.problems()) {
            String fix = null;
            Matcher m = UNKNOWN_MEMBER_KEY.matcher(p);
            if (m.find()) {
                String near = Catalogs.NETWORK.suggest("member." + m.group(1) + "." + m.group(2));
                fix = near == null ? null : "Did you mean " + near + "?";
            }
            out.add(Codes.J2J_PROBLEM, p.contains("network.key") ? ctx.site.show(ctx.j2jKeyFile()) : shown,
                    SecurityCheck.lineOf(p), null, p, fix);
        }
        if (!c.isEnabled()) {
            return;
        }
        J2jMember self = c.self();
        if (self != null) {
            for (J2jMember.Address a : self.addresses()) {
                String problem = notLocal(a.host, ctx.probe);
                if (problem != null) {
                    out.add(Codes.J2J_NOT_MY_ADDRESS, shown, 0, "member." + self.id() + ".addresses", problem);
                }
            }
        }
        if (ctx.probe) {
            for (J2jMember m : c.members().values()) {
                for (J2jMember.Address a : m.addresses()) {
                    if (!literal(a.host)) {
                        try {
                            InetAddress.getAllByName(a.host);
                        } catch (Exception e) {
                            out.add(Codes.J2J_UNRESOLVED, shown, 0, "member." + m.id() + ".addresses", m.id() + ": " + a.host + " cannot be resolved");
                        }
                    }
                }
            }
        }
        out.ok("network " + c.networkId() + ": " + c.members().size() + " members, this server is " + c.selfId()
                + ", port " + c.port() + ", " + c.keys().size() + (c.keys().size() == 1 ? " key" : " keys"));
    }

    static boolean literal(String host) {
        return host.matches("\\d{1,3}(\\.\\d{1,3}){3}") || host.indexOf(':') >= 0;
    }

    /** Why an address of this server's own entry is not one of this computer, or null. */
    static String notLocal(String host, boolean resolve) {
        if (!literal(host) && !resolve) {
            return null;                                            // a name: only looked up with --probe
        }
        try {
            for (InetAddress a : InetAddress.getAllByName(host)) {
                if (a.isAnyLocalAddress() || a.isLoopbackAddress() || NetworkInterface.getByInetAddress(a) != null) {
                    return null;
                }
            }
            return host + " is not an address of this computer";
        } catch (Exception e) {
            return resolve ? host + " cannot be resolved" : null;
        }
    }
}
