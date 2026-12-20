package com.mcbot.fabricclient;

import io.github.vasilisdragon.voxel.VoxelCell;

/** Admit one horizontal recovery lane using the active iron search budget and the original heading. */
final class MissionIronProductiveBandRecoveryPolicy {
    static final int MIN_PRODUCTIVE_FEET_Y = IronExposureLanePlanner.MIN_PRODUCTIVE_FEET_Y;
    static final int MAX_PRODUCTIVE_FEET_Y = IronExposureLanePlanner.MAX_PRODUCTIVE_FEET_Y;
    static final int MAX_EPOCH_BLOCKS = IronProspectAtlas.DEFAULT_BLOCK_LIMIT;
    static final long MAX_EPOCH_ACTIVE_MS = IronProspectAtlas.DEFAULT_TIME_LIMIT_MS;

    enum Status {
        LEGACY,
        ADMITTED,
        REJECTED
    }

    record Request(
        String action,
        String reason,
        String commandId,
        VoxelCell feet,
        Double targetX,
        Double targetY,
        Double targetZ,
        boolean grounded,
        boolean dry,
        boolean bodyClear,
        boolean supportStable,
        boolean stanceSafe,
        int epoch,
        int remainingBlocks,
        long remainingActiveMs
    ) {
    }

    record Decision(
        Status status,
        String reason,
        String commandId,
        VoxelCell feet,
        StaircaseDescentPlanner.Direction2d heading,
        Double targetX,
        Double targetZ,
        int epoch,
        int remainingBlocks,
        long remainingActiveMs
    ) {
        Decision {
            status = status == null ? Status.REJECTED : status;
            reason = reason == null ? "" : reason;
            commandId = commandId == null ? "" : commandId;
        }

        boolean admitted() {
            return status == Status.ADMITTED;
        }
    }

    private MissionIronProductiveBandRecoveryPolicy() {
    }

    static boolean applies(String action, String reason, String commandId) {
        return "mine_nearby_iron".equals(action)
            && "mission:MINE_IRON_RECOVERY".equals(reason)
            && commandId != null
            && commandId.startsWith("mission-");
    }

    static Decision assess(Request request) {
        return assess(request, null);
    }

    static Decision assess(Request request, VoxelCell restockFrontier) {
        if (request == null) {
            return rejected(null, "missing_request");
        }
        if (!applies(request.action(), request.reason(), request.commandId())) {
            return legacy(request);
        }
        if (request.feet() == null) {
            return rejected(request, "missing_feet");
        }
        // The same target can be one lane away from four different starting blocks.
        if (restockFrontier != null && !restockFrontier.equals(request.feet())) {
            return rejected(request, "frontier_not_restored");
        }
        if (request.feet().y() < MIN_PRODUCTIVE_FEET_Y
            || request.feet().y() > MAX_PRODUCTIVE_FEET_Y) {
            return rejected(request, "outside_productive_band");
        }
        String stance = stanceFailure(request);
        if (!stance.isEmpty()) {
            return rejected(request, stance);
        }
        if (request.targetX() == null || request.targetZ() == null) {
            return rejected(request, "missing_horizontal_target");
        }
        if (!Double.isFinite(request.targetX()) || !Double.isFinite(request.targetZ())) {
            return rejected(request, "non_finite_horizontal_target");
        }
        if (request.epoch() <= 0) {
            return rejected(request, "invalid_epoch");
        }
        String budget = budgetFailure(request, MAX_EPOCH_BLOCKS, MAX_EPOCH_ACTIVE_MS);
        if (!budget.isEmpty()) {
            return rejected(request, budget);
        }

        StaircaseDescentPlanner.Direction2d heading = cardinalHeading(
            request.feet(),
            request.targetX(),
            request.targetZ()
        );
        if (heading == null) {
            return rejected(request, "target_not_cardinal");
        }
        if (cardinalDistance(request.feet(), request.targetX(), request.targetZ())
            != IronExposureLanePlanner.LANE_LENGTH) {
            return rejected(request, "target_distance_mismatch");
        }
        return new Decision(
            Status.ADMITTED,
            "productive_band_recovery_admitted",
            request.commandId(),
            request.feet(),
            heading,
            request.targetX(),
            request.targetZ(),
            request.epoch(),
            request.remainingBlocks(),
            request.remainingActiveMs()
        );
    }

    /** Recheck the live stance and budget without rebasing the target on the moving player. */
    static String revalidationFailure(Decision frozen, Request live) {
        if (frozen == null || !frozen.admitted()) {
            return "missing_admission";
        }
        if (live == null || !applies(live.action(), live.reason(), live.commandId())
            || !frozen.commandId().equals(live.commandId())) {
            return "command_changed";
        }
        if (live.feet() == null || frozen.feet() == null
            || live.feet().y() != frozen.feet().y()) {
            return "plane_changed";
        }
        String stance = stanceFailure(live);
        if (!stance.isEmpty()) {
            return stance;
        }
        if (!sameFiniteTarget(frozen.targetX(), live.targetX())
            || !sameFiniteTarget(frozen.targetZ(), live.targetZ())) {
            return "target_changed";
        }
        if (live.epoch() != frozen.epoch()) {
            return "epoch_changed";
        }
        return budgetFailure(live, frozen.remainingBlocks(), frozen.remainingActiveMs());
    }

    private static String stanceFailure(Request live) {
        if (!live.grounded()) {
            return "not_grounded";
        }
        if (!live.dry()) {
            return "wet_stance";
        }
        if (!live.bodyClear()) {
            return "body_unclear";
        }
        if (!live.supportStable()) {
            return "unstable_support";
        }
        if (!live.stanceSafe()) {
            return "unsafe_stance";
        }
        // Even a matching Y would let a descent-shaped intent through.
        if (live.targetY() != null) {
            return "target_y_forbidden";
        }
        return "";
    }

    private static String budgetFailure(Request live, int maxBlocks, long maxActiveMs) {
        if (live.remainingBlocks() <= 0) {
            return "epoch_blocks_exhausted";
        }
        if (live.remainingBlocks() > maxBlocks) {
            return "epoch_block_budget_increased";
        }
        if (live.remainingActiveMs() <= 0L) {
            return "epoch_time_exhausted";
        }
        if (live.remainingActiveMs() > maxActiveMs) {
            return "epoch_time_budget_increased";
        }
        return "";
    }

    private static boolean sameFiniteTarget(Double frozen, Double live) {
        return frozen != null
            && live != null
            && Double.isFinite(frozen)
            && Double.isFinite(live)
            && Double.compare(frozen, live) == 0;
    }

    private static StaircaseDescentPlanner.Direction2d cardinalHeading(
        VoxelCell feet,
        double targetX,
        double targetZ
    ) {
        double flooredX = Math.floor(targetX);
        double flooredZ = Math.floor(targetZ);
        if (flooredX < Integer.MIN_VALUE || flooredX > Integer.MAX_VALUE
            || flooredZ < Integer.MIN_VALUE || flooredZ > Integer.MAX_VALUE) {
            return null;
        }
        long deltaX = (long) flooredX - feet.x();
        long deltaZ = (long) flooredZ - feet.z();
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

    private static long cardinalDistance(VoxelCell feet, double targetX, double targetZ) {
        long flooredX = (long) Math.floor(targetX);
        long flooredZ = (long) Math.floor(targetZ);
        return Math.abs(flooredX - feet.x()) + Math.abs(flooredZ - feet.z());
    }

    private static Decision legacy(Request request) {
        return new Decision(
            Status.LEGACY,
            "not_applicable",
            request.commandId(),
            request.feet(),
            null,
            request.targetX(),
            request.targetZ(),
            request.epoch(),
            request.remainingBlocks(),
            request.remainingActiveMs()
        );
    }

    private static Decision rejected(Request request, String reason) {
        return new Decision(
            Status.REJECTED,
            reason,
            request == null ? "" : request.commandId(),
            request == null ? null : request.feet(),
            null,
            request == null ? null : request.targetX(),
            request == null ? null : request.targetZ(),
            request == null ? -1 : request.epoch(),
            request == null ? 0 : request.remainingBlocks(),
            request == null ? 0L : request.remainingActiveMs()
        );
    }
}
