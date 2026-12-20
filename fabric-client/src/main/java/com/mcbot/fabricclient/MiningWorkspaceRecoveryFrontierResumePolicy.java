package com.mcbot.fabricclient;

import io.github.vasilisdragon.voxel.VoxelCell;
import java.util.List;

/**
 * Pure admission and arrival policy for a recovery command queued behind a verified workspace
 * stone-pick restock.
 *
 * <p>The restock command and the recovery command deliberately have different command IDs.  The
 * former proves that the transaction really crafted a stone pickaxe at its exact table; the
 * latter owns the resume traversal and is dispatched unchanged only after the frozen mining
 * frontier has been restored.</p>
 */
final class MiningWorkspaceRecoveryFrontierResumePolicy {
    static final int RECOVERY_DISTANCE = IronExposureLanePlanner.LANE_LENGTH;
    static final String NEUTRAL_COMPLETION_REASON =
        "mine_nearby_iron_complete:tool_reserve_unavailable";
    static final String TYPED_STONE_PICK_COMPLETION =
        "craft_stone_pickaxe_complete:craft_stone_pickaxe_typed_delta_verified";

    enum AdmissionStatus {
        NOT_APPLICABLE,
        RESUME_REQUIRED,
        REJECTED_NEUTRAL
    }

    enum ArrivalStatus {
        FRONTIER_RESTORED,
        REJECTED_NEUTRAL
    }

    record TransactionIdentity(
        String originalCommandId,
        String originalAction,
        String originalReason,
        Object worldIdentity,
        String dimensionId,
        String workspaceId,
        long workspaceSessionRevision,
        long workspaceTrailRevision,
        int epoch,
        String planeId,
        StaircaseDescentPlanner.Direction2d heading,
        VoxelCell frontier
    ) {
        TransactionIdentity {
            originalCommandId = normalize(originalCommandId);
            originalAction = normalize(originalAction);
            originalReason = normalize(originalReason);
            dimensionId = normalize(dimensionId);
            workspaceId = normalize(workspaceId);
            planeId = normalize(planeId);
        }
    }

    record CraftEvidence(
        String commandId,
        String action,
        String reason,
        String completionReason
    ) {
        CraftEvidence {
            commandId = normalize(commandId);
            action = normalize(action);
            reason = normalize(reason);
            completionReason = normalize(completionReason);
        }
    }

    record TableReuseEvidence(
        String commandId,
        String workspaceId,
        MiningWorkspaceTransaction.Workstation workstation,
        boolean exactWorkspaceTableVerified
    ) {
        TableReuseEvidence {
            commandId = normalize(commandId);
            workspaceId = normalize(workspaceId);
            workstation = workstation == null
                ? MiningWorkspaceTransaction.Workstation.NONE
                : workstation;
        }
    }

    record RecoveryRequest(
        String commandId,
        String action,
        String reason,
        Double targetX,
        Double targetY,
        Double targetZ,
        boolean transactionAtWorkspace,
        TransactionIdentity liveTransaction,
        List<VoxelCell> resumeRoute
    ) {
        RecoveryRequest {
            commandId = normalize(commandId);
            action = normalize(action);
            reason = normalize(reason);
            resumeRoute = resumeRoute == null ? List.of() : List.copyOf(resumeRoute);
        }
    }

    record FrozenRecovery(
        String commandId,
        String action,
        String reason,
        Double targetX,
        Double targetY,
        Double targetZ,
        VoxelCell targetCell,
        StaircaseDescentPlanner.Direction2d heading,
        VoxelCell frontier,
        TransactionIdentity transaction,
        int resumeRouteLength
    ) {
    }

    record Admission(
        AdmissionStatus status,
        String reason,
        String completionReason,
        FrozenRecovery recovery
    ) {
        Admission {
            status = status == null ? AdmissionStatus.REJECTED_NEUTRAL : status;
            reason = normalize(reason);
            completionReason = normalize(completionReason);
        }

        boolean resumeRequired() {
            return status == AdmissionStatus.RESUME_REQUIRED && recovery != null;
        }

        boolean neutralFailure() {
            return status == AdmissionStatus.REJECTED_NEUTRAL
                && NEUTRAL_COMPLETION_REASON.equals(completionReason);
        }
    }

    record Arrival(
        ArrivalStatus status,
        String reason,
        String completionReason,
        FrozenRecovery recovery
    ) {
        Arrival {
            status = status == null ? ArrivalStatus.REJECTED_NEUTRAL : status;
            reason = normalize(reason);
            completionReason = normalize(completionReason);
        }

        boolean restored() {
            return status == ArrivalStatus.FRONTIER_RESTORED && recovery != null;
        }

        boolean neutralFailure() {
            return status == ArrivalStatus.REJECTED_NEUTRAL
                && NEUTRAL_COMPLETION_REASON.equals(completionReason);
        }
    }

    private MiningWorkspaceRecoveryFrontierResumePolicy() {
    }

    static String transactionFailure(TransactionIdentity transaction) {
        if (transaction == null) {
            return "missing_transaction";
        }
        if (transaction.originalCommandId().isBlank()
            || !transaction.originalCommandId().startsWith("mission-")) {
            return "invalid_restock_command";
        }
        if (!"craft_stone_pickaxe".equals(transaction.originalAction())) {
            return "restock_action_mismatch";
        }
        if (!"mission:MINE_IRON".equals(transaction.originalReason())) {
            return "restock_reason_mismatch";
        }
        if (transaction.worldIdentity() == null) {
            return "missing_world";
        }
        if (transaction.dimensionId().isBlank()) {
            return "missing_dimension";
        }
        if (transaction.workspaceId().isBlank()) {
            return "missing_workspace";
        }
        if (transaction.workspaceSessionRevision() < 0L) {
            return "invalid_workspace_session";
        }
        if (transaction.workspaceTrailRevision() < 0L) {
            return "invalid_workspace_trail";
        }
        if (transaction.epoch() <= 0) {
            return "invalid_epoch";
        }
        if (transaction.planeId().isBlank() || "none".equals(transaction.planeId())) {
            return "invalid_plane";
        }
        if (transaction.heading() == null) {
            return "missing_heading";
        }
        if (!validHeading(transaction.heading())) {
            return "invalid_heading";
        }
        if (transaction.frontier() == null) {
            return "missing_frontier";
        }
        return "";
    }

    static String craftEvidenceFailure(
        TransactionIdentity transaction,
        CraftEvidence evidence
    ) {
        String transactionFailure = transactionFailure(transaction);
        if (!transactionFailure.isEmpty()) {
            return transactionFailure;
        }
        if (evidence == null) {
            return "missing_craft_evidence";
        }
        if (!transaction.originalCommandId().equals(evidence.commandId())) {
            return "craft_command_mismatch";
        }
        if (!transaction.originalAction().equals(evidence.action())) {
            return "craft_action_mismatch";
        }
        if (!transaction.originalReason().equals(evidence.reason())) {
            return "craft_reason_mismatch";
        }
        if (!TYPED_STONE_PICK_COMPLETION.equals(evidence.completionReason())) {
            return "typed_stone_pickaxe_delta_unverified";
        }
        return "";
    }

    static String tableReuseEvidenceFailure(
        TransactionIdentity transaction,
        TableReuseEvidence evidence
    ) {
        String transactionFailure = transactionFailure(transaction);
        if (!transactionFailure.isEmpty()) {
            return transactionFailure;
        }
        if (evidence == null) {
            return "missing_table_reuse_evidence";
        }
        if (!transaction.originalCommandId().equals(evidence.commandId())) {
            return "table_reuse_command_mismatch";
        }
        if (!transaction.workspaceId().equals(evidence.workspaceId())) {
            return "table_reuse_workspace_mismatch";
        }
        if (evidence.workstation() != MiningWorkspaceTransaction.Workstation.TABLE) {
            return "table_reuse_not_table";
        }
        if (!evidence.exactWorkspaceTableVerified()) {
            return "exact_workspace_table_unverified";
        }
        return "";
    }

    static Admission assess(
        TransactionIdentity frozenTransaction,
        boolean typedStonePickaxeDeltaVerified,
        boolean exactWorkspaceTableReuseVerified,
        boolean resumeAlreadyStarted,
        RecoveryRequest request
    ) {
        if (request == null) {
            return neutralAdmission("missing_recovery_request");
        }
        if (!exactRecovery(request)) {
            return new Admission(
                AdmissionStatus.NOT_APPLICABLE,
                "not_applicable",
                "",
                null
            );
        }
        String frozenFailure = transactionFailure(frozenTransaction);
        if (!frozenFailure.isEmpty()) {
            return neutralAdmission(frozenFailure);
        }
        if (frozenTransaction.originalCommandId().equals(request.commandId())) {
            return neutralAdmission("recovery_command_reused");
        }
        if (resumeAlreadyStarted) {
            return neutralAdmission("resume_already_started");
        }
        if (!typedStonePickaxeDeltaVerified) {
            return neutralAdmission("typed_stone_pickaxe_delta_unverified");
        }
        if (!exactWorkspaceTableReuseVerified) {
            return neutralAdmission("exact_workspace_table_unverified");
        }
        if (!request.transactionAtWorkspace()) {
            return neutralAdmission("transaction_not_at_workspace");
        }
        String identityFailure = identityFailure(frozenTransaction, request.liveTransaction());
        if (!identityFailure.isEmpty()) {
            return neutralAdmission(identityFailure);
        }
        if (request.targetY() != null) {
            return neutralAdmission("target_y_forbidden");
        }
        if (request.targetX() == null || request.targetZ() == null) {
            return neutralAdmission("missing_horizontal_target");
        }
        if (!Double.isFinite(request.targetX()) || !Double.isFinite(request.targetZ())) {
            return neutralAdmission("non_finite_horizontal_target");
        }

        VoxelCell targetCell = targetCell(
            frozenTransaction.frontier(),
            request.targetX(),
            request.targetZ()
        );
        if (targetCell == null) {
            return neutralAdmission("horizontal_target_out_of_bounds");
        }
        StaircaseDescentPlanner.Direction2d heading = cardinalHeading(
            frozenTransaction.frontier(),
            targetCell
        );
        if (heading == null) {
            return neutralAdmission("target_not_cardinal");
        }
        if (cardinalDistance(frozenTransaction.frontier(), targetCell) != RECOVERY_DISTANCE) {
            return neutralAdmission("target_distance_mismatch");
        }
        if (request.resumeRoute().isEmpty()) {
            return neutralAdmission("resume_route_missing");
        }
        if (!frozenTransaction.frontier().equals(
            request.resumeRoute().get(request.resumeRoute().size() - 1)
        )) {
            return neutralAdmission("resume_route_endpoint_mismatch");
        }

        FrozenRecovery recovery = new FrozenRecovery(
            request.commandId(),
            request.action(),
            request.reason(),
            request.targetX(),
            request.targetY(),
            request.targetZ(),
            targetCell,
            heading,
            frozenTransaction.frontier(),
            frozenTransaction,
            request.resumeRoute().size()
        );
        return new Admission(
            AdmissionStatus.RESUME_REQUIRED,
            "frontier_resume_required",
            "",
            recovery
        );
    }

    static Arrival assessArrival(
        FrozenRecovery frozenRecovery,
        RecoveryRequest liveRequest,
        VoxelCell feet,
        boolean grounded,
        boolean dry,
        boolean bodyClear,
        boolean supportStable
    ) {
        if (frozenRecovery == null) {
            return neutralArrival("missing_frozen_recovery");
        }
        String requestFailure = frozenRecoveryFailure(frozenRecovery, liveRequest);
        if (!requestFailure.isEmpty()) {
            return neutralArrival(requestFailure);
        }
        if (feet == null || !frozenRecovery.frontier().equals(feet)) {
            return neutralArrival("frontier_not_restored");
        }
        if (!grounded) {
            return neutralArrival("frontier_not_grounded");
        }
        if (!dry) {
            return neutralArrival("frontier_wet");
        }
        if (!bodyClear) {
            return neutralArrival("frontier_body_unclear");
        }
        if (!supportStable) {
            return neutralArrival("frontier_support_unstable");
        }
        return new Arrival(
            ArrivalStatus.FRONTIER_RESTORED,
            "frontier_restored",
            "",
            frozenRecovery
        );
    }

    static String identityFailure(TransactionIdentity frozen, TransactionIdentity live) {
        String frozenFailure = transactionFailure(frozen);
        if (!frozenFailure.isEmpty()) {
            return frozenFailure;
        }
        if (live == null) {
            return "missing_live_transaction";
        }
        if (!frozen.originalCommandId().equals(live.originalCommandId())) {
            return "transaction_command_changed";
        }
        if (!frozen.originalAction().equals(live.originalAction())) {
            return "transaction_action_changed";
        }
        if (!frozen.originalReason().equals(live.originalReason())) {
            return "transaction_reason_changed";
        }
        if (frozen.worldIdentity() != live.worldIdentity()) {
            return "world_changed";
        }
        if (!frozen.dimensionId().equals(live.dimensionId())) {
            return "dimension_changed";
        }
        if (!frozen.workspaceId().equals(live.workspaceId())) {
            return "workspace_changed";
        }
        if (frozen.workspaceSessionRevision() != live.workspaceSessionRevision()) {
            return "workspace_session_changed";
        }
        if (frozen.workspaceTrailRevision() != live.workspaceTrailRevision()) {
            return "workspace_trail_changed";
        }
        if (frozen.epoch() != live.epoch()) {
            return "epoch_changed";
        }
        if (!frozen.planeId().equals(live.planeId())) {
            return "plane_changed";
        }
        if (!frozen.heading().equals(live.heading())) {
            return "heading_changed";
        }
        if (!frozen.frontier().equals(live.frontier())) {
            return "frontier_changed";
        }
        return "";
    }

    static boolean sameIdentity(TransactionIdentity left, TransactionIdentity right) {
        return left != null && right != null && identityFailure(left, right).isEmpty();
    }

    static boolean identityPreservedForRejection(String reason) {
        return switch (reason == null ? "" : reason) {
            case "missing_live_transaction",
                "transaction_command_changed",
                "transaction_action_changed",
                "transaction_reason_changed",
                "world_changed",
                "dimension_changed",
                "workspace_changed",
                "workspace_session_changed",
                "workspace_trail_changed",
                "epoch_changed",
                "plane_changed",
                "heading_changed",
                "frontier_changed",
                "recovery_command_reused",
                "recovery_command_changed",
                "recovery_contract_changed",
                "recovery_target_changed",
                "resume_route_endpoint_mismatch" -> false;
            default -> true;
        };
    }

    private static String frozenRecoveryFailure(
        FrozenRecovery frozen,
        RecoveryRequest live
    ) {
        if (live == null || !exactRecovery(live)) {
            return "recovery_command_changed";
        }
        if (!frozen.commandId().equals(live.commandId())) {
            return "recovery_command_changed";
        }
        if (!frozen.action().equals(live.action()) || !frozen.reason().equals(live.reason())) {
            return "recovery_contract_changed";
        }
        if (!sameTarget(frozen.targetX(), live.targetX())
            || live.targetY() != null
            || !sameTarget(frozen.targetZ(), live.targetZ())) {
            return "recovery_target_changed";
        }
        String identityFailure = identityFailure(frozen.transaction(), live.liveTransaction());
        if (!identityFailure.isEmpty()) {
            return identityFailure;
        }
        if (live.resumeRoute().isEmpty()
            || !frozen.frontier().equals(live.resumeRoute().get(live.resumeRoute().size() - 1))) {
            return "resume_route_endpoint_mismatch";
        }
        return "";
    }

    private static boolean exactRecovery(RecoveryRequest request) {
        return request != null
            && "mine_nearby_iron".equals(request.action())
            && "mission:MINE_IRON_RECOVERY".equals(request.reason())
            && request.commandId().startsWith("mission-");
    }

    private static boolean sameTarget(Double frozen, Double live) {
        return frozen != null
            && live != null
            && Double.isFinite(frozen)
            && Double.isFinite(live)
            && Double.compare(frozen, live) == 0;
    }

    private static VoxelCell targetCell(VoxelCell frontier, double targetX, double targetZ) {
        double flooredX = Math.floor(targetX);
        double flooredZ = Math.floor(targetZ);
        if (flooredX < Integer.MIN_VALUE || flooredX > Integer.MAX_VALUE
            || flooredZ < Integer.MIN_VALUE || flooredZ > Integer.MAX_VALUE) {
            return null;
        }
        return new VoxelCell((int) flooredX, frontier.y(), (int) flooredZ);
    }

    private static StaircaseDescentPlanner.Direction2d cardinalHeading(
        VoxelCell frontier,
        VoxelCell target
    ) {
        long deltaX = (long) target.x() - frontier.x();
        long deltaZ = (long) target.z() - frontier.z();
        if ((deltaX == 0L) == (deltaZ == 0L)) {
            return null;
        }
        if (deltaX > 0L) {
            return new StaircaseDescentPlanner.Direction2d(1, 0, "east");
        }
        if (deltaX < 0L) {
            return new StaircaseDescentPlanner.Direction2d(-1, 0, "west");
        }
        if (deltaZ > 0L) {
            return new StaircaseDescentPlanner.Direction2d(0, 1, "south");
        }
        return new StaircaseDescentPlanner.Direction2d(0, -1, "north");
    }

    private static long cardinalDistance(VoxelCell frontier, VoxelCell target) {
        return Math.abs((long) target.x() - frontier.x())
            + Math.abs((long) target.z() - frontier.z());
    }

    private static boolean validHeading(StaircaseDescentPlanner.Direction2d heading) {
        if (heading == null) {
            return false;
        }
        String expectedName;
        if (heading.dx() == 1 && heading.dz() == 0) {
            expectedName = "east";
        } else if (heading.dx() == -1 && heading.dz() == 0) {
            expectedName = "west";
        } else if (heading.dx() == 0 && heading.dz() == 1) {
            expectedName = "south";
        } else if (heading.dx() == 0 && heading.dz() == -1) {
            expectedName = "north";
        } else {
            return false;
        }
        return expectedName.equals(normalize(heading.name()));
    }

    private static Admission neutralAdmission(String reason) {
        return new Admission(
            AdmissionStatus.REJECTED_NEUTRAL,
            reason,
            NEUTRAL_COMPLETION_REASON,
            null
        );
    }

    private static Arrival neutralArrival(String reason) {
        return new Arrival(
            ArrivalStatus.REJECTED_NEUTRAL,
            reason,
            NEUTRAL_COMPLETION_REASON,
            null
        );
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}
