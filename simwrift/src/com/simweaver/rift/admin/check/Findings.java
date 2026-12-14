package com.simweaver.rift.admin.check;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 0.14.7: what the configuration check found, by area, in the order the checks ran: the findings, and the lines
 * that say what is fine ("HTTPS: etc/keystore.p12, valid until …"), so the report also shows what was looked at.
 */
public final class Findings {

    /** One area of the report. */
    public static final class Section {
        public final String area;
        public final List<String> ok = new ArrayList<String>();
        public final List<Finding> findings = new ArrayList<Finding>();

        Section(String area) {
            this.area = area;
        }
    }

    private final Map<String, Section> sections = new LinkedHashMap<String, Section>();
    private String area = "General";

    /** The area the next findings belong to. */
    public Findings area(String a) {
        area = a;
        section(a);
        return this;
    }

    public String currentArea() {
        return area;
    }

    private Section section(String a) {
        Section s = sections.get(a);
        if (s == null) {
            s = new Section(a);
            sections.put(a, s);
        }
        return s;
    }

    /** A line saying what is fine. */
    public void ok(String line) {
        section(area).ok.add(line);
    }

    /** A finding about the area as a whole. */
    public Finding add(Code code, String text) {
        return add(code, null, 0, null, text, null);
    }

    /** A finding in a file (line 0: the file as a whole). */
    public Finding add(Code code, String file, int line, String subject, String text) {
        return add(code, file, line, subject, text, null);
    }

    /** A finding, with advice of its own (null: the code's). */
    public Finding add(Code code, String file, int line, String subject, String text, String fix) {
        Finding f = new Finding(code, area, file, line, subject, text, fix);
        section(area).findings.add(f);
        return f;
    }

    public List<Section> sections() {
        return Collections.unmodifiableList(new ArrayList<Section>(sections.values()));
    }

    /** Every finding, in report order. */
    public List<Finding> all() {
        List<Finding> r = new ArrayList<Finding>();
        for (Section s : sections.values()) {
            r.addAll(s.findings);
        }
        return r;
    }

    public int count(Code.Severity sev) {
        int n = 0;
        for (Finding f : all()) {
            if (f.code.severity == sev) {
                n++;
            }
        }
        return n;
    }

    /** Whether a finding with this code was made (tests). */
    public boolean has(Code c) {
        for (Finding f : all()) {
            if (f.code == c) {
                return true;
            }
        }
        return false;
    }

    /** The findings of one code (tests). */
    public List<Finding> of(Code c) {
        List<Finding> r = new ArrayList<Finding>();
        for (Finding f : all()) {
            if (f.code == c) {
                r.add(f);
            }
        }
        return r;
    }

    /**
     * The exit code of {@code --check}: 0 nothing to do, 1 warnings, 2 errors (with {@code strict}, warnings are
     * errors).
     */
    public int exitCode(boolean strict) {
        if (count(Code.Severity.ERROR) > 0) {
            return 2;
        }
        if (count(Code.Severity.WARN) > 0) {
            return strict ? 2 : 1;
        }
        return 0;
    }

    /** "2 errors, 1 warning, 3 notes" (or "no problems"). */
    public String summary() {
        int e = count(Code.Severity.ERROR);
        int w = count(Code.Severity.WARN);
        int i = count(Code.Severity.INFO);
        if (e + w + i == 0) {
            return "no problems";
        }
        List<String> parts = new ArrayList<String>();
        if (e > 0) {
            parts.add(e + (e == 1 ? " error" : " errors"));
        }
        if (w > 0) {
            parts.add(w + (w == 1 ? " warning" : " warnings"));
        }
        if (i > 0) {
            parts.add(i + (i == 1 ? " note" : " notes"));
        }
        return String.join(", ", parts);
    }
}
