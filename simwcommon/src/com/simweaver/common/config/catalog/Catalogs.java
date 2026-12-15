package com.simweaver.common.config.catalog;

import static com.simweaver.common.config.catalog.Setting.bool;
import static com.simweaver.common.config.catalog.Setting.choice;
import static com.simweaver.common.config.catalog.Setting.decimal;
import static com.simweaver.common.config.catalog.Setting.integer;
import static com.simweaver.common.config.catalog.Setting.list;
import static com.simweaver.common.config.catalog.Setting.path;
import static com.simweaver.common.config.catalog.Setting.secret;
import static com.simweaver.common.config.catalog.Setting.text;

/**
 * 0.14.7: every setting of every settings file, by file kind. The docs' setting tables describe the same keys;
 * {@code SettingsCatalogSelfTest} fails when the code, this catalog and the docs disagree.
 *
 * <p>Doc references: {@code install 2.1} is the installation guide's section 2.1, {@code junction 4} is
 * {@code junction.md} section 4.</p>
 */
public final class Catalogs {

    private Catalogs() {
    }

    /** {@code etc/server.root.settings} (and the command line). */
    public static final SettingsCatalog SERVER = new SettingsCatalog("server settings", "etc/server.root.settings").add(
            // web server
            integer("webserver.port").def(8843).range(1, 65535).doc("install 2.1")
                    .help("HTTPS port of the Web UI and the REST API"),
            path("webserver.root").def("webroot").doc("install 2.1").help("The web pages, relative to the program folder"),
            path("webserver.keystore.path").def("etc/tls/server.p12").doc("install 2.1").since("0.14.5")
                    .help("The key store with the server's HTTPS certificate; made on the first start when it does not exist"),
            secret("webserver.keystore.pwd").def("password").doc("install 2.1").help("The key store's password"),
            list("webserver.tls.san").doc("install 2.1").since("0.14.5")
                    .help("More names and addresses for the certificate the server makes, ;-separated"),
            // folders
            path("logdir").def("logs").doc("install 2.1").help("The log folder"),
            path("etcdir").def("etc").doc("install 2.1").since("0.11.4")
                    .help("Another configuration folder than the site's etc"),
            path("root").commandLineOnly().doc("install 1").since("0.14.5")
                    .help("The site folder: --root= on the command line or JUNCTION_SITE, never in a settings file"),
            path("config").commandLineOnly().help("Another settings file to read, on the command line"),
            // commands (command line only)
            text("new-token").commandLineOnly().doc("install 2.9").help("Make an API token and stop"),
            text("expires").commandLineOnly().doc("install 2.9").help("--new-token: the token's last valid day"),
            text("description").commandLineOnly().doc("install 2.9").help("--new-token: a note in the token file"),
            bool("init").commandLineOnly().doc("install 1").help("Make the site and stop"),
            bool("health").commandLineOnly().doc("install 1").help("Ask the running server whether it answers, and stop"),
            text("setup").commandLineOnly().doc("install 1").since("0.14.7").help("The setup wizard"),
            text("check").commandLineOnly().doc("install 1").since("0.14.7")
                    .help("Check the configuration and stop; --check=<part>[,<part>] for parts of it"),
            bool("json").commandLineOnly().since("0.14.7").help("--check: the report as JSON"),
            bool("strict").commandLineOnly().since("0.14.7").help("--check: warnings count as errors"),
            bool("probe").commandLineOnly().since("0.14.7").help("--check: also try the network"),
            bool("plain").commandLineOnly().since("0.14.7").help("--setup / --check: no colour"),
            // syslog
            bool("syslog.enabled").def(false).doc("install 2.7").help("Also send the log to a syslog server"),
            text("syslog.host").doc("install 2.7").help("The syslog server's name or address"),
            integer("syslog.port").def(514).range(1, 65535).doc("install 2.7").help("Its port (6514 for TLS)"),
            choice("syslog.protocol", "udp", "tcp", "tls").def("udp").doc("install 2.7").help("udp, tcp or tls"),
            choice("syslog.format", "rfc5424", "rfc3164").def("rfc5424").doc("install 2.7")
                    .help("rfc5424, or rfc3164 for older collectors"),
            choice("syslog.facility", "kern", "user", "mail", "daemon", "auth", "syslog", "lpr", "news", "uucp", "cron",
                    "authpriv", "ftp", "local0", "local1", "local2", "local3", "local4", "local5", "local6", "local7").open()
                    .def("local0").doc("install 2.7").help("The facility, or a number 0-23"),
            choice("syslog.level", "SEVERE", "WARNING", "NOTICE", "INFO", "CONFIG", "FINE").def("INFO").doc("install 2.7")
                    .help("The lowest level sent"),
            text("syslog.appname").def("simweaver").doc("install 2.7").help("APP-NAME / TAG"),
            text("syslog.hostname").doc("install 2.7").help("HOSTNAME in each message (default: this computer's name)"),
            choice("syslog.tcp.framing", "octet", "lf").doc("install 2.7").help("TCP / TLS: octet counting or a line feed"),
            integer("syslog.maxlength").range(480, 65000).doc("install 2.7").help("Longer messages are cut"),
            integer("syslog.queuesize").def(10000).range(1, 10_000_000).doc("install 2.7")
                    .help("Messages kept while the syslog server cannot be reached"),
            bool("syslog.bom").def(true).doc("install 2.7").help("RFC 5424: mark messages as UTF-8 with a BOM"),
            path("syslog.tls.truststore").doc("install 2.7").help("TLS: the CA certificate of the syslog server (.jks or .p12)"),
            secret("syslog.tls.truststorepassword").doc("install 2.7").help("Its password"),
            bool("syslog.tls.verifyhostname").def(true).doc("install 2.7")
                    .help("TLS: the server's certificate must name syslog.host"),
            // Junction
            bool("junction.enabled").def(true).alias("junktion.enabled").doc("install 2.1").help("Run Junction gateways"),
            path("junction.dir").def("etc/junctions").alias("junktion.dir").doc("install 2.1")
                    .help("Junction's configuration folder"),
            bool("junction.datasourceconfigs").def(true).doc("install 2.1")
                    .help("List each gateway endpoint as a datasource configuration"),
            // Infra
            bool("infra.enabled").def(true).doc("install 2.1").since("0.9.20").help("The Infra page"),
            bool("infra.hla.mom").def(true).doc("install 2.1").help("Ask each joined federation's MOM about its federates"),
            decimal("infra.hla.pollseconds").def(5).range(0.5, 3600).doc("install 2.1")
                    .help("Seconds between MOM requests while someone watches a federation"),
            decimal("infra.hla.slowpollseconds").def(60).range(1, 86400).doc("install 2.1")
                    .help("Seconds between MOM requests otherwise"),
            integer("infra.dis.forgetseconds").def(600).range(0, 31_536_000).doc("install 2.1")
                    .help("A DIS sender not heard for this long is forgotten (0: never)"),
            // maps
            bool("map.enabled").def(true).doc("install 2.1").help("The map view"),
            path("map.file").doc("install 2.1").help("The default background map (an image file)"),
            list("map.files").doc("install 2.1").help("More maps outside map.dir, ;-separated files"),
            path("map.dir").doc("install 2.1").help("The background maps (default: maps/raster in the site, then in the program folder)"),
            path("map.cache.dir").def("cache/maps").doc("install 2.1").help("Map tiles made from the maps"),
            integer("map.maxzoom").range(0, 18).doc("install 2.1").help("Deepest tile zoom (default: from the raster)"),
            text("map.default").doc("install 2.1").help("Id of the default map, when map.file is not set"),
            integer("map.cache.memorymb").def(48).range(4, 65536).doc("install 2.1").help("Tiles kept in memory, MB"),
            integer("map.threads").def(2).range(1, 8).doc("install 2.1").help("Tile makers"),
            decimal("map.jpegquality").def(0.85).range(0.3, 1.0).doc("install 2.1").help("JPEG quality of the tiles"),
            text("map.background").def("#9db7c9").doc("install 2.1").help("Colour where the raster has no data"),
            list("map.overlays").doc("install 2.1").help("Shapefiles drawn over the map, ;-separated .shp or .zip"),
            path("map.overlays.dir").doc("install 2.1")
                    .help("A folder of overlays (default: maps/overlays in the site, then in the program folder)"),
            text("map.overlay.<id>.name").doc("install 2.5").help("The overlay's name in the menu"),
            text("map.overlay.<id>.color").doc("install 2.5").help("Lines and outlines, #rrggbb or #rrggbbaa"),
            decimal("map.overlay.<id>.width").def(1.2).range(0.1, 50).doc("install 2.5").help("Line width in pixels"),
            text("map.overlay.<id>.fill").doc("install 2.5").help("Polygon fill, #rrggbbaa"),
            decimal("map.overlay.<id>.point").def(3).range(0, 50).doc("install 2.5").help("Point radius in pixels"),
            text("map.overlay.<id>.pointfill").doc("install 2.5").help("Point fill"),
            integer("map.overlay.<id>.minzoom").def(0).range(0, 18).doc("install 2.5").help("Drawn from this zoom level"),
            integer("map.overlay.<id>.maxzoom").def(18).range(0, 18).doc("install 2.5").help("Drawn up to this zoom level"),
            bool("map.overlay.<id>.visible").def(true).doc("install 2.5").help("Shown until the user turns it off"),
            text("map.overlay.<id>.label").doc("install 2.5").help(".dbf field with the label text"),
            integer("map.overlay.<id>.labelminzoom").def(6).range(0, 18).doc("install 2.5").help("Labels from this zoom level"),
            text("map.overlay.<id>.labelrank").doc("install 2.5").help("Numeric .dbf field: which labels win"),
            choice("map.overlay.<id>.labelorder", "desc", "asc").def("desc").doc("install 2.5")
                    .help("desc: a higher value wins; asc: a lower one"),
            text("map.overlay.<id>.labelcolor").def("#1b2631").doc("install 2.5").help("Label colour"),
            // J2J
            text("j2j.node.id").doc("install 2.8").since("0.10.0").help("This server's id in the J2J member list"),
            integer("j2j.port").def(8844).range(1, 65535).doc("install 2.8").help("TCP and UDP port of the J2J links"),
            text("j2j.bind").doc("install 2.8").help("Listen on this address only (default: all)"),
            bool("j2j.udp").def(true).doc("install 2.8").help("Also use UDP for best-effort traffic"),
            integer("j2j.fallback.port").def(443).range(0, 65535).doc("install 2.8")
                    .help("Port of the TLS last-resort listener; 0: none"),
            path("j2j.fallback.keystore").doc("install 2.8").help("Certificate of that listener (default: the web server's)"),
            secret("j2j.fallback.keystorepwd").doc("install 2.8").help("Its password"),
            text("j2j.fallback.proxy").doc("install 2.8").help("host:port of an HTTP proxy for the last resort"),
            integer("j2j.fallback.retryseconds").def(60).range(1, 3600).doc("install 2.8")
                    .help("On the last resort, the primary addresses are tried again this often"),
            integer("j2j.deadseconds").def(5).range(2, 120).doc("install 2.8").help("A silent link is down after this long"),
            decimal("j2j.rekeyminutes").def(60).range(0.05, 60).doc("install 2.8").help("A link gets fresh keys this often"),
            integer("j2j.session.lostseconds").def(10).range(1, 3600).doc("install 2.8")
                    .help("A session member without a route for this long is lost"),
            // enumerations
            path("enumerations.siso.file").doc("install 2.1").since("0.11.1")
                    .help("SISO-REF-010 (default: etc/enumerations, then the program's enumerations); empty: none"),
            // API authentication
            bool("api.auth.enabled").def(false).doc("install 2.9").since("0.11.0")
                    .help("Require an API token for /api and a sign-in for the Web UI"),
            path("api.auth.tokens").def("etc/auth/api-tokens.settings").doc("install 2.9").help("The token file"),
            decimal("api.auth.sessionhours").def(12).range(0.1, 8760).doc("install 2.9").help("How long a browser stays signed in"),
            list("api.auth.origins").doc("install 2.9").help("More origins whose pages may change things, ;-separated"),
            // MCP
            bool("mcp.enabled").def(false).doc("install 2.11").since("0.14.0").help("Tools for AI assistants at /api/mcp"),
            list("mcp.tools").doc("install 2.11").help("The tools offered; empty: all"),
            integer("mcp.ratelimit.perminute").def(120).range(0, 1_000_000).doc("install 2.11")
                    .help("Requests per token (or address) and minute; 0: no limit"),
            integer("mcp.maxresultkb").def(64).range(4, 65536).doc("install 2.11").help("Largest answer, KB"),
            bool("mcp.allowremotewithoutauth").def(false).doc("install 2.11")
                    .help("Without API authentication, also answer other computers"));

    /** {@code etc/datasources/*.datasource.settings}. */
    public static final SettingsCatalog DATASOURCE = new SettingsCatalog("datasource configuration", "etc/datasources").add(
            text("datasource.name").doc("install 2.2").help("The configuration's name (required)"),
            choice("datasource.standard", "IEEE1516-2010", "IEEE1516-2025", "DIS6", "DIS7", "CDIS", "C-DIS").doc("install 2.2")
                    .help("IEEE1516-2010, IEEE1516-2025, DIS6, DIS7 or CDIS (required)"),
            list("datasource.hla.lsd").doc("install 2.2").help("The LSD choices, the first is the default"),
            text("datasource.hla.federation").doc("install 2.2").help("The default federation"),
            list("datasource.hla.foms").doc("install 2.2").help("FOM modules, ;-separated, or dynamic (from the federation)"),
            path("datasource.hla.customfomrootdir").doc("install 2.2")
                    .help("A FOM folder of your own (default: etc/fom, then the program's fom)"),
            text("datasource.hla.customfederatetype").def("SimwRift").doc("install 2.2").help("The federate type"),
            integer("datasource.hla.fddtimeoutseconds").def(15).range(1, 3600).doc("install 2.2")
                    .help("dynamic: how long to wait for the federation's FDD"),
            bool("datasource.hla.reconnectondisconnect").def(true).doc("install 2.2").help("Reconnect when the RTI is lost"),
            integer("datasource.hla.reconnectintervalseconds").def(5).range(1, 3600).doc("install 2.2")
                    .help("Seconds between reconnect attempts"),
            text("datasource.dis.interface").def("0.0.0.0").doc("install 2.2")
                    .help("Address, interface name or multicast group (239.1.2.3@eth0)"),
            integer("datasource.dis.port").def(3000).range(1, 65535).doc("install 2.2").help("UDP port"),
            integer("datasource.dis.exid").def(1).range(0, 255).doc("install 2.2").help("Default exercise; 0: every exercise"),
            integer("datasource.dis.entitytimeoutsecs").def(13).range(1, 86400).doc("install 2.2")
                    .help("An entity not heard from this long is removed"),
            integer("datasource.comms.samplerate").def(16000).range(1000, 192000).alias("datasource.talk.samplerate")
                    .doc("install 2.2").since("0.12.0").help("HLA Comms PCM16 sample rate"),
            choice("datasource.comms.pcmbyteorder", "little", "big").def("little").alias("datasource.talk.pcmbyteorder")
                    .doc("install 2.2").since("0.12.0").help("HLA Comms PCM16 byte order"),
            choice("datasource.cdis.updatemode", "full", "partial").def("full").doc("install 2.2").internal()
                    .help("C-DIS: not used by a datasource (it only reads)"),
            decimal("datasource.cdis.fullupdatemultiplier").def(2.4).range(0.001, 1000).internal()
                    .help("C-DIS: not used by a datasource (it only reads)"),
            decimal("datasource.cdis.timeoutmultiplier").def(2.4).range(0.001, 1000).doc("install 2.2")
                    .help("C-DIS: an object is forgotten after this × its heartbeat"),
            decimal("datasource.cdis.heartbeat.entitystate").def(5).range(0.1, 86400).doc("install 2.2")
                    .help("C-DIS Entity State heartbeat, seconds"),
            decimal("datasource.cdis.heartbeat.emission").def(10).range(0.1, 86400).doc("install 2.2")
                    .help("C-DIS Electromagnetic Emission heartbeat, seconds"),
            decimal("datasource.cdis.heartbeat.designator").def(5).range(0.1, 86400).doc("install 2.2")
                    .help("C-DIS Designator heartbeat, seconds"),
            decimal("datasource.cdis.heartbeat.transmitter").def(2).range(0.1, 86400).doc("install 2.2")
                    .help("C-DIS Transmitter heartbeat, seconds"),
            decimal("datasource.cdis.heartbeat.iff").def(10).range(0.1, 86400).doc("install 2.2")
                    .help("C-DIS IFF heartbeat, seconds"),
            text("datasource.origin").internal(),
            text("datasource.originlabel").internal());

    /** Endpoint kits ({@code etc/junctions/endpoints/*.endpoint.settings}). */
    public static final SettingsCatalog ENDPOINT = new SettingsCatalog("endpoint settings", "etc/junctions/endpoints").add(
            text("endpoint.name").doc("junction 4").help("Shown on the page"),
            choice("endpoint.standard", "ieee1516-2010", "ieee1516-2025", "ieee1516-2025-fedpro", "dis6", "dis7", "cdis", "comms",
                    "j2j", "kafka").quiet("talk", "pitchtalk").doc("junction 4").help("What the endpoint is"),
            list("endpoint.hla.foms").doc("junction 4").help("FOM modules or folders, ;-separated, or dynamic"),
            list("endpoint.hla.createfoms").doc("junction 4").help("dynamic: FOM files to create a missing federation with"),
            integer("endpoint.hla.fddtimeoutseconds").def(15).range(1, 3600).doc("junction 4")
                    .help("dynamic: how long to wait for the FDD"),
            text("endpoint.hla.fddclass").def("HLAobjectRoot.HLAmanager.HLAfederation").doc("junction 4")
                    .help("dynamic: where the FDD is read"),
            text("endpoint.hla.fddattribute").def("HLAcurrentFDD").doc("junction 4").help("dynamic: where the FDD is read"),
            path("endpoint.hla.fomrootdir").doc("junction 4").help("A FOM folder of your own"),
            text("endpoint.hla.federation").doc("junction 4").help("The default target"),
            bool("endpoint.hla.createfederation").def(true).doc("junction 4").help("Create the federation when missing"),
            bool("endpoint.hla.destroyfederation").def(false).doc("junction 4").help("Try to destroy it when the gateway stops"),
            text("endpoint.hla.federatename").doc("junction 4").help("The federate name (default: the RTI's choice)"),
            text("endpoint.hla.federatetype").def("SimwJunction").doc("junction 4").help("The federate type"),
            list("endpoint.hla.lsd").doc("junction 4").help("LSD choices (1516-2025: configuration names), the first is the default"),
            list("endpoint.hla.rtijar").doc("junction 10").help("An RTI library of this endpoint's own"),
            text("endpoint.hla.rtifactory").doc("junction 4").help("RtiFactory name, when the library has several"),
            text("endpoint.hla.rtiaddress").doc("junction 4").help("Connect settings: an address"),
            text("endpoint.hla.rtisettings").doc("junction 4").help("Connect settings: text (\\n for a new line)"),
            bool("endpoint.hla.reconnect").def(true).doc("junction 4").help("Reconnect when the RTI is lost"),
            integer("endpoint.hla.reconnectintervalseconds").def(5).range(1, 3600).doc("junction 4")
                    .help("Seconds between reconnect attempts"),
            list("endpoint.hla.referencetypes").def("RTIobjectId").doc("junction 4")
                    .help("Datatypes that hold object instance names"),
            choice("endpoint.comms.hlastandard", "ieee1516-2010", "ieee1516-2025").def("ieee1516-2010")
                    .alias("endpoint.talk.hlastandard").doc("junction 4").help("HLA Comms endpoints: which HLA API"),
            list("endpoint.filter.<dir>.objects.allow").doc("junction 4").help("Class filter of this endpoint (in / out)"),
            list("endpoint.filter.<dir>.objects.block").doc("junction 4").help("Class filter of this endpoint (in / out)"),
            list("endpoint.filter.<dir>.interactions.allow").doc("junction 4").help("Class filter of this endpoint (in / out)"),
            list("endpoint.filter.<dir>.interactions.block").doc("junction 4").help("Class filter of this endpoint (in / out)"),
            // DIS
            text("endpoint.dis.interface").doc("junction 9").help("Address, interface name or multicast group"),
            integer("endpoint.dis.port").def(3000).range(1, 65535).doc("junction 9").help("UDP port"),
            integer("endpoint.dis.exid").def(1).range(0, 255).doc("junction 9").help("Default exercise; 0: every exercise"),
            list("endpoint.dis.sendaddress").doc("junction 9").help("Where PDUs go, ;-separated host[:port]"),
            integer("endpoint.dis.ttl").def(8).range(0, 255).doc("junction 9").help("Multicast TTL"),
            integer("endpoint.dis.siteid").def(900).range(0, 65535).doc("junction 9").help("The gateway's own DIS site id"),
            integer("endpoint.dis.appid").def(1).range(0, 65535).doc("junction 9").help("The gateway's own DIS application id"),
            choice("endpoint.dis.entityids", "keep", "assign").def("keep").doc("junction 9").help("keep or assign"),
            decimal("endpoint.dis.heartbeatsecs").def(5).range(0.1, 86400).doc("junction 9").help("Heartbeat, seconds"),
            decimal("endpoint.dis.entitytimeoutsecs").def(12).range(0.1, 86400).doc("junction 9")
                    .help("A DIS entity not heard from this long is removed"),
            // C-DIS
            choice("endpoint.cdis.updatemode", "full", "partial").def("full").doc("junction 9").help("full or partial"),
            decimal("endpoint.cdis.fullupdatemultiplier").def(2.4).range(0.001, 1000).doc("junction 9")
                    .help("Full update period = multiplier × heartbeat"),
            decimal("endpoint.cdis.timeoutmultiplier").def(2.4).range(0.001, 1000).doc("junction 9")
                    .help("An object is forgotten after multiplier × heartbeat"),
            decimal("endpoint.cdis.heartbeat.entitystate").def(5).range(0.1, 86400).doc("junction 9").help("Seconds"),
            decimal("endpoint.cdis.heartbeat.emission").def(10).range(0.1, 86400).doc("junction 9").help("Seconds"),
            decimal("endpoint.cdis.heartbeat.designator").def(5).range(0.1, 86400).doc("junction 9").help("Seconds"),
            decimal("endpoint.cdis.heartbeat.transmitter").def(2).range(0.1, 86400).doc("junction 9").help("Seconds"),
            decimal("endpoint.cdis.heartbeat.iff").def(10).range(0.1, 86400).doc("junction 9").help("Seconds"),
            // J2J
            text("endpoint.j2j.session").doc("junction 9").help("The J2J session (the default target)"),
            choice("endpoint.j2j.dis", "6", "7").def(7).doc("junction 9").help("PDU sessions: the DIS version"),
            integer("endpoint.j2j.exid").def(1).range(1, 255).doc("junction 9").help("PDU sessions: the exercise"),
            choice("endpoint.j2j.transport", "auto", "reliable").def("auto").doc("junction 9").help("auto or reliable"),
            // Kafka
            text("endpoint.kafka.bootstrap").doc("junction 9").help("The brokers, host:port, comma separated"),
            text("endpoint.kafka.topic").doc("junction 9").help("The topic (the default target)"),
            text("endpoint.kafka.interactiontopic").doc("junction 9").help("JSON: interactions to a topic of their own"),
            choice("endpoint.kafka.direction", "both", "produce", "consume").def("both").doc("junction 9").help("both, produce or consume"),
            text("endpoint.kafka.group").doc("junction 9").help("The consumer group; none: no group"),
            choice("endpoint.kafka.start", "latest", "earliest").def("latest").doc("junction 9").help("latest or earliest"),
            choice("endpoint.kafka.acks", "all", "1", "0").def("all").doc("junction 9").help("all, 1 or 0"),
            choice("endpoint.kafka.compression", "none", "gzip").def("none").doc("junction 9").help("none or gzip"),
            integer("endpoint.kafka.lingerms").def(5).range(0, 10000).doc("junction 9").help("Producer batching, ms"),
            choice("endpoint.kafka.key", "entity", "none").def("entity").doc("junction 9").help("PDU records: entity or none"),
            choice("endpoint.kafka.values", "full", "changed").def("full").doc("junction 9").help("JSON records: full or changed"),
            integer("endpoint.kafka.objecttimeoutseconds").def(0).range(0, 31_536_000).doc("junction 9")
                    .help("JSON: objects not updated for this long are removed (0: never)"),
            bool("endpoint.kafka.autocreatetopics").def(true).doc("junction 9").help("Ask the brokers to create a missing topic"),
            text("endpoint.kafka.clientid").def("simweaver-junction").doc("junction 9").help("The client id"),
            choice("endpoint.kafka.security", "plaintext", "ssl", "sasl_plaintext", "sasl_ssl").def("plaintext").doc("junction 9")
                    .help("As the brokers' listener expects"),
            choice("endpoint.kafka.sasl.mechanism", "PLAIN", "SCRAM-SHA-256", "SCRAM-SHA-512").def("PLAIN").doc("junction 9")
                    .help("The SASL mechanism"),
            text("endpoint.kafka.sasl.username").doc("junction 9").help("The SASL user"),
            secret("endpoint.kafka.sasl.password").doc("junction 9").help("The SASL password (better: ${env:NAME})"),
            path("endpoint.kafka.ssl.truststore").doc("junction 9").help("The brokers' CA, PKCS12 or JKS"),
            secret("endpoint.kafka.ssl.truststorepassword").doc("junction 9").help("Its password"),
            path("endpoint.kafka.ssl.keystore").doc("junction 9").help("A client certificate"),
            secret("endpoint.kafka.ssl.keystorepassword").doc("junction 9").help("Its password"),
            bool("endpoint.kafka.ssl.hostnameverification").def(true).doc("junction 9")
                    .help("The broker's certificate must name its host"));

    /** Router kits ({@code etc/junctions/routers/*.router.settings}): {@code router.*} and {@code comms.*}. */
    public static final SettingsCatalog ROUTER = new SettingsCatalog("router settings", "etc/junctions/routers").add(
            choice("router.kind", "iem", "comms", "pdu").quiet("talk", "pitchtalk").def("iem").doc("junction 5").help("iem, comms or pdu"),
            list("router.objects.allow").doc("junction 5").help("Object class patterns"),
            list("router.objects.block").doc("junction 5").help("Object class patterns"),
            list("router.interactions.allow").doc("junction 5").help("Interaction class patterns"),
            list("router.interactions.block").doc("junction 5").help("Interaction class patterns"),
            bool("router.promote").def(true).doc("junction 5").help("A class the destination lacks goes as its nearest superclass"),
            text("router.names.policy").def("same-or-suffix").doc("junction 5")
                    .help("same-or-suffix, prefix:<text>, same-only or rti"),
            text("router.names.template").doc("junction 5").help("Names of the copies from a template"),
            text("router.names.template.<endpoint>").doc("junction 5").help("The same, for copies in that endpoint"),
            integer("router.names.maxlength").def(0).range(0, 100000).doc("junction 5").help("Longest copy name; 0: no limit"),
            integer("router.names.maxlength.<endpoint>").range(0, 100000).doc("junction 5").help("The same, for that endpoint"),
            list("router.names.select.classes").doc("junction 5").help("Only these classes get the template"),
            list("router.names.select.classes.<endpoint>").doc("junction 5").help("The same, for that endpoint"),
            list("router.names.except.classes").doc("junction 5").help("Never these classes"),
            list("router.names.except.classes.<endpoint>").doc("junction 5").help("The same, for that endpoint"),
            list("router.names.select.names").doc("junction 5").help("Only objects with these names"),
            list("router.names.select.names.<endpoint>").doc("junction 5").help("The same, for that endpoint"),
            list("router.names.except.names").doc("junction 5").help("Never objects with these names"),
            list("router.names.except.names.<endpoint>").doc("junction 5").help("The same, for that endpoint"),
            integer("router.queue.capacity").def(50000).range(100, 100_000_000).doc("junction 5").help("Events waiting for the router"),
            path("router.rpr.mapping").doc("junction 5").help("RPR conversion table"),
            bool("router.deleteobjectsonstop").def(true).doc("junction 5").help("Delete the copies when the gateway stops"),
            bool("router.provide.forward").def(true).doc("junction 5").help("Ask the origin for attributes not cached"),
            integer("router.provide.forwardintervalms").def(1000).range(0, 3_600_000).doc("junction 5")
                    .help("The same attribute is asked at most this often"),
            text("router.group").doc("junction 7").help("Group of every gateway using this kit"),
            text("router.valuemap.<datatype>").doc("junction 5").help("Value rules: A -> B"),
            text("router.valuemap.<datatype>.<label>").doc("junction 5").help("Value rules: A -> B"),
            bool("router.netn.enabled").def(false).doc("junction 5").help("NETN properties for RPR / DIS objects"),
            choice("router.netn.uniqueid", "stable", "random", "off").def("stable").doc("junction 5").help("stable, random or off"),
            choice("router.netn.callsign", "marking", "off").def("marking").doc("junction 5").help("marking or off"),
            list("router.netn.classes").def("*").doc("junction 5").help("Which objects get them"),
            list("router.pdu.types").doc("junction 9").help("PDU types to pass, ;-separated; empty: all"),
            // HLA Comms (talk.* is the old name)
            choice("comms.mode", "full", "messages").def("full").alias("talk.mode").doc("junction 6").help("full or messages"),
            list("comms.messages").alias("talk.messages").doc("junction 6").help("audio;radio;text;image"),
            choice("comms.match", "name", "description").def("name").alias("talk.match").doc("junction 6").help("name or description"),
            list("comms.channels").def("*").alias("talk.channels").doc("junction 6").help("Channels bridged; none: the lobby only"),
            list("comms.channelmap").alias("talk.channelmap").doc("junction 6").help("A>B; C>D"),
            list("comms.channelmap.<endpoint>").alias("talk.channelmap.<endpoint>").doc("junction 6").help("A>B into that endpoint"),
            bool("comms.createmissingchannels").def(false).alias("talk.createmissingchannels").doc("junction 6")
                    .help("Create any channel the receiver lacks"),
            bool("comms.createmappedchannels").def(true).alias("talk.createmappedchannels").doc("junction 6")
                    .help("Register mapped channels the receiver lacks"),
            integer("comms.createwaitms").def(3000).range(0, 600_000).alias("talk.createwaitms").doc("junction 6")
                    .help("Wait for the federation's own channels first, ms"),
            bool("comms.mirrorclients").def(true).alias("talk.mirrorclients").doc("junction 6").help("Mirror clients"),
            bool("comms.trackchannels").def(true).alias("talk.trackchannels").doc("junction 6")
                    .help("messages mode: watch the channel objects"),
            list("comms.channeluuidmap").alias("talk.channeluuidmap").doc("junction 6").help("<uuid>><uuid>; …"),
            list("comms.channeluuidmap.<endpoint>").alias("talk.channeluuidmap.<endpoint>").doc("junction 6")
                    .help("The same, into that endpoint"),
            text("comms.radio.endpoint").alias("talk.radio.endpoint").doc("junction 6").help("The RPR endpoint of the radio bridge"),
            integer("comms.radio.map.<channel>").rest().range(1, 1_000_000_000_000L).alias("talk.radio.map.<channel>").doc("junction 6")
                    .help("Frequency in Hz of an HLA Comms channel"),
            text("comms.radio.entityid").def("900-99-1").alias("talk.radio.entityid").doc("junction 6")
                    .help("DIS entity hosting the radios"),
            integer("comms.radio.hangtimems").def(500).range(0, 60000).alias("talk.radio.hangtimems").doc("junction 6")
                    .help("Transmitting this long after the last frame, ms"),
            integer("comms.audio.samplerate").def(16000).range(1000, 192000).alias("talk.audio.samplerate").doc("junction 6")
                    .help("HLA Comms PCM16 sample rate"),
            choice("comms.audio.pcmbyteorder", "little", "big").def("little").alias("talk.audio.pcmbyteorder").doc("junction 6")
                    .help("HLA Comms PCM16 byte order"),
            choice("comms.audio.rprencoding", "pcm16be", "pcm16le", "mulaw").def("pcm16be").alias("talk.audio.rprencoding")
                    .doc("junction 6").help("pcm16be, pcm16le or mulaw"),
            integer("comms.audio.rprsamplerate").range(1000, 192000).alias("talk.audio.rprsamplerate").doc("junction 6")
                    .help("Resampled to this rate when sent as RPR"),
            integer("comms.audio.jittermaxms").def(0).range(0, 2000).doc("junction 6")
                    .help("Audio jitter buffer: at most this much delay, ms (0 = off)"),
            integer("comms.audio.jittermaxms.<endpoint>").range(0, 2000).doc("junction 6")
                    .help("The same, for audio sent into that endpoint"));

    /** Gateway files ({@code etc/junctions/*.junction.settings}). */
    public static final SettingsCatalog GATEWAY = new SettingsCatalog("gateway configuration", "etc/junctions").add(
            text("junction.name").doc("junction 3").help("Shown on the page"),
            text("junction.description").doc("junction 3").help("Shown on the page"),
            list("junction.endpoints").doc("junction 3").help("The endpoint ids, ;-separated"),
            path("junction.endpoint.<id>").doc("junction 3").help("The endpoint's kit file"),
            path("junction.router").doc("junction 3").help("The router's kit file"),
            bool("junction.autostart").def(false).doc("junction 3").help("Start with the server"),
            text("junction.group").doc("junction 7").help("The group"),
            text("junction.groupvar.<var>").doc("junction 7").help("A group variable's default"),
            text("junction.groupvar.<var>.desc").doc("junction 7").help("A group variable's description"))
            .delegate("junction.endpoint.<id>", ENDPOINT, "endpoint.")
            .delegate("junction.router", ROUTER, "router.")
            .delegate("junction.comms", ROUTER, "comms.")
            .delegate("junction.talk", ROUTER, "talk.");

    /** {@code etc/j2j/network.settings}. */
    public static final SettingsCatalog NETWORK = new SettingsCatalog("J2J member list", "etc/j2j/network.settings").add(
            text("network.id").doc("install 2.8").help("The network's id (required)"),
            text("network.name").doc("install 2.8").help("A name for the page"),
            text("member.<id>.name").doc("install 2.8").help("A name for the page"),
            list("member.<id>.addresses").doc("install 2.8").help("Where it listens, ;-separated host or host:port"),
            text("member.<id>.fallback").doc("install 2.8").help("The last resort, host:443"),
            text("member.<id>.site").doc("install 2.8").help("Groups servers in the network diagram"),
            bool("member.<id>.connect").def(true).doc("install 2.8").help("false: no server dials it"));

    /** The catalogs in order. */
    public static java.util.List<SettingsCatalog> all() {
        return java.util.Arrays.asList(SERVER, DATASOURCE, ENDPOINT, ROUTER, GATEWAY, NETWORK);
    }
}
