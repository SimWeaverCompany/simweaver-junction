package com.simweaver.common.config.catalog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 0.14.7: the settings one kind of settings file may hold (the server's {@code server.root.settings}, a datasource
 * file, an endpoint or router kit, a gateway file, the J2J member list), see {@link Catalogs}. Finds the setting of
 * a key (also by an older name), and the nearest known key for a mistyped one.
 */
public final class SettingsCatalog {

    /** A key found in the catalog. */
    public static final class Found {
        /** The setting. */
        public final Setting setting;
        /** The older name the key used, when it is one (still read); else null. */
        public final String oldName;
        /** The key as the setting knows it, when a gateway file's key stands for a kit's (else the key itself). */
        public final String as;

        Found(Setting setting, String oldName, String as) {
            this.setting = setting;
            this.oldName = oldName;
            this.as = as;
        }
    }

    /** A part of the key space that belongs to another catalog: {@code junction.endpoint.<id>.} → {@code endpoint.}. */
    private static final class Delegate {
        final String[] prefix;      // segments, "<id>" for a variable one
        final SettingsCatalog to;
        final String toPrefix;

        Delegate(String prefix, SettingsCatalog to, String toPrefix) {
            this.prefix = prefix.split("\\.");
            this.to = to;
            this.toPrefix = toPrefix;
        }

        /** The rest of the key after the prefix, or null when it does not start with it. */
        String rest(String key) {
            String[] p = key.split("\\.", -1);
            if (p.length <= prefix.length) {
                return null;
            }
            for (int i = 0; i < prefix.length; i++) {
                boolean var = prefix[i].startsWith("<");
                if (var ? p[i].isEmpty() : !prefix[i].equals(p[i])) {
                    return null;
                }
            }
            StringBuilder sb = new StringBuilder();
            for (int i = prefix.length; i < p.length; i++) {
                if (sb.length() > 0) {
                    sb.append('.');
                }
                sb.append(p[i]);
            }
            return sb.toString();
        }
    }

    private final String name;
    private final String file;
    private final List<Setting> settings = new ArrayList<Setting>();
    private final List<Delegate> delegates = new ArrayList<Delegate>();

    /**
     * @param name what the file is, for messages ("server settings")
     * @param file where it is, for messages ("etc/server.root.settings")
     */
    public SettingsCatalog(String name, String file) {
        this.name = name;
        this.file = file;
    }

    public String name() {
        return name;
    }

    public String file() {
        return file;
    }

    SettingsCatalog add(Setting... s) {
        for (Setting x : s) {
            settings.add(x);
        }
        return this;
    }

    SettingsCatalog delegate(String prefix, SettingsCatalog to, String toPrefix) {
        delegates.add(new Delegate(prefix, to, toPrefix));
        return this;
    }

    /** Every setting of this catalog (not those of delegated parts). */
    public List<Setting> all() {
        return Collections.unmodifiableList(settings);
    }

    /** The setting with exactly this key (as written in the catalog), or null. */
    public Setting setting(String key) {
        for (Setting s : settings) {
            if (s.key().equals(key)) {
                return s;
            }
        }
        return null;
    }

    /** The setting a key is, or null when the catalog does not know it. */
    public Found find(String key) {
        for (Setting s : settings) {
            if (!s.isPattern() && s.matches(key)) {
                return new Found(s, null, key);
            }
        }
        for (Setting s : settings) {
            if (s.isPattern() && s.matches(key)) {
                return new Found(s, null, key);
            }
        }
        for (Setting s : settings) {
            for (String a : s.aliases()) {
                if (aliasMatches(a, key, s.isRest())) {
                    return new Found(s, key, key);
                }
            }
        }
        for (Delegate d : delegates) {
            String rest = d.rest(key);
            if (rest != null) {
                Found f = d.to.find(d.toPrefix + rest);
                if (f != null) {
                    return new Found(f.setting, f.oldName, d.toPrefix + rest);
                }
            }
        }
        return null;
    }

    private static boolean aliasMatches(String alias, String key, boolean rest) {
        if (alias.indexOf('<') < 0) {
            return alias.equals(key);
        }
        Setting a = Setting.text(alias);
        return (rest ? a.rest() : a).matches(key);
    }

    /**
     * The known key nearest to a key the catalog does not know (a typing mistake: at most two or three letters
     * different), or null.
     */
    public String suggest(String key) {
        String best = null;
        int bestD = Integer.MAX_VALUE;
        int limit = key.length() <= 12 ? 2 : 3;
        for (String candidate : candidates(key)) {
            int d = distance(key, candidate);
            if (d == 0 && !candidate.equals(key)) {
                d = 1;                                  // the same but for case: keys are case-sensitive
            }
            if (d > 0 && d <= limit && d < bestD) {
                best = candidate;
                bestD = d;
            }
        }
        return best;
    }

    private List<String> candidates(String key) {
        List<String> out = new ArrayList<String>();
        String[] p = key.split("\\.", -1);
        for (Setting s : settings) {
            if (s.isInternal() || s.isCommandLineOnly()) {
                continue;
            }
            if (!s.isPattern()) {
                out.add(s.key());
                continue;
            }
            // a pattern: its variable parts filled from the key itself, so only the fixed parts are compared
            String[] seg = s.key().split("\\.");
            StringBuilder sb = new StringBuilder();
            boolean ok = true;
            for (int i = 0; i < seg.length; i++) {
                if (sb.length() > 0) {
                    sb.append('.');
                }
                if (s.isRest() && seg[i].startsWith("<") && i == seg.length - 1) {
                    if (p.length <= i) {
                        ok = false;
                        break;
                    }
                    sb.append(String.join(".", java.util.Arrays.copyOfRange(p, i, p.length)));
                } else if (seg[i].startsWith("<")) {
                    if (p.length <= i) {
                        ok = false;
                        break;
                    }
                    sb.append(p[i]);
                } else {
                    sb.append(seg[i]);
                }
            }
            if (ok) {
                out.add(sb.toString());
            }
        }
        for (Delegate d : delegates) {
            // junction.endpoint.<id>.hla.fomz: suggest from the endpoint catalog, written back with the prefix
            String rest = d.rest(key);
            if (rest != null) {
                String s = d.to.suggest(d.toPrefix + rest);
                if (s != null && s.startsWith(d.toPrefix)) {
                    String head = key.substring(0, key.length() - rest.length());
                    out.add(head + s.substring(d.toPrefix.length()));
                }
            }
        }
        return out;
    }

    /** Levenshtein distance, case ignored. */
    static int distance(String a, String b) {
        String x = a.toLowerCase(java.util.Locale.ROOT);
        String y = b.toLowerCase(java.util.Locale.ROOT);
        int[] prev = new int[y.length() + 1];
        int[] cur = new int[y.length() + 1];
        for (int j = 0; j <= y.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= x.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= y.length(); j++) {
                int c = x.charAt(i - 1) == y.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + c);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[y.length()];
    }
}
