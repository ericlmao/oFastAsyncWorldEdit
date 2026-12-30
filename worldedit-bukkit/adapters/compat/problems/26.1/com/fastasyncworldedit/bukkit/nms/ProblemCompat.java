package com.fastasyncworldedit.bukkit.nms;

import net.minecraft.util.ProblemReporter;

final class ProblemCompat {

    private ProblemCompat() {
    }

    static void error(ProblemReporter reporter, ProblemReporter.Problem problem) {
        reporter.report(problem);
    }

    static void warning(ProblemReporter reporter, ProblemReporter.Problem problem) {
        reporter.report(problem);
    }

}
