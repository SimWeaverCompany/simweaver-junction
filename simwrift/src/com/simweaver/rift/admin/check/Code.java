package com.simweaver.rift.admin.check;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 0.14.7: one kind of finding of the configuration check: a stable id (for the docs and monitoring rules), its
 * severity, what it means and what to do. Every code is declared once, in {@link Codes}; the docs' list of codes
 * is written from them.
 */
public final class Code {

    /** How bad a finding is. */
    public enum Severity {
        /** The server, or a part of it, will not work. */
        ERROR,
        /** It works, but probably not as meant, or not safely. */
        WARN,
        /** Worth knowing. */
        INFO
    }

    private static final Map<String, Code> ALL = new LinkedHashMap<String, Code>();

    public final String id;
    public final Severity severity;
    /** What the finding means, for the docs' list. */
    public final String meaning;
    /** What to do, when there is something to do; may be empty. */
    public final String fix;

    private Code(String id, Severity severity, String meaning, String fix) {
        this.id = id;
        this.severity = severity;
        this.meaning = meaning;
        this.fix = fix;
    }

    /** Declares a code; an id used twice is a mistake in the code (thrown at class initialisation). */
    static synchronized Code of(String id, Severity severity, String meaning, String fix) {
        if (ALL.containsKey(id)) {
            throw new IllegalStateException("finding code " + id + " is declared twice");
        }
        Code c = new Code(id, severity, meaning, fix);
        ALL.put(id, c);
        return c;
    }

    /** Every code, in the order declared. */
    public static Map<String, Code> all() {
        Codes.init();
        return Collections.unmodifiableMap(ALL);
    }

    @Override
    public String toString() {
        return id;
    }
}
