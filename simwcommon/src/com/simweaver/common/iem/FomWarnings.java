package com.simweaver.common.iem;

import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 0.14.9: writes a model's merge warnings to a log, so that what the merge accepted with a
 * note (a datatype kept from the first module, a class repeated in an FDD) can be seen.
 */
public final class FomWarnings {

    /** At most this many warnings are logged one by one; the rest are counted. */
    public static final int MAX = 20;

    private FomWarnings() {
    }

    /**
     * @param who what the model is for, e.g. "Datasource X"; starts each line
     */
    public static void log(Logger log, String who, InformationExchangeModel model) {
        if (log == null || model == null) {
            return;
        }
        List<String> w = model.getWarnings();
        int n = Math.min(w.size(), MAX);
        for (int i = 0; i < n; i++) {
            log.log(Level.INFO, who + ": FOM note: " + w.get(i));
        }
        if (w.size() > n) {
            log.log(Level.INFO, who + ": FOM note: ... and " + (w.size() - n) + " more");
        }
    }
}
