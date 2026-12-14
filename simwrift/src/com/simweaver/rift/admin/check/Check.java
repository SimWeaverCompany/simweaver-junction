package com.simweaver.rift.admin.check;

/**
 * 0.14.7: one area of the configuration check. A check reads, and never changes anything; it does not connect to
 * other computers unless {@link CheckContext#probe} is set. It may throw: the runner reports that as CHK-001 and
 * goes on with the next check.
 */
public interface Check {

    /** The area's name in the report: "HTTPS", "Junction" … */
    String area();

    /** The key used with {@code --check=<part>} and by the wizard: server, junctions, datasources, j2j … */
    String part();

    void run(CheckContext ctx, Findings out) throws Exception;
}
