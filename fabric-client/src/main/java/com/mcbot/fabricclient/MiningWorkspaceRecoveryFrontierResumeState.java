package com.mcbot.fabricclient;

import io.github.vasilisdragon.voxel.VoxelCell;

/**
 * Transaction-local evidence latch and one-shot lifecycle for recovery-frontier restoration.
 *
 * <p>This state does not move the player or complete commands.  It only retains independently
 * verified evidence and freezes the exact recovery command that a caller may route back to the
 * transaction frontier.</p>
 */
final class MiningWorkspaceRecoveryFrontierResumeState {
    enum BeginResult {
        STARTED,
        ALREADY_ACTIVE,
        REJECTED
    }

    enum EvidenceResult {
        OBSERVED,
        ARMED,
        DUPLICATE,
        NO_TRANSACTION,
        REJECTED
    }

    record Snapshot(
        MiningWorkspaceRecoveryFrontierResumePolicy.TransactionIdentity transaction,
        boolean typedStonePickaxeDeltaVerified,
        boolean exactWorkspaceTableReuseVerified,
        boolean resumeStarted,
        boolean frontierRestored,
        MiningWorkspaceRecoveryFrontierResumePolicy.FrozenRecovery recovery
    ) {
        boolean active() {
            return transaction != null;
        }

        boolean armed() {
            return active()
                && typedStonePickaxeDeltaVerified
                && exactWorkspaceTableReuseVerified;
        }
    }

    record Transition(EvidenceResult result, String reason, boolean armed) {
        Transition {
            result = result == null ? EvidenceResult.REJECTED : result;
            reason = reason == null ? "" : reason;
        }
    }

    private MiningWorkspaceRecoveryFrontierResumePolicy.TransactionIdentity transaction;
    private boolean typedStonePickaxeDeltaVerified;
    private boolean exactWorkspaceTableReuseVerified;
    private boolean resumeStarted;
    private boolean frontierRestored;
    private MiningWorkspaceRecoveryFrontierResumePolicy.FrozenRecovery recovery;

    BeginResult begin(
        MiningWorkspaceRecoveryFrontierResumePolicy.TransactionIdentity nextTransaction
    ) {
        if (!MiningWorkspaceRecoveryFrontierResumePolicy.transactionFailure(nextTransaction)
            .isEmpty()) {
            return BeginResult.REJECTED;
        }
        if (transaction != null) {
            return MiningWorkspaceRecoveryFrontierResumePolicy.sameIdentity(
                transaction,
                nextTransaction
            ) ? BeginResult.ALREADY_ACTIVE : BeginResult.REJECTED;
        }
        transaction = nextTransaction;
        typedStonePickaxeDeltaVerified = false;
        exactWorkspaceTableReuseVerified = false;
        resumeStarted = false;
        frontierRestored = false;
        recovery = null;
        return BeginResult.STARTED;
    }

    Transition observeCraftCompletion(
        MiningWorkspaceRecoveryFrontierResumePolicy.CraftEvidence evidence
    ) {
        if (transaction == null) {
            return transition(EvidenceResult.NO_TRANSACTION, "missing_transaction");
        }
        String failure = MiningWorkspaceRecoveryFrontierResumePolicy.craftEvidenceFailure(
            transaction,
            evidence
        );
        if (!failure.isEmpty()) {
            return transition(EvidenceResult.REJECTED, failure);
        }
        if (typedStonePickaxeDeltaVerified) {
            return transition(EvidenceResult.DUPLICATE, "typed_stone_pickaxe_delta_already_verified");
        }
        typedStonePickaxeDeltaVerified = true;
        return transition(
            armed() ? EvidenceResult.ARMED : EvidenceResult.OBSERVED,
            "typed_stone_pickaxe_delta_verified"
        );
    }

    /**
     * Converts a stop-wrapped executor receipt back to the frozen transaction contract.
     * BrainLink deliberately replaces a completed craft intent with {@code stop}; the receipt's
     * command ID and typed completion remain authoritative, while action/reason come only from the
     * already-validated transaction identity.
     */
    Transition observeFrozenCraftCompletion(String commandId, String completionReason) {
        if (transaction == null) {
            return transition(EvidenceResult.NO_TRANSACTION, "missing_transaction");
        }
        return observeCraftCompletion(
            new MiningWorkspaceRecoveryFrontierResumePolicy.CraftEvidence(
                commandId,
                transaction.originalAction(),
                transaction.originalReason(),
                completionReason
            )
        );
    }

    Transition observeExactTableReuse(
        MiningWorkspaceRecoveryFrontierResumePolicy.TableReuseEvidence evidence
    ) {
        if (transaction == null) {
            return transition(EvidenceResult.NO_TRANSACTION, "missing_transaction");
        }
        String failure = MiningWorkspaceRecoveryFrontierResumePolicy.tableReuseEvidenceFailure(
            transaction,
            evidence
        );
        if (!failure.isEmpty()) {
            return transition(EvidenceResult.REJECTED, failure);
        }
        if (exactWorkspaceTableReuseVerified) {
            return transition(EvidenceResult.DUPLICATE, "exact_workspace_table_already_verified");
        }
        exactWorkspaceTableReuseVerified = true;
        return transition(
            armed() ? EvidenceResult.ARMED : EvidenceResult.OBSERVED,
            "exact_workspace_table_verified"
        );
    }

    MiningWorkspaceRecoveryFrontierResumePolicy.Admission assessRecovery(
        MiningWorkspaceRecoveryFrontierResumePolicy.RecoveryRequest request
    ) {
        return MiningWorkspaceRecoveryFrontierResumePolicy.assess(
            transaction,
            typedStonePickaxeDeltaVerified,
            exactWorkspaceTableReuseVerified,
            resumeStarted,
            request
        );
    }

    boolean recordResumeStarted(
        MiningWorkspaceRecoveryFrontierResumePolicy.Admission admission
    ) {
        if (!armed()
            || resumeStarted
            || frontierRestored
            || admission == null
            || !admission.resumeRequired()
            || admission.recovery() == null
            || !MiningWorkspaceRecoveryFrontierResumePolicy.sameIdentity(
                transaction,
                admission.recovery().transaction()
            )) {
            return false;
        }
        recovery = admission.recovery();
        resumeStarted = true;
        return true;
    }

    /**
     * Rebinds the frozen transaction only after the route-suffix coordinator has atomically
     * replaced the canonical trail.
     *
     * <p>The replacement is deliberately narrower than a normal identity refresh: the trail
     * revision must advance by exactly one and every other transaction field must remain
     * identical.  All independently verified evidence and recovery lifecycle state survive the
     * rebind.  Any mismatch leaves this object byte-for-byte unchanged.</p>
     */
    boolean rebindAfterVerifiedTrailRepair(
        MiningWorkspaceRecoveryFrontierResumePolicy.TransactionIdentity nextTransaction
    ) {
        if (transaction == null
            || transaction.workspaceTrailRevision() == Long.MAX_VALUE
            || nextTransaction == null
            || nextTransaction.workspaceTrailRevision()
                != transaction.workspaceTrailRevision() + 1L
            || !MiningWorkspaceRecoveryFrontierResumePolicy.transactionFailure(nextTransaction)
                .isEmpty()) {
            return false;
        }
        MiningWorkspaceRecoveryFrontierResumePolicy.TransactionIdentity expected =
            new MiningWorkspaceRecoveryFrontierResumePolicy.TransactionIdentity(
                transaction.originalCommandId(),
                transaction.originalAction(),
                transaction.originalReason(),
                transaction.worldIdentity(),
                transaction.dimensionId(),
                transaction.workspaceId(),
                transaction.workspaceSessionRevision(),
                nextTransaction.workspaceTrailRevision(),
                transaction.epoch(),
                transaction.planeId(),
                transaction.heading(),
                transaction.frontier()
            );
        if (!MiningWorkspaceRecoveryFrontierResumePolicy.sameIdentity(
            expected,
            nextTransaction
        )) {
            return false;
        }

        MiningWorkspaceRecoveryFrontierResumePolicy.FrozenRecovery reboundRecovery = null;
        if (recovery != null) {
            if (!MiningWorkspaceRecoveryFrontierResumePolicy.sameIdentity(
                transaction,
                recovery.transaction()
            )) {
                return false;
            }
            reboundRecovery = new MiningWorkspaceRecoveryFrontierResumePolicy.FrozenRecovery(
                recovery.commandId(),
                recovery.action(),
                recovery.reason(),
                recovery.targetX(),
                recovery.targetY(),
                recovery.targetZ(),
                recovery.targetCell(),
                recovery.heading(),
                recovery.frontier(),
                nextTransaction,
                recovery.resumeRouteLength()
            );
        }

        transaction = nextTransaction;
        recovery = reboundRecovery;
        return true;
    }

    MiningWorkspaceRecoveryFrontierResumePolicy.Arrival recordFrontierArrival(
        MiningWorkspaceRecoveryFrontierResumePolicy.RecoveryRequest liveRequest,
        VoxelCell feet,
        boolean grounded,
        boolean dry,
        boolean bodyClear,
        boolean supportStable
    ) {
        if (frontierRestored) {
            return new MiningWorkspaceRecoveryFrontierResumePolicy.Arrival(
                MiningWorkspaceRecoveryFrontierResumePolicy.ArrivalStatus.REJECTED_NEUTRAL,
                "frontier_already_restored",
                MiningWorkspaceRecoveryFrontierResumePolicy.NEUTRAL_COMPLETION_REASON,
                null
            );
        }
        MiningWorkspaceRecoveryFrontierResumePolicy.Arrival arrival =
            MiningWorkspaceRecoveryFrontierResumePolicy.assessArrival(
                recovery,
                liveRequest,
                feet,
                grounded,
                dry,
                bodyClear,
                supportStable
            );
        if (arrival.restored()) {
            frontierRestored = true;
        }
        return arrival;
    }

    Snapshot snapshot() {
        return new Snapshot(
            transaction,
            typedStonePickaxeDeltaVerified,
            exactWorkspaceTableReuseVerified,
            resumeStarted,
            frontierRestored,
            recovery
        );
    }

    boolean active() {
        return transaction != null;
    }

    boolean armed() {
        return transaction != null
            && typedStonePickaxeDeltaVerified
            && exactWorkspaceTableReuseVerified;
    }

    boolean resumeStarted() {
        return resumeStarted;
    }

    boolean frontierRestored() {
        return frontierRestored;
    }

    MiningWorkspaceRecoveryFrontierResumePolicy.FrozenRecovery recovery() {
        return recovery;
    }

    void clear() {
        transaction = null;
        typedStonePickaxeDeltaVerified = false;
        exactWorkspaceTableReuseVerified = false;
        resumeStarted = false;
        frontierRestored = false;
        recovery = null;
    }

    private Transition transition(EvidenceResult result, String reason) {
        return new Transition(result, reason, armed());
    }
}
