package com.simweaver.rift.admin.check;

/**
 * 0.14.7: prints the table of finding codes for the install guide (section 4), from {@link Codes}:
 * {@code java -cp out/classes:out/test com.simweaver.rift.admin.check.CodesDoc}. {@link CheckSelfTest} checks that
 * the guide lists every code.
 */
public final class CodesDoc {

    private CodesDoc() {
    }

    public static void main(String[] args) {
        System.out.println("| Code | Severity | Meaning | What to do |");
        System.out.println("|---|---|---|---|");
        for (Code c : Code.all().values()) {
            System.out.println("| " + c.id + " | " + label(c.severity) + " | " + c.meaning.replace("|", "\\|").replace("<", "&lt;").replace(">", "&gt;") + " | "
                    + c.fix.replace("|", "\\|").replace("<", "&lt;").replace(">", "&gt;") + " |");
        }
    }

    static String label(Code.Severity s) {
        return s == Code.Severity.ERROR ? "error" : s == Code.Severity.WARN ? "warning" : "note";
    }
}
