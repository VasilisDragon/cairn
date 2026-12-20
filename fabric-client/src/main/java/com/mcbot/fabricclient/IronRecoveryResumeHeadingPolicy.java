package com.mcbot.fabricclient;

/** Selects the heading restored after a tool-restock round trip. */
final class IronRecoveryResumeHeadingPolicy {
    private IronRecoveryResumeHeadingPolicy() {
    }

    static StaircaseDescentPlanner.Direction2d select(
        boolean productiveBandRecovery,
        StaircaseDescentPlanner.Direction2d frozenRecoveryHeading,
        StaircaseDescentPlanner.Direction2d priorPlaneHeading
    ) {
        if (productiveBandRecovery && frozenRecoveryHeading != null) {
            return frozenRecoveryHeading;
        }
        return priorPlaneHeading;
    }
}
