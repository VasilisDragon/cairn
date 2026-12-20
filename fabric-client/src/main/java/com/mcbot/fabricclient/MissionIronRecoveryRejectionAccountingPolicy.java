package com.mcbot.fabricclient;

/** Charge work up to a rejected recovery only to the epoch that admitted it. */
final class MissionIronRecoveryRejectionAccountingPolicy {
    private MissionIronRecoveryRejectionAccountingPolicy() {
    }

    record Request(
        boolean recoveryAdmitted,
        boolean recoveryStarted,
        boolean epochActive,
        int recoveryEpoch,
        int currentEpoch,
        boolean alreadyAccounted,
        int prospectBlocks,
        long activeMs
    ) {
    }

    record Decision(boolean account, String reason) {
    }

    static Decision assess(Request request) {
        if (request == null || !request.recoveryAdmitted() || !request.recoveryStarted()) {
            return new Decision(false, "not_admitted");
        }
        if (!request.epochActive()) {
            return new Decision(false, "epoch_inactive");
        }
        if (request.recoveryEpoch() != request.currentEpoch()) {
            return new Decision(false, "epoch_changed");
        }
        if (request.alreadyAccounted()) {
            return new Decision(false, "already_accounted");
        }
        if (Math.max(0, request.prospectBlocks()) == 0 && Math.max(0L, request.activeMs()) == 0L) {
            return new Decision(false, "no_work");
        }
        return new Decision(true, "none");
    }
}
