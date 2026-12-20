package com.mcbot.fabricclient;

/** One-computation/one-attempt latch scoped strictly to workspace session and iron epoch. */
final class IronWorkspacePlaneBootstrapState {
    record Key(String workspaceId, long workspaceSessionRevision, int ironEpoch) {
        Key {
            workspaceId = workspaceId == null ? "" : workspaceId;
        }

        boolean valid() {
            return !workspaceId.isBlank() && workspaceSessionRevision >= 0L && ironEpoch > 0;
        }
    }

    enum Admission {
        AVAILABLE,
        COMPUTATION_USED,
        ATTEMPT_USED,
        INVALID
    }

    private Key key;
    private boolean computationUsed;
    private boolean physicalAttemptUsed;
    private boolean duplicateSuppressionLogged;
    private int baselineLaneCount = -1;
    private int baselineProspectBlocks = -1;

    /**
     * Freezes the atlas-work baseline for this workspace-session/epoch pair.  The atlas retains
     * lane signatures across epochs, so comparing against mission-global counts would
     * permanently disable a later epoch's otherwise valid workspace egress.
     */
    boolean observeWorkBaseline(Key nextKey, int laneCount, int prospectBlocks) {
        if (nextKey == null || !nextKey.valid() || laneCount < 0 || prospectBlocks < 0) {
            return false;
        }
        synchronize(nextKey);
        if (baselineLaneCount < 0) {
            baselineLaneCount = laneCount;
            baselineProspectBlocks = prospectBlocks;
        }
        return true;
    }

    boolean workOccurredSinceBaseline(Key nextKey, int laneCount, int prospectBlocks) {
        if (!observeWorkBaseline(nextKey, laneCount, prospectBlocks)) {
            return true;
        }
        return laneCount != baselineLaneCount || prospectBlocks != baselineProspectBlocks;
    }

    Admission computationAdmission(Key nextKey) {
        if (nextKey == null || !nextKey.valid()) {
            return Admission.INVALID;
        }
        return nextKey.equals(key) && computationUsed ? Admission.COMPUTATION_USED : Admission.AVAILABLE;
    }

    boolean beginComputation(Key nextKey) {
        if (computationAdmission(nextKey) != Admission.AVAILABLE) {
            return false;
        }
        synchronize(nextKey);
        computationUsed = true;
        return true;
    }

    Admission physicalAttemptAdmission(Key nextKey) {
        if (nextKey == null || !nextKey.equals(key) || !computationUsed) {
            return Admission.INVALID;
        }
        return physicalAttemptUsed ? Admission.ATTEMPT_USED : Admission.AVAILABLE;
    }

    boolean beginPhysicalAttempt(Key nextKey) {
        if (physicalAttemptAdmission(nextKey) != Admission.AVAILABLE) {
            return false;
        }
        physicalAttemptUsed = true;
        return true;
    }

    /** Report a repeated request once per workspace session and epoch. */
    boolean recordDuplicateSuppression(Key nextKey) {
        Admission admission = computationAdmission(nextKey);
        if (admission != Admission.COMPUTATION_USED || duplicateSuppressionLogged) {
            return false;
        }
        duplicateSuppressionLogged = true;
        return true;
    }

    void clear() {
        key = null;
        computationUsed = false;
        physicalAttemptUsed = false;
        duplicateSuppressionLogged = false;
        baselineLaneCount = -1;
        baselineProspectBlocks = -1;
    }

    private void synchronize(Key nextKey) {
        if (nextKey.equals(key)) {
            return;
        }
        clear();
        key = nextKey;
    }
}
