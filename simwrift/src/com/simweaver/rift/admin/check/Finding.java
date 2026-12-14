package com.simweaver.rift.admin.check;

/**
 * 0.14.7: one finding of the configuration check: what was found, where (file and line, when it is in a file), and
 * what to do.
 */
public final class Finding {

    public final Code code;
    /** The part of the configuration: Folders, Server settings, HTTPS … */
    public final String area;
    /** The file, as {@link com.simweaver.rift.admin.Site#show} writes it; null when the finding is not about one file. */
    public final String file;
    /** The line in the file (1 = the first), or 0. */
    public final int line;
    /** What the finding is about (a key, a gateway, a token); may be null. */
    public final String subject;
    /** What was found, in plain words. */
    public final String text;
    /** What to do; the code's advice unless the check has a better one. */
    public final String fix;

    Finding(Code code, String area, String file, int line, String subject, String text, String fix) {
        this.code = code;
        this.area = area;
        this.file = file;
        this.line = line;
        this.subject = subject;
        this.text = text;
        this.fix = fix == null || fix.isEmpty() ? code.fix : fix;
    }

    /** Where, for the text report: {@code etc/server.root.settings:12}, or empty. */
    public String where() {
        if (file == null) {
            return "";
        }
        return line > 0 ? file + ":" + line : file;
    }

    @Override
    public String toString() {
        String w = where();
        return code.severity + " " + code.id + (w.isEmpty() ? "" : " " + w) + ": " + text;
    }
}
