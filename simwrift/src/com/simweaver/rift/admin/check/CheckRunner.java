package com.simweaver.rift.admin.check;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 0.14.7: runs the checks, in report order. A check that throws is reported (CHK-001) and the others still run.
 */
public final class CheckRunner {

    /** The parts {@code --check=<part>} takes, in the order of the report. */
    public static final List<String> PARTS = Collections.unmodifiableList(
            Arrays.asList("server", "junctions", "datasources", "j2j"));

    private final List<Check> checks;

    public CheckRunner(List<Check> checks) {
        this.checks = new ArrayList<Check>(checks);
    }

    /** Every check of phase 1, in report order. */
    public static CheckRunner standard() {
        return new CheckRunner(Arrays.<Check>asList(
                new FolderCheck(),
                new ServerSettingsCheck(),
                new TlsCheck(),
                new SecurityCheck(),
                new LoggingCheck(),
                new MapCheck(),
                new RtiCheck(),
                new JunctionCheck(),
                new DatasourceCheck(),
                new J2jCheck()));
    }

    public List<Check> checks() {
        return Collections.unmodifiableList(checks);
    }

    /**
     * Runs the checks of the given parts (empty: all).
     *
     * @throws IllegalArgumentException for a part no check has
     */
    public Findings run(CheckContext ctx, Set<String> parts) {
        Set<String> want = parts == null ? Collections.<String>emptySet() : new LinkedHashSet<String>(parts);
        for (String p : want) {
            if (!PARTS.contains(p)) {
                throw new IllegalArgumentException("'" + p + "' is not a part of the check: use " + String.join(", ", PARTS));
            }
        }
        Findings out = new Findings();
        for (Check c : checks) {
            if (!want.isEmpty() && !want.contains(c.part())) {
                continue;
            }
            out.area(c.area());
            try {
                c.run(ctx, out);
            } catch (Exception | LinkageError e) {
                out.area(c.area());
                out.add(Codes.CHK_FAILED, null, 0, c.area(), "the " + c.area() + " check failed: " + e, null);
            }
        }
        return out;
    }
}
