package com.simweaver.rift.admin.check;

import static com.simweaver.rift.admin.check.Code.Severity.ERROR;
import static com.simweaver.rift.admin.check.Code.Severity.INFO;
import static com.simweaver.rift.admin.check.Code.Severity.WARN;

/**
 * 0.14.7: every finding code of the configuration check. The ids are stable: monitoring rules and the docs use
 * them. A new code gets the next free number of its area; a code is never reused for another meaning.
 */
public final class Codes {

    private Codes() {
    }

    /** Loads the class (and so declares every code). */
    static void init() {
        // the static fields below
    }

    // ---- folders ----
    public static final Code FLD_SITE_NOT_WRITABLE = Code.of("FLD-001", ERROR,
            "The site folder cannot be written: the server cannot keep its lock, logs and key there",
            "Run the server as the owner of the site folder, or give that account write access");
    public static final Code FLD_NO_ETC = Code.of("FLD-002", INFO,
            "The configuration folder does not exist yet: the first start (or --init) makes it from etc.dist", "");
    public static final Code FLD_CHANGED_SINCE_START = Code.of("FLD-003", WARN,
            "Settings read only at start were changed after the running server started",
            "Restart the server to use them");
    public static final Code FLD_LOW_DISK = Code.of("FLD-004", WARN,
            "Little free disk space for the site (logs, map tiles)", "Free some space");
    public static final Code FLD_SHADOWED = Code.of("FLD-005", INFO,
            "Files in the site hide delivered ones with the same name (FOMs, SISO-REF-010, the RPR table)",
            "Delete the copies that are the same as the delivered files, so updates reach the site");
    public static final Code FLD_NOT_READ = Code.of("FLD-006", WARN,
            "A file in a configuration folder is not read: its name does not end as the server expects",
            "Rename it (e.g. x.junction.settings), or remove it");
    public static final Code FLD_LOG_FOLDER = Code.of("FLD-007", ERROR,
            "The log folder cannot be made or written: the log goes to the console only",
            "Check logdir and the folder's permissions");
    public static final Code FLD_ETCDIR = Code.of("FLD-008", INFO,
            "etcdir names another configuration folder than the site's etc", "");

    // ---- server settings ----
    public static final Code SET_UNKNOWN = Code.of("SET-001", WARN,
            "A setting the server does not know (often a typing mistake): it has no effect",
            "Correct the name, or remove the line");
    public static final Code SET_OLD_NAME = Code.of("SET-002", INFO,
            "A setting written with an older name: still read", "Use the current name");
    public static final Code SET_BAD_VALUE = Code.of("SET-003", WARN,
            "A value the setting does not take: the server uses the default instead", "Correct the value");
    public static final Code SET_COMMAND_LINE_ONLY = Code.of("SET-004", WARN,
            "A setting that works only on the command line is in a settings file: it has no effect there",
            "Remove the line; give it on the command line");
    public static final Code SET_PORT_TWICE = Code.of("SET-005", ERROR,
            "Two settings use the same port: one of the listeners cannot open", "Give each its own port");
    public static final Code SET_PORT_TAKEN = Code.of("SET-006", WARN,
            "A port is in use by another program (found with --probe)", "Stop that program, or choose another port");
    public static final Code SET_NO_EFFECT = Code.of("SET-007", INFO,
            "A setting that has no effect as the others are set", "");
    public static final Code SET_LOW_PORT = Code.of("SET-008", INFO,
            "A port below 1024 needs the right to bind it on Linux (not root)",
            "Give java CAP_NET_BIND_SERVICE (the systemd unit has the lines), or use a port from 1024");

    // ---- HTTPS ----
    public static final Code TLS_CANNOT_OPEN = Code.of("TLS-001", ERROR,
            "The HTTPS key store cannot be opened: the web server does not start",
            "Check webserver.keystore.path and webserver.keystore.pwd");
    public static final Code TLS_NO_KEY = Code.of("TLS-002", ERROR,
            "The key store holds no private key", "Use a key store with the server's key and certificate");
    public static final Code TLS_EXPIRED = Code.of("TLS-003", ERROR,
            "The HTTPS certificate has expired: browsers refuse the server",
            "Renew it; for the server's own key: delete the file and restart");
    public static final Code TLS_EXPIRES_SOON = Code.of("TLS-004", WARN,
            "The HTTPS certificate expires within 30 days", "Renew it in time");
    public static final Code TLS_NOT_YET_VALID = Code.of("TLS-005", WARN,
            "The HTTPS certificate is not valid yet (or the clock is wrong)", "Check the computer's clock");
    public static final Code TLS_NAME_MISSING = Code.of("TLS-006", WARN,
            "A name in webserver.tls.san is not in the certificate (the key was made before the setting changed)",
            "Delete the key store file and restart: the server makes a new key with the names");
    public static final Code TLS_NO_CHAIN = Code.of("TLS-007", WARN,
            "A CA certificate without its intermediate certificates: browsers that lack them do not trust the server",
            "Make the key store with the CA's chain (--setup can import PEM files)");
    public static final Code TLS_WEAK_KEY = Code.of("TLS-008", WARN,
            "A weak key (RSA under 2048 bits)", "Make a new key");
    public static final Code TLS_NOT_YET_MADE = Code.of("TLS-009", INFO,
            "There is no HTTPS key store yet: the first start (or --init) makes one", "");
    public static final Code TLS_BAD_SAN = Code.of("TLS-010", WARN,
            "An entry of webserver.tls.san is neither a host name nor an address: it is left out", "Correct it");

    // ---- RTI ----
    public static final Code RTI_MISSING = Code.of("RTI-001", WARN,
            "HLA is configured, but the RTI library for that HLA version is not on the class path (RTI_JAR)",
            "Set RTI_JAR to the RTI's jar (start script, /etc/default/simweaver-junction, the service file)");
    public static final Code RTI_JAR_MISSING = Code.of("RTI-002", ERROR,
            "An endpoint's own RTI library (endpoint.hla.rtijar) cannot be found or loaded", "Correct the path");

    // ---- FOMs ----
    public static final Code FOM_UNREADABLE = Code.of("FOM-001", ERROR,
            "A FOM cannot be read: a module is missing, is not a FOM, or the modules contradict each other",
            "Correct the module names or files");

    // ---- Junction ----
    public static final Code JNC_NO_FOLDER = Code.of("JNC-001", WARN,
            "The Junction configuration folder does not exist: no gateways",
            "Copy the samples from the program's etc.dist/junctions, or set up a gateway with --setup");
    public static final Code JNC_FOLDER_PROBLEM = Code.of("JNC-002", ERROR,
            "A file of the Junction folder cannot be read", "");
    public static final Code JNC_INVALID = Code.of("JNC-003", ERROR,
            "A gateway configuration has errors: it cannot be started", "");
    public static final Code JNC_WARNING = Code.of("JNC-004", WARN,
            "A gateway configuration has a warning (as the Junction page shows it)", "");
    public static final Code JNC_UNKNOWN_KEY = Code.of("JNC-005", WARN,
            "A setting Junction does not know in a gateway or kit file: it has no effect", "Correct the name, or remove the line");
    public static final Code JNC_OLD_NAME = Code.of("JNC-006", INFO,
            "A gateway or kit setting with an older name: still read", "Use the current name");
    public static final Code JNC_BAD_VALUE = Code.of("JNC-007", WARN,
            "A value a gateway or kit setting does not take", "Correct the value");
    public static final Code JNC_AUTOSTART_FAILS = Code.of("JNC-008", ERROR,
            "A gateway with junction.autostart=true cannot start: it has errors or variables without defaults", "");
    public static final Code JNC_SAME_TARGET = Code.of("JNC-009", WARN,
            "Gateways started together use the same target: traffic may be doubled or loop", "");
    public static final Code JNC_UNUSED_KITS = Code.of("JNC-010", INFO,
            "Kits that no gateway uses", "");
    public static final Code JNC_NEW_SAMPLES = Code.of("JNC-011", INFO,
            "Samples of this release that are not in the site's Junction folder", "See the program's junctions.dist");
    public static final Code JNC_OFF = Code.of("JNC-012", INFO,
            "Junction is off (junction.enabled=false)", "");

    // ---- datasources ----
    public static final Code DSC_NO_FOLDER = Code.of("DSC-001", WARN,
            "The datasource folder does not exist: no datasource configurations",
            "Copy the samples from the program's etc.dist/datasources, or set one up with --setup");
    public static final Code DSC_SKIPPED = Code.of("DSC-002", WARN,
            "A file of the datasource folder is skipped by the server: no datasource.name or no valid datasource.standard", "");
    public static final Code DSC_UNKNOWN_KEY = Code.of("DSC-003", WARN,
            "A setting a datasource configuration does not know: it has no effect", "Correct the name, or remove the line");
    public static final Code DSC_BAD_VALUE = Code.of("DSC-004", WARN,
            "A value a datasource setting does not take", "Correct the value");
    public static final Code DSC_SAME_NAME = Code.of("DSC-005", WARN,
            "Two datasource configurations have the same name: the page cannot tell them apart", "Rename one");
    public static final Code DSC_NO_INTERFACE = Code.of("DSC-006", WARN,
            "A DIS interface that this computer does not have", "Correct the interface or address");
    public static final Code DSC_OLD_NAME = Code.of("DSC-007", INFO,
            "A datasource setting with an older name: still read", "Use the current name");

    // ---- J2J ----
    public static final Code J2J_PROBLEM = Code.of("J2J-001", ERROR,
            "The J2J configuration has a problem: J2J does not start", "");
    public static final Code J2J_NOT_MY_ADDRESS = Code.of("J2J-002", WARN,
            "An address of this server's own member entry is not an address of this computer",
            "Correct member.<id>.addresses of this server, or j2j.node.id");
    public static final Code J2J_UNRESOLVED = Code.of("J2J-003", WARN,
            "A member's host name cannot be resolved (found with --probe)", "Check the name or DNS");
    public static final Code J2J_SETTINGS_WITHOUT_LIST = Code.of("J2J-004", INFO,
            "J2J settings are set, but there is no member list: J2J is off", "");

    // ---- security ----
    public static final Code SEC_AUTH_OFF = Code.of("SEC-001", WARN,
            "API authentication is off: anyone who reaches the web server's port can start and stop datasources and gateways",
            "Turn it on (api.auth.enabled=true, a token with --new-token), or limit access to the port");
    public static final Code SEC_MCP_OPEN = Code.of("SEC-002", WARN,
            "MCP answers other computers without authentication", "Turn API authentication on, or mcp.allowremotewithoutauth off");
    public static final Code SEC_SECRET_READABLE = Code.of("SEC-003", WARN,
            "A secret file can be read by other accounts", "Make it readable by the server's account only (chmod 600)");
    public static final Code SEC_TOKEN_FILE = Code.of("SEC-004", WARN,
            "Lines of the token file are ignored", "Correct or remove them");
    public static final Code SEC_TOKENS_EXPIRED = Code.of("SEC-005", INFO,
            "Expired API tokens are still in the token file", "Remove their lines");
    public static final Code SEC_DEFAULT_PASSWORD = Code.of("SEC-006", INFO,
            "A certificate of your own is kept with the default key store password", "Choose another password");
    public static final Code SEC_SYSLOG_PLAIN = Code.of("SEC-007", INFO,
            "The log goes to another computer unencrypted (syslog over UDP or TCP)", "Use syslog.protocol=tls across networks you do not trust");
    public static final Code SEC_NO_TOKENS = Code.of("SEC-008", WARN,
            "API authentication is on, but there is no valid token: nobody can use the API or sign in",
            "Make one with --new-token=<name> (or --setup)");

    // ---- logging and enumerations ----
    public static final Code LOG_SYSLOG = Code.of("LOG-001", WARN,
            "A syslog setting is wrong: syslog stays off", "Correct it");
    public static final Code LOG_TRUSTSTORE = Code.of("LOG-002", WARN,
            "The syslog trust store cannot be found", "Correct syslog.tls.truststore");
    public static final Code LOG_SISO = Code.of("LOG-003", WARN,
            "SISO-REF-010 cannot be found or read: entity types are shown as numbers", "Correct enumerations.siso.file");

    // ---- maps ----
    public static final Code MAP_FILE_MISSING = Code.of("MAP-001", WARN,
            "A map file named in the settings cannot be found", "Correct map.file / map.files");
    public static final Code MAP_DEFAULT_UNKNOWN = Code.of("MAP-002", WARN,
            "map.default names no map that was found", "Use the id (file name without extension) of a map");
    public static final Code MAP_NONE = Code.of("MAP-003", INFO,
            "No background maps: the map shows a grid", "Put maps in maps/raster (install guide 2.4)");
    public static final Code MAP_OVERLAY_MISSING = Code.of("MAP-004", WARN,
            "An overlay named in map.overlays cannot be found", "Correct map.overlays");
    public static final Code MAP_FOLDER_MISSING = Code.of("MAP-005", WARN,
            "map.dir or map.overlays.dir names a folder that does not exist", "Correct it, or remove the line");

    // ---- the check itself ----
    public static final Code CHK_FAILED = Code.of("CHK-001", ERROR,
            "A part of the check failed (a fault in the check, not in the configuration)", "Report it, with the message");
}
