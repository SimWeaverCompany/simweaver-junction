package com.simweaver.common.config;

import com.simweaver.common.config.catalog.Catalogs;
import com.simweaver.common.config.catalog.Setting;
import com.simweaver.common.config.catalog.SettingsCatalog;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * 0.14.7: {@link SettingsFile} (changing one key keeps everything else byte for byte, and reads back as
 * {@link SimwProperties} reads it) and the settings catalog's lookups, values and suggestions.
 *
 * <pre>java -cp out/classes:out/test com.simweaver.common.config.SettingsFileSelfTest</pre>
 */
public final class SettingsFileSelfTest {

    private static int checks;
    private static int failures;

    private SettingsFileSelfTest() {
    }

    public static void main(String[] args) throws Exception {
        file();
        roundTrip();
        catalog();
        System.out.println(checks + " checks, " + failures + " failures");
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void file() {
        String text = "# The server\n"
                + "webserver.port = 8843\n"
                + "\n"
                + "#logdir=logs\n"
                + "syslog.enabled=false\n"
                + "syslog.host=a\n"
                + "long.value=one \\\n"
                + "   two\n"
                + "# end\n";
        SettingsFile f = SettingsFile.parse(text);
        check("reads keys", f.keys().equals(Arrays.asList("webserver.port", "syslog.enabled", "syslog.host", "long.value")));
        check("reads values and lines", "8843".equals(f.get("webserver.port")) && f.line("syslog.host") == 6
                && "one two".equals(f.get("long.value")));
        check("unchanged: the same text", f.text().equals(text));
        check("setting the same value changes nothing", !f.set("webserver.port", "8843") && f.text().equals(text));

        f.set("webserver.port", "9443");
        check("a changed key keeps its place and its separator", f.text().equals(text.replace("webserver.port = 8843", "webserver.port = 9443")));

        f = SettingsFile.parse(text);
        f.set("logdir", "/var/log/x");
        check("a new key goes after its commented-out line", f.text().equals(text.replace("#logdir=logs\n", "#logdir=logs\nlogdir=/var/log/x\n")));

        f = SettingsFile.parse(text);
        f.set("syslog.port", "6514");
        check("a new key goes after the last key of its group", f.text().equals(text.replace("syslog.host=a\n", "syslog.host=a\nsyslog.port=6514\n")));

        f = SettingsFile.parse(text);
        f.set("mcp.enabled", "true");
        check("a key of a new group goes at the end, after a blank line", f.text().equals(text + "\nmcp.enabled=true\n"));

        f = SettingsFile.parse(text);
        f.set("long.value", "three");
        check("a continued value becomes one line", f.text().equals(text.replace("long.value=one \\\n   two\n", "long.value=three\n")));

        f = SettingsFile.parse(text);
        check("remove", f.remove("syslog.enabled") && !f.has("syslog.enabled") && f.text().equals(text.replace("syslog.enabled=false\n", "")));
        check("remove a key that is not there", !f.remove("nothing.here"));

        f = SettingsFile.parse("a=1\nb=2\na=3\n");
        f.set("a", "4");
        check("duplicates: the last is changed, earlier ones go", f.text().equals("b=2\na=4\n"));

        f = SettingsFile.parse("x=1\r\ny=2\r\n");
        f.set("z", "3");
        check("Windows line endings kept", f.text().equals("x=1\r\ny=2\r\n\r\nz=3\r\n"));

        f = SettingsFile.parse("x=1");
        f.set("x", "2");
        check("no newline at the end kept", f.text().equals("x=2"));

        f = SettingsFile.empty();
        f.set("a.b", "c");
        check("an empty file", f.text().equals("a.b=c" + System.lineSeparator()));

        check("escaping", SettingsFile.escapeValue("C:\\temp\\x").equals("C:\\\\temp\\\\x")
                && SettingsFile.escapeValue(" lead and trail ").equals("\\ lead and trail\\ ")
                && SettingsFile.escapeValue("a\tb").equals("a\\tb")
                && SettingsFile.escapeKey("a b=c").equals("a\\ b\\=c")
                && SettingsFile.escapeKey("#x").equals("\\#x")
                && SettingsFile.escapeValue("Övning").equals("Övning"));
    }

    /** What SettingsFile writes, SimwProperties reads back the same. */
    private static void roundTrip() throws Exception {
        String[][] values = {
                {"path.windows", "C:\\Program Files\\anrti\\lib\\hlaimpl.jar"},
                {"spaces", "  two leading, one trailing "},
                {"unicode", "Övning åäö ✓"},
                {"tabs", "a\tb"},
                {"hash", "#not a comment"},
                {"equals", "a=b:c"},
                {"empty", ""}};
        SettingsFile f = SettingsFile.parse("# head\n");
        for (String[] v : values) {
            f.set(v[0], v[1]);
        }
        Path tmp = Files.createTempFile("settings", ".settings");
        try {
            Files.write(tmp, f.text().getBytes(StandardCharsets.UTF_8));
            SimwProperties p = new SimwProperties().setExpandVariables(false).load(tmp);
            boolean all = true;
            for (String[] v : values) {
                if (!v[1].equals(p.getString(v[0], "<missing>"))) {
                    all = false;
                    System.out.println("  round trip " + v[0] + ": '" + p.getString(v[0], "<missing>") + "'");
                }
            }
            check("SimwProperties reads back every value", all);
            SettingsFile again = SettingsFile.read(tmp);
            boolean same = true;
            for (String[] v : values) {
                same &= v[1].equals(again.get(v[0]));
            }
            check("SettingsFile reads back every value", same);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static void catalog() {
        SettingsCatalog s = Catalogs.SERVER;
        check("a known key", s.find("webserver.port") != null && s.find("webserver.port").oldName == null);
        check("an old name", s.find("junktion.enabled") != null && "junktion.enabled".equals(s.find("junktion.enabled").oldName)
                && s.find("junktion.enabled").setting.key().equals("junction.enabled"));
        check("a pattern", s.find("map.overlay.coast.color") != null && s.find("map.overlay.coast") == null);
        check("unknown", s.find("webserver.prot") == null);
        check("suggest a typo", "webserver.port".equals(s.suggest("webserver.prot")) && "syslog.enabled".equals(s.suggest("syslog.enable")));
        check("suggest case", "webserver.port".equals(s.suggest("Webserver.Port")));
        check("suggest in a pattern", "map.overlay.coast.color".equals(s.suggest("map.overlay.coast.colour")));
        check("no suggestion for something else", s.suggest("completely.different.thing") == null);

        Setting port = s.setting("webserver.port");
        check("values: whole number and range", port.check("8843") == null && port.check("88x") != null && port.check("70000") != null
                && port.check("${env:PORT}") == null);
        check("values: true / false", s.setting("syslog.enabled").check("yes") == null && s.setting("syslog.enabled").check("maybe") != null);
        check("values: choices", s.setting("syslog.protocol").check("TLS") == null && s.setting("syslog.protocol").check("http") != null
                && s.setting("syslog.facility").check("17") == null);
        check("values: decimal", s.setting("map.jpegquality").check("0.9") == null && s.setting("map.jpegquality").check("2") != null);

        SettingsCatalog g = Catalogs.GATEWAY;
        SettingsCatalog.Found f = g.find("junction.endpoint.hla.hla.federation");
        check("gateway file: an endpoint key", f != null && f.as.equals("endpoint.hla.federation"));
        check("gateway file: a kit", g.find("junction.endpoint.hla") != null && g.find("junction.endpoint.hla").setting.key().equals("junction.endpoint.<id>"));
        check("gateway file: router and comms", g.find("junction.router.objects.allow") != null && g.find("junction.comms.mode") != null);
        SettingsCatalog.Found t = g.find("junction.talk.mode");
        check("gateway file: talk is an old name", t != null && t.oldName != null);
        check("gateway file: a group variable and its description", g.find("junction.groupvar.GROUPVAR1") != null
                && g.find("junction.groupvar.GROUPVAR1.desc") != null);
        check("gateway file: suggest inside an endpoint", "junction.endpoint.hla.hla.federation".equals(g.suggest("junction.endpoint.hla.hla.federaton")));
        check("gateway file: a GROUPVAR value is not checked", Catalogs.ENDPOINT.setting("endpoint.dis.port").check("GROUPVAR2") == null);

        SettingsCatalog r = Catalogs.ROUTER;
        check("router: a channel name with dots", r.find("comms.radio.map.Net 1.Alpha") != null);
        check("router: talk names", r.find("talk.channelmap.site1") != null && r.find("talk.channelmap.site1").oldName != null);
        check("router: value rules", r.find("router.valuemap.EntityType") != null && r.find("router.valuemap.EntityType.f16") != null);

        SettingsCatalog n = Catalogs.NETWORK;
        check("network: member settings", n.find("member.sto-1.addresses") != null && n.find("member.sto-1.adresses") == null
                && "member.sto-1.addresses".equals(n.suggest("member.sto-1.adresses")));
    }

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL: " + what);
        }
    }
}
