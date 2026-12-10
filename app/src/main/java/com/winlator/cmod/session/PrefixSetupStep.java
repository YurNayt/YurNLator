package com.winlator.cmod.session;

/** Small testable gate: persist a setup marker only after the operation itself succeeds. */
final class PrefixSetupStep {
    interface Operation { boolean run(); }

    private PrefixSetupStep() {}

    static boolean applyIfNeeded(boolean alreadyApplied, Operation apply, Operation commit) {
        if (alreadyApplied) return true;
        return apply.run() && commit.run();
    }
}
