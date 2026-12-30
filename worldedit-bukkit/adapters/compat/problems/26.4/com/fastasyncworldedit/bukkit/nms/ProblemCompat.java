package com.fastasyncworldedit.bukkit.nms;

import net.minecraft.util.ProblemReporter;

/**
 * Problems have a severity since 26.4.
 */
final class ProblemCompat {

    private ProblemCompat() {
    }

    static void error(ProblemReporter reporter, ProblemReporter.Error problem) {
        reporter.reportError(problem);
    }

    static void warning(ProblemReporter reporter, ProblemReporter.Warning problem) {
        reporter.reportWarning(problem);
    }

}
