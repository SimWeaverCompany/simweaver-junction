package com.simweaver.junction.config;

import com.simweaver.common.config.SimwProperties;
import com.simweaver.common.json.Json;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The router of a gateway, from a router kit ({@code etc/junctions/routers/*.router.settings})
 * or inline. Keys start with {@code router.} (Talk keys with {@code talk.}). Immutable.
 */
public final class RouterConfig implements Json.Writable {

    /** The router kinds. */
    public enum Kind {
        /** Moves (part of) an information model; RPR v2/v3 and DIS conversion. */
        IEM,
        /** Moves HLA Comms channel traffic with channel ids remapped (0.14.1: was TALK). */
        COMMS,
        /** Passes DIS PDUs between DIS 6, DIS 7 and C-DIS endpoints as they are (0.9.18). */
        PDU
    }

    /** How the instance names of bridged objects are chosen in the other federations. */
    public enum NamePolicy {
        /** The same name; when taken, {@code name@endpoint}, then {@code name@endpoint#2}, ... */
        SAME_OR_SUFFIX,
        /** Always {@code <prefix><name>} (then numbered when taken). */
        PREFIX,
        /** The same name or nothing: the object is not bridged where the name is taken. */
        SAME_ONLY,
        /** Let the RTI choose (no reservation). */
        RTI
    }

    private final String id;
    private final String source;
    private final Kind kind;
    private final ClassFilter filter;
    private final boolean promote;
    private final NamePolicy namePolicy;
    private final String namePrefix;
    /** router.names.template[.endpoint]: scope "" = every destination; "" value = none (cancels the general one) */
    private final Map<String, String> nameTemplates;
    /** router.names.maxlength[.endpoint]: scope "" = every destination; 0 = no limit */
    private final Map<String, Integer> nameMaxLengths;
    /** 0.14.0: router.names.select / except .classes / .names [.endpoint]: which objects get the template, per scope */
    private final Map<String, NameCriteria> nameCriteria;
    private final java.util.Set<String> criteriaScopes;
    private final int queueCapacity;
    private final String rprMapping;
    private final boolean deleteOnStop;
    private final boolean provideForward;
    private final int provideForwardIntervalMillis;
    private final List<String> warnings = new ArrayList<String>();
    private final List<String> errors = new ArrayList<String>();
    private final List<ValueRule> valueRules;
    // talk
    private final String talkMatch;
    private final List<String> talkChannels;
    private final boolean talkLobbyOnly;
    private final boolean talkMirrorClients;
    private final boolean talkCreateMissingChannels;
    private final boolean talkCreateMappedChannels;
    private final int talkCreateWaitMillis;
    private final Map<String, Long> talkRadioMap;
    private final String talkRadioEndpoint;
    private final int talkSampleRate;
    /** 0.14.9: comms.audio.jittermaxms (0 = off) and its .<endpoint> values. */
    private final int commsJitterMs;
    private final Map<String, Integer> commsJitterByEndpoint;
    private final int talkHangTimeMillis;
    private final String talkRadioEntityId;
    private final Map<String, Map<String, String>> talkChannelMap;
    private final boolean talkMessagesOnly;
    private final List<String> talkMessageKinds;
    private final boolean talkTrackChannels;
    private final Map<String, Map<String, String>> talkChannelUuidMap;
    private final boolean talkPcmLittleEndian;
    private final String talkRprEncoding;
    private final int talkRprSampleRate;
    private final String raw;
    // pdu relay
    private final List<Integer> pduTypes;
    // 0.12.0: NETN properties for objects from non-NETN endpoints
    private final Netn netn;

    /**
     * 0.14.1: the HLA Comms settings are {@code comms.*}; the old {@code talk.*} keys still work (undocumented,
     * configurations in the field use them). A {@code talk.<key>} is read as {@code comms.<key>} unless that is set.
     */
    static SimwProperties commsAliases(SimwProperties p) {
        String[] old = p.getKeysWithPrefix("talk.");
        String kind = p.getString("router.kind", "").trim().toLowerCase(Locale.ROOT);
        boolean oldKind = kind.equals("talk") || kind.equals("pitchtalk");
        if (old.length == 0 && !oldKind) {
            return p;
        }
        SimwProperties q = new SimwProperties().merge(p);
        if (oldKind) {
            q.set("router.kind", "comms", p.getSource("router.kind"), p.getSourceLine("router.kind"));
        }
        for (String key : old) {
            String c = "comms." + key.substring("talk.".length());
            if (!q.isSet(c)) {
                q.set(c, p.getString(key), p.getSource(key), p.getSourceLine(key));
            }
            q.remove(key);
        }
        return q;
    }

    /**
     * @param id      kit id, or the gateway id for an inline router
     * @param p       properties with {@code router.*} / {@code comms.*} keys (the old {@code talk.*} keys are read too)
     * @param source  file, for messages
     * @param baseDir folder for relative paths (the junctions folder)
     */
    public RouterConfig(String id, SimwProperties p, String source, File baseDir) {
        this.id = id;
        this.source = source;
        p = commsAliases(p);
        String k = p.getString("router.kind", "iem").trim().toLowerCase(Locale.ROOT);
        if (k.equals("comms") || k.equals("talk") || k.equals("pitchtalk")) {     // 0.14.1: comms; the others are old aliases
            kind = Kind.COMMS;
        } else if (k.equals("pdu") || k.equals("pdu-relay")) {
            kind = Kind.PDU;
        } else {
            if (!k.equals("iem")) {
                warnings.add("router " + id + ": unknown router.kind '" + k + "' (iem, comms, pdu); using iem");
            }
            kind = Kind.IEM;
        }
        List<Integer> types = new ArrayList<Integer>();
        for (String t : p.getStringArray("router.pdu.types")) {
            String x = t.trim();
            if (x.isEmpty()) {
                continue;
            }
            try {
                int v = Integer.parseInt(x);
                if (v < 1 || v > 255) {
                    throw new NumberFormatException();
                }
                if (!types.contains(v)) {
                    types.add(v);
                }
            } catch (NumberFormatException e) {
                errors.add("router " + id + ": router.pdu.types: '" + x + "' is not a PDU type (1-255)");
            }
        }
        this.pduTypes = Collections.unmodifiableList(types);
        this.filter = ClassFilter.fromProperties(p, "router.");
        this.promote = p.getBoolean("router.promote", true);
        String pol = p.getString("router.names.policy", "same-or-suffix").trim();
        String polLower = pol.toLowerCase(Locale.ROOT);
        String prefix = "";
        NamePolicy np;
        if (polLower.startsWith("prefix:")) {
            np = NamePolicy.PREFIX;
            prefix = pol.substring("prefix:".length());
        } else if (polLower.equals("same-only")) {
            np = NamePolicy.SAME_ONLY;
        } else if (polLower.equals("rti")) {
            np = NamePolicy.RTI;
        } else {
            if (!polLower.equals("same-or-suffix")) {
                warnings.add("router " + id + ": unknown router.names.policy '" + pol + "'; using same-or-suffix");
            }
            np = NamePolicy.SAME_OR_SUFFIX;
        }
        this.namePolicy = np;
        this.namePrefix = prefix;
        Map<String, String> templates = new LinkedHashMap<String, String>();
        for (String key : p.getKeysWithPrefix("router.names.template")) {
            String scope = key.equals("router.names.template") ? "" : key.startsWith("router.names.template.") ? key.substring(22) : null;
            if (scope == null) {
                continue;
            }
            String t = p.getString(key, "").trim();
            for (String problem : com.simweaver.junction.router.CopyNames.check(t)) {
                errors.add("router " + id + ": " + key + ": " + problem);
            }
            if (!t.isEmpty() && !com.simweaver.junction.router.CopyNames.distinguishes(t)) {
                warnings.add("router " + id + ": " + key + " has neither {name} nor a GUID token: every copy gets the same name (then #2 .. #4)");
            }
            templates.put(scope, t);
        }
        this.nameTemplates = Collections.unmodifiableMap(templates);
        Map<String, Integer> lengths = new LinkedHashMap<String, Integer>();
        for (String key : p.getKeysWithPrefix("router.names.maxlength")) {
            String scope = key.equals("router.names.maxlength") ? "" : key.startsWith("router.names.maxlength.") ? key.substring(23) : null;
            if (scope == null) {
                continue;
            }
            String v = p.getString(key, "").trim();
            try {
                int n = v.isEmpty() ? 0 : Integer.parseInt(v);
                if (n < 0) {
                    throw new NumberFormatException();
                }
                lengths.put(scope, n);
            } catch (NumberFormatException e) {
                errors.add("router " + id + ": " + key + ": '" + v + "' is not a length (a whole number; 0 = no limit)");
            }
        }
        this.nameMaxLengths = Collections.unmodifiableMap(lengths);
        // 0.14.0: which objects get the template; a scoped key replaces the general one of its kind
        String[] nameKinds = {"router.names.select.classes", "router.names.except.classes", "router.names.select.names", "router.names.except.names"};
        Map<String, Map<String, List<String>>> byKind = new LinkedHashMap<String, Map<String, List<String>>>();
        java.util.Set<String> cScopes = new java.util.TreeSet<String>();
        for (String kind : nameKinds) {
            Map<String, List<String>> scoped = new LinkedHashMap<String, List<String>>();
            for (String key : p.getKeysWithPrefix(kind)) {
                String scope = key.equals(kind) ? "" : key.startsWith(kind + ".") ? key.substring(kind.length() + 1) : null;
                if (scope == null) {
                    continue;
                }
                List<String> values = new ArrayList<String>();
                for (String v : p.getStringArray(key)) {
                    if (!v.trim().isEmpty()) {
                        values.add(v.trim());
                        if (kind.endsWith(".names")) {
                            String problem = NameCriteria.problem(v);
                            if (problem != null) {
                                errors.add("router " + id + ": " + key + ": " + problem);
                            }
                        }
                    }
                }
                scoped.put(scope, values);
                cScopes.add(scope);
            }
            byKind.put(kind, scoped);
        }
        Map<String, NameCriteria> criteria = new LinkedHashMap<String, NameCriteria>();
        java.util.Set<String> all = new java.util.TreeSet<String>(cScopes);
        all.add("");
        for (String scope : all) {
            List<List<String>> lists = new ArrayList<List<String>>();
            for (String kind : nameKinds) {
                Map<String, List<String>> scoped = byKind.get(kind);
                List<String> l = scoped.containsKey(scope) ? scoped.get(scope) : scoped.get("");
                lists.add(l == null ? Collections.<String>emptyList() : l);
            }
            try {
                criteria.put(scope, new NameCriteria(lists.get(0), lists.get(1), lists.get(2), lists.get(3)));
            } catch (IllegalArgumentException e) {
                criteria.put(scope, NameCriteria.ALL);           // the error is listed above
            }
        }
        this.nameCriteria = Collections.unmodifiableMap(criteria);
        cScopes.remove("");
        this.criteriaScopes = Collections.unmodifiableSet(cScopes);
        if (kind != Kind.PDU) {
            for (String scope : all) {
                NameCriteria c = criteria.get(scope);
                String t = templates.containsKey(scope) ? templates.get(scope) : templates.get("");
                if (!c.isAll() && (t == null || t.isEmpty())) {
                    warnings.add("router " + id + ": router.names.select / except" + (scope.isEmpty() ? "" : " ." + scope)
                            + " have no effect: no router.names.template" + (scope.isEmpty() ? "" : " for " + scope));
                }
            }
        }
        if (namePolicy == NamePolicy.RTI && !templates.isEmpty()) {
            warnings.add("router " + id + ": router.names.template is used instead of router.names.policy=rti where it applies");
        }
        this.queueCapacity = Math.max(1000, p.getInt("router.queue.capacity", 50000));
        String mapping = p.getString("router.rpr.mapping", "mappings/rpr2-rpr3.mapping");
        File mf = new File(mapping);
        if (!mf.isAbsolute() && baseDir != null) {
            mf = new File(baseDir, mapping);
        }
        if (!p.isSet("router.rpr.mapping")) {
            // 0.14.5: the delivered table when the junctions folder has none of its own
            mf = com.simweaver.common.config.SimwPaths.findDelivered(mf.toPath(),
                    com.simweaver.common.config.SimwPaths.delivered("mappings", "rpr2-rpr3.mapping")).toFile();
        }
        this.rprMapping = mf.getPath();
        this.deleteOnStop = p.getBoolean("router.deleteobjectsonstop", true);
        // 0.9.19: a provide request the cache cannot answer is asked of the object's origin
        this.provideForward = p.getBoolean("router.provide.forward", true);
        int fi = p.getInt("router.provide.forwardintervalms", 1000);
        if (fi < 0 || fi > 3_600_000) {
            errors.add("router " + id + ": router.provide.forwardintervalms must be 0 - 3600000 (ms)");
            fi = 1000;
        }
        this.provideForwardIntervalMillis = fi;
        List<String> vkeys = new ArrayList<String>(Arrays.asList(p.getKeysWithPrefix(ValueRule.PREFIX)));
        Collections.sort(vkeys);
        Map<String, String> vvals = new LinkedHashMap<String, String>();
        for (String key : vkeys) {
            vvals.put(key, p.getString(key, ""));
        }
        List<String> verr = new ArrayList<String>();
        this.valueRules = Collections.unmodifiableList(ValueRule.parseAll(vkeys, vvals, verr));
        for (String e : verr) {
            errors.add("router " + id + ": " + e);
        }

        this.netn = new Netn(p, id, errors);

        this.talkMatch = p.getString("comms.match", "name").trim().toLowerCase(Locale.ROOT);
        List<String> ch = new ArrayList<String>();
        for (String c : p.getStringArray("comms.channels")) {
            if (!c.trim().isEmpty()) {
                ch.add(c.trim());
            }
        }
        this.talkChannels = Collections.unmodifiableList(ch.isEmpty() ? Collections.singletonList("*") : ch);
        // 0.9.16: comms.channels=none - the lobby only: every other channel's messages are dropped, seen or not
        boolean none = false;
        for (String c : ch) {
            none |= c.equalsIgnoreCase("none");
        }
        if (none && ch.size() > 1) {
            warnings.add("router " + id + ": comms.channels: 'none' (the lobby only) stands alone; the other entries are ignored");
        }
        this.talkLobbyOnly = none;
        this.talkMirrorClients = p.getBoolean("comms.mirrorclients", true);
        this.talkCreateMissingChannels = p.getBoolean("comms.createmissingchannels", false);
        this.talkCreateMappedChannels = p.getBoolean("comms.createmappedchannels", true);
        this.talkCreateWaitMillis = Math.max(0, p.getInt("comms.createwaitms", 3000));
        Map<String, Long> radio = new LinkedHashMap<String, Long>();
        for (String key : p.getKeysWithPrefix("comms.radio.map.")) {
            String channel = key.substring("comms.radio.map.".length());
            try {
                radio.put(channel, Long.parseLong(p.getString(key).trim()));
            } catch (NumberFormatException e) {
                warnings.add("router " + id + ": " + key + " must be a frequency in Hz");
            }
        }
        this.talkRadioMap = Collections.unmodifiableMap(radio);
        this.talkRadioEndpoint = p.getString("comms.radio.endpoint", "");
        this.talkSampleRate = p.getInt("comms.audio.samplerate", 16000);
        this.talkHangTimeMillis = p.getInt("comms.radio.hangtimems", 500);
        // 0.14.9: the adaptive audio jitter buffer, by destination endpoint
        Integer jd = jitterValue(p, "comms.audio.jittermaxms", id, warnings);
        this.commsJitterMs = jd == null ? 0 : jd;
        Map<String, Integer> jmap = new LinkedHashMap<String, Integer>();
        for (String key : p.getKeysWithPrefix("comms.audio.jittermaxms.")) {
            String ep = key.substring("comms.audio.jittermaxms.".length()).trim();
            Integer v = jitterValue(p, key, id, warnings);
            if (!ep.isEmpty() && v != null) {
                jmap.put(ep, v);
            }
        }
        this.commsJitterByEndpoint = Collections.unmodifiableMap(jmap);
        Map<String, Map<String, String>> cmap = new LinkedHashMap<String, Map<String, String>>();
        for (String key : p.getKeysWithPrefix("comms.channelmap")) {
            String scope = key.equals("comms.channelmap") ? "" : key.startsWith("comms.channelmap.") ? key.substring("comms.channelmap.".length()) : null;
            if (scope == null) {
                continue;
            }
            Map<String, String> pairs = new LinkedHashMap<String, String>();
            for (String pair : p.getString(key, "").split(";")) {
                if (pair.trim().isEmpty()) {
                    continue;
                }
                int gt = pair.indexOf('>');
                if (gt <= 0 || gt == pair.length() - 1) {
                    warnings.add("router " + id + ": " + key + ": '" + pair.trim() + "' is not <name>><name at the receiver>");
                    continue;
                }
                pairs.put(pair.substring(0, gt).trim(), pair.substring(gt + 1).trim());
            }
            cmap.put(scope, Collections.unmodifiableMap(pairs));
        }
        this.talkChannelMap = Collections.unmodifiableMap(cmap);
        String mode = p.getString("comms.mode", "full").trim().toLowerCase(Locale.ROOT);
        if (!mode.equals("full") && !mode.equals("messages")) {
            warnings.add("router " + id + ": comms.mode must be full or messages; using full");
            mode = "full";
        }
        this.talkMessagesOnly = mode.equals("messages");
        this.talkTrackChannels = p.getBoolean("comms.trackchannels", true);
        List<String> kinds = new ArrayList<String>();
        for (String kind : p.getStringArray("comms.messages")) {
            String x = kind.trim().toLowerCase(Locale.ROOT);
            if (x.isEmpty()) {
                continue;
            }
            if (Arrays.asList("audio", "radio", "text", "image").contains(x)) {
                kinds.add(x);
            } else {
                warnings.add("router " + id + ": comms.messages: '" + kind.trim() + "' is not audio, radio, text or image");
            }
        }
        if (kinds.isEmpty()) {
            kinds = talkMessagesOnly ? Arrays.asList("audio", "radio", "text") : Arrays.asList("audio", "radio", "text", "image");
        }
        this.talkMessageKinds = Collections.unmodifiableList(kinds);
        Map<String, Map<String, String>> umap = new LinkedHashMap<String, Map<String, String>>();
        for (String key : p.getKeysWithPrefix("comms.channeluuidmap")) {
            String scope = key.equals("comms.channeluuidmap") ? "" : key.startsWith("comms.channeluuidmap.") ? key.substring("comms.channeluuidmap.".length()) : null;
            if (scope == null) {
                continue;
            }
            Map<String, String> pairs = new LinkedHashMap<String, String>();
            for (String pair : p.getString(key, "").split(";")) {
                if (pair.trim().isEmpty()) {
                    continue;
                }
                int gt = pair.indexOf('>');
                String a = gt < 0 ? null : uuidHex(pair.substring(0, gt));
                String b = gt < 0 ? null : uuidHex(pair.substring(gt + 1));
                if (a == null || b == null) {
                    warnings.add("router " + id + ": " + key + ": '" + pair.trim() + "' is not <uuid>><uuid at the receiver>");
                    continue;
                }
                pairs.put(a, b);
            }
            umap.put(scope, Collections.unmodifiableMap(pairs));
        }
        this.talkChannelUuidMap = Collections.unmodifiableMap(umap);
        if (talkLobbyOnly && (!talkChannelMap.isEmpty() || !talkRadioMap.isEmpty() || !umap.isEmpty())) {
            warnings.add("router " + id + ": comms.channels=none passes the lobby only: comms.channelmap, comms.channeluuidmap and"
                    + " comms.radio.map are not used");
        }
        this.talkRadioEntityId = p.getString("comms.radio.entityid", "900-99-1").trim();
        if (!talkRadioEntityId.matches("\\d{1,5}-\\d{1,5}-\\d{1,5}")) {
            warnings.add("router " + id + ": comms.radio.entityid must be site-application-entity, e.g. 900-99-1");
        }
        String order = p.getString("comms.audio.pcmbyteorder", "little").trim().toLowerCase(Locale.ROOT);
        this.talkPcmLittleEndian = !order.startsWith("big");
        String enc = p.getString("comms.audio.rprencoding", "pcm16be").trim().toLowerCase(Locale.ROOT);
        if (!enc.equals("pcm16be") && !enc.equals("pcm16le") && !enc.equals("mulaw")) {
            warnings.add("router " + id + ": comms.audio.rprencoding must be pcm16be, pcm16le or mulaw; using pcm16be");
            enc = "pcm16be";
        }
        this.talkRprEncoding = enc;
        this.talkRprSampleRate = p.getInt("comms.audio.rprsamplerate", 0);
        StringBuilder sb = new StringBuilder();
        for (String key : p.getKeysSorted()) {
            if (key.startsWith("router.") || key.startsWith("comms.")) {
                sb.append(key).append('=').append(p.getString(key)).append('\n');
            }
        }
        this.raw = sb.toString();
    }

    public String getId() {
        return id;
    }

    public String getSource() {
        return source;
    }

    public Kind getKind() {
        return kind;
    }

    /** @return {@code router.pdu.types}: the PDU types a PDU relay passes; empty = all */
    public List<Integer> getPduTypes() {
        return pduTypes;
    }

    /** @return the router's class filter */
    public ClassFilter getFilter() {
        return filter;
    }

    /** @return bridge instances of a blocked class as their nearest allowed superclass */
    public boolean isPromote() {
        return promote;
    }

    public NamePolicy getNamePolicy() {
        return namePolicy;
    }

    public String getNamePrefix() {
        return namePrefix;
    }

    /**
     * @param destination the endpoint the copy is registered in
     * @return the name template for copies in that endpoint ({@code router.names.template.<endpoint>},
     *         else {@code router.names.template}), or null: the name policy applies
     */
    public String getNameTemplate(String destination) {
        String t = nameTemplates.containsKey(destination) ? nameTemplates.get(destination) : nameTemplates.get("");
        return t == null || t.isEmpty() ? null : t;
    }

    /** @return the longest name of a copy in that endpoint, 0 = no limit */
    public int getNameMaxLength(String destination) {
        Integer n = nameMaxLengths.containsKey(destination) ? nameMaxLengths.get(destination) : nameMaxLengths.get("");
        return n == null ? 0 : n;
    }

    /**
     * 0.14.0: which objects get the name template in that endpoint
     * ({@code router.names.select / except .classes / .names}, scoped keys before general ones).
     */
    public NameCriteria getNameCriteria(String destination) {
        NameCriteria c = nameCriteria.get(destination);
        return c != null ? c : nameCriteria.getOrDefault("", NameCriteria.ALL);
    }

    /** @return the endpoint ids that have a template, length or name criterion of their own */
    public java.util.Set<String> getNameScopes() {
        java.util.Set<String> s = new java.util.TreeSet<String>(nameTemplates.keySet());
        s.addAll(nameMaxLengths.keySet());
        s.addAll(criteriaScopes);
        s.remove("");
        return s;
    }

    public int getQueueCapacity() {
        return queueCapacity;
    }

    /** @return the RPR v2/v3 mapping file */
    public String getRprMapping() {
        return rprMapping;
    }

    /** @return delete the bridged objects in the destinations when the gateway stops */
    public boolean isDeleteOnStop() {
        return deleteOnStop;
    }

    /**
     * @return {@code router.provide.forward}: a provide request for attributes the gateway has no
     *         value of yet is passed on to the object's origin as a request
     */
    public boolean isProvideForward() {
        return provideForward;
    }

    /** @return {@code router.provide.forwardintervalms}: the same attribute of an object is asked for at most this often */
    public int getProvideForwardIntervalMillis() {
        return provideForwardIntervalMillis;
    }

    /** @return settings that were not understood (defaults used instead) */
    public List<String> getWarnings() {
        return Collections.unmodifiableList(warnings);
    }

    /** @return what prevents starting a gateway with this router (value rules that cannot be read) */
    public List<String> getErrors() {
        return Collections.unmodifiableList(errors);
    }

    /** @return the value rules ({@code router.valuemap.*}), in key order */
    public List<ValueRule> getValueRules() {
        return valueRules;
    }

    /** @return "name" or "description": how HLA Comms channels are matched */
    public String getTalkMatch() {
        return talkMatch;
    }

    /** @return channel names to bridge, "*" = all */
    public List<String> getTalkChannels() {
        return talkChannels;
    }

    /** @return true for {@code talk.channels=none}: only the lobby's messages pass, no channel is bridged or created */
    public boolean isTalkLobbyOnly() {
        return talkLobbyOnly;
    }

    public boolean isTalkMirrorClients() {
        return talkMirrorClients;
    }

    public boolean isTalkCreateMissingChannels() {
        return talkCreateMissingChannels;
    }

    /**
     * @return {@code talk.createmappedchannels} (default true): a channel that {@code talk.channelmap}
     *         maps to a name the receiving federation lacks is registered there under that name
     */
    public boolean isTalkCreateMappedChannels() {
        return talkCreateMappedChannels;
    }

    /**
     * @return {@code talk.createwaitms} (default 3000): how long the gateway watches a Talk federation
     *         for its own channels, after joining, before it creates one there
     */
    public int getTalkCreateWaitMillis() {
        return talkCreateWaitMillis;
    }

    /** @return voice channel name to RPR frequency (Hz) */
    public Map<String, Long> getTalkRadioMap() {
        return talkRadioMap;
    }

    /** @return the endpoint that gets the RPR radio traffic of the Talk channels, "" = none */
    public String getTalkRadioEndpoint() {
        return talkRadioEndpoint;
    }

    public int getTalkSampleRate() {
        return talkSampleRate;
    }

    /** Largest {@code comms.audio.jittermaxms} accepted. */
    public static final int COMMS_JITTER_LIMIT_MS = 2000;

    private static Integer jitterValue(SimwProperties p, String key, String id, List<String> warnings) {
        String raw = p.getString(key, "").trim();
        if (raw.isEmpty()) {
            return null;
        }
        try {
            int v = Integer.parseInt(raw);
            if (v < 0 || v > COMMS_JITTER_LIMIT_MS) {
                warnings.add("router " + id + ": " + key + " must be 0-" + COMMS_JITTER_LIMIT_MS + " ms; using "
                        + Math.max(0, Math.min(COMMS_JITTER_LIMIT_MS, v)));
                v = Math.max(0, Math.min(COMMS_JITTER_LIMIT_MS, v));
            }
            return v;
        } catch (NumberFormatException e) {
            warnings.add("router " + id + ": " + key + " must be a number of milliseconds (0 = off); ignored");
            return null;
        }
    }

    /** @return {@code comms.audio.jittermaxms}: the jitter buffer's maximum delay in ms (0 = off; 0.14.9) */
    public int getCommsJitterMs() {
        return commsJitterMs;
    }

    /** @return {@code comms.audio.jittermaxms.<endpoint>}: endpoint id to its maximum (0 = off) */
    public Map<String, Integer> getCommsJitterByEndpoint() {
        return commsJitterByEndpoint;
    }

    /**
     * The jitter buffer's maximum for audio sent to an endpoint: its own
     * {@code comms.audio.jittermaxms.<endpoint>}, else {@code comms.audio.jittermaxms} for an
     * endpoint into a federation or exercise (not J2J or Kafka, which carry the audio on to another
     * server, where it is buffered), else 0.
     */
    public int commsJitterMs(String endpointId, EndpointType type) {
        Integer v = commsJitterByEndpoint.get(endpointId);
        if (v != null) {
            return v;
        }
        return type == EndpointType.J2J || type == EndpointType.KAFKA ? 0 : commsJitterMs;
    }

    public int getTalkHangTimeMillis() {
        return talkHangTimeMillis;
    }

    /**
     * {@code talk.channelmap=A>B; C>D}: channel A on one side is channel B on the other (both
     * ways); {@code talk.channelmap.<endpoint>=A>B}: when sending into that endpoint, channel A
     * is its channel B (and B is A on the way out of it).
     *
     * @return scope ("" = every endpoint, else an endpoint id) to name pairs
     */
    public Map<String, Map<String, String>> getTalkChannelMap() {
        return talkChannelMap;
    }

    /**
     * @return {@code talk.mode=messages}: the Talk endpoints only exchange Message interactions;
     *         no channels, clients, users, equipment or configuration objects are subscribed,
     *         mirrored or registered, and channel UUIDs pass unchanged unless
     *         {@code talk.channeluuidmap} maps them
     */
    public boolean isTalkMessagesOnly() {
        return talkMessagesOnly;
    }

    /**
     * @return {@code talk.trackchannels} (messages mode, default true): the channel objects of each
     *         Talk endpoint are watched read-only (UUID, name, description, frequency) so channels
     *         are matched by name and {@code talk.channelmap} applies; nothing is mirrored or
     *         created. False: no channel objects at all, UUIDs pass unchanged or by
     *         {@code talk.channeluuidmap}
     */
    public boolean isTalkTrackChannels() {
        return talkTrackChannels;
    }

    /** @return {@code talk.messages}: the message kinds bridged (audio, radio, text, image) */
    public List<String> getTalkMessageKinds() {
        return talkMessageKinds;
    }

    /**
     * {@code talk.channeluuidmap=<uuid>><uuid>; ...} (both ways) and
     * {@code talk.channeluuidmap.<endpoint>=...} (into that endpoint): channel UUIDs mapped
     * without channel tables (messages mode).
     *
     * @return scope ("" = every endpoint) to pairs of 32-digit lower-case hex UUIDs
     */
    public Map<String, Map<String, String>> getTalkChannelUuidMap() {
        return talkChannelUuidMap;
    }

    /**
     * @param text a UUID as 32 hex digits, or in the 8-4-4-4-12 form
     * @return 32 lower-case hex digits, or null when it is not a UUID
     */
    public static String uuidHex(String text) {
        if (text == null) {
            return null;
        }
        String h = text.trim().replace("-", "").toLowerCase(Locale.ROOT);
        return h.matches("[0-9a-f]{32}") ? h : null;
    }

    /** @return {@code talk.radio.entityid}: the DIS entity id that hosts the gateway's radios ("900-99-1") */
    public String getTalkRadioEntityId() {
        return talkRadioEntityId;
    }

    /** @return {@code talk.audio.pcmbyteorder}: true (default) when Talk's PCM16 is little endian */
    public boolean isTalkPcmLittleEndian() {
        return talkPcmLittleEndian;
    }

    /** @return {@code talk.audio.rprencoding}: pcm16be (default), pcm16le or mulaw, for Talk audio sent as RPR */
    public String getTalkRprEncoding() {
        return talkRprEncoding;
    }

    /** @return {@code talk.audio.rprsamplerate}: the sample rate of Talk audio sent as RPR (0 = Talk's) */
    public int getTalkRprSampleRate() {
        return talkRprSampleRate;
    }

    /** @return the router settings as text, for the UI */
    public String getRaw() {
        return raw;
    }

    /** @return the NETN properties feature ({@code router.netn.*}, 0.12.0) */
    public Netn getNetn() {
        return netn;
    }

    /**
     * {@code router.netn.*} (0.12.0): NETN properties for objects routed from an endpoint whose
     * model lacks them into one whose model has them (NETN-BASE {@code UniqueId}, NETN-ENTITY
     * {@code Callsign}). Off unless {@code router.netn.enabled=true}.
     */
    public static final class Netn implements Json.Writable {

        /** How a UniqueId is made. */
        public enum UniqueIdMode { STABLE, RANDOM, OFF }

        private final boolean enabled;
        private final UniqueIdMode uniqueIdMode;
        private final boolean callsign;
        private final List<String> classes;

        Netn(SimwProperties p, String id, List<String> errors) {
            this.enabled = p.getBoolean("router.netn.enabled", false);
            String u = p.getString("router.netn.uniqueid", "stable").trim().toLowerCase(Locale.ROOT);
            UniqueIdMode m;
            switch (u) {
                case "stable":
                case "":
                    m = UniqueIdMode.STABLE;
                    break;
                case "random":
                    m = UniqueIdMode.RANDOM;
                    break;
                case "off":
                case "none":
                case "false":
                    m = UniqueIdMode.OFF;
                    break;
                default:
                    errors.add("router " + id + ": router.netn.uniqueid: '" + u + "' is not stable, random or off");
                    m = UniqueIdMode.STABLE;
            }
            this.uniqueIdMode = m;
            String c = p.getString("router.netn.callsign", "marking").trim().toLowerCase(Locale.ROOT);
            switch (c) {
                case "marking":
                case "":
                case "true":
                    this.callsign = true;
                    break;
                case "off":
                case "none":
                case "false":
                    this.callsign = false;
                    break;
                default:
                    errors.add("router " + id + ": router.netn.callsign: '" + c + "' is not marking or off");
                    this.callsign = true;
            }
            List<String> cl = new ArrayList<String>();
            for (String x : p.getStringArray("router.netn.classes")) {
                if (!x.trim().isEmpty()) cl.add(x.trim());
            }
            if (cl.isEmpty()) cl.add("*");
            this.classes = Collections.unmodifiableList(cl);
        }

        /** Off: everything at its default (for tests and other routers). */
        public static Netn off() {
            return new Netn(new SimwProperties(), "", new ArrayList<String>());
        }

        public boolean isEnabled() {
            return enabled && (isUniqueId() || callsign);
        }

        public UniqueIdMode getUniqueIdMode() {
            return uniqueIdMode;
        }

        public boolean isUniqueId() {
            return uniqueIdMode != UniqueIdMode.OFF;
        }

        public boolean isCallsign() {
            return callsign;
        }

        /** @return the class patterns of {@code router.netn.classes} (default {@code *}) */
        public List<String> getClasses() {
            return classes;
        }

        @Override
        public Object toJson() {
            Json.JsonObject o = Json.object();
            o.put("enabled", enabled);
            o.put("uniqueid", uniqueIdMode.name().toLowerCase(Locale.ROOT));
            o.put("callsign", callsign ? "marking" : "off");
            o.put("classes", classes);
            return o;
        }
    }

    @Override
    public Object toJson() {
        Json.JsonObject o = Json.object();
        o.put("id", id);
        o.put("source", source);
        o.put("kind", kind.name().toLowerCase(Locale.ROOT));
        o.put("filter", filter);
        o.put("filtertext", filter.toString());
        o.put("promote", promote);
        o.put("namepolicy", namePolicy.name().toLowerCase(Locale.ROOT).replace('_', '-'));
        if (!nameTemplates.isEmpty()) {
            o.put("nametemplates", new LinkedHashMap<String, Object>(nameTemplates));
        }
        if (!nameMaxLengths.isEmpty()) {
            o.put("namemaxlengths", new LinkedHashMap<String, Object>(nameMaxLengths));
        }
        Map<String, Object> nc = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, NameCriteria> e : nameCriteria.entrySet()) {
            if (!e.getValue().isAll() || !criteriaScopes.isEmpty()) {
                nc.put(e.getKey(), e.getValue());
            }
        }
        if (!nc.isEmpty()) {
            o.put("namecriteria", nc);                   // 0.14.0: "" = every destination
        }
        o.put("valuemap", valueRules);
        if (kind == Kind.IEM) {
            o.put("netn", netn);
        }
        if (kind != Kind.PDU) {
            o.put("provideforward", provideForward);
            o.put("provideforwardintervalms", provideForwardIntervalMillis);
        }
        if (kind == Kind.PDU) {
            o.put("pdutypes", pduTypes);
        }
        if (kind == Kind.COMMS) {
            o.put("commsmatch", talkMatch);
            o.put("commschannels", talkChannels);
            o.put("commslobbyonly", talkLobbyOnly);
            o.put("commsmirrorclients", talkMirrorClients);
            o.put("commsradiomap", new LinkedHashMap<String, Object>(talkRadioMap));
            o.put("commsradioendpoint", talkRadioEndpoint);
            o.put("commsradioentityid", talkRadioEntityId);
            o.put("commschannelmap", new LinkedHashMap<String, Object>(talkChannelMap));
            o.put("commsmode", talkMessagesOnly ? "messages" : "full");
            o.put("commsmessages", talkMessageKinds);
            o.put("commstrackchannels", talkTrackChannels);
            o.put("commschanneluuidmap", new LinkedHashMap<String, Object>(talkChannelUuidMap));
            o.put("commscreatemissingchannels", talkCreateMissingChannels);
            o.put("commscreatemappedchannels", talkCreateMappedChannels);
            o.put("commssamplerate", talkSampleRate);
            o.put("commsjittermaxms", commsJitterMs);
            o.put("commsjitterbyendpoint", new LinkedHashMap<String, Object>(commsJitterByEndpoint));
        }
        o.put("settings", raw);
        o.put("warnings", warnings);
        o.put("errors", errors);
        return o;
    }
}
