package com.mcbot.fabricclient;

import io.github.vasilisdragon.voxel.ExploreFrontierPlanner;
import io.github.vasilisdragon.voxel.ExploreFrontierPlanner.Plan;
import io.github.vasilisdragon.voxel.VoxelCell;
import java.util.List;

/** Client decisions about when to request, follow or shorten a frontier route. */
final class ExploreFrontierPolicy {
    private static final long ROUTE_CACHE_MS = 1_500L;

    private ExploreFrontierPolicy() {
    }

    static boolean reasonAllowed(String reason) {
        return reason != null && reason.startsWith("exploration:");
    }

    static boolean shouldAttempt(
        String reason,
        boolean normalRouteFound,
        boolean safeDropSelected,
        boolean alreadyAttempted
    ) {
        return reasonAllowed(reason) && !normalRouteFound && !safeDropSelected && !alreadyAttempted;
    }

    static String attemptKey(String commandId, VoxelCell start) {
        return String.valueOf(commandId) + ":" + String.valueOf(start);
    }

    static boolean routeStale(long computedAtMs, long nowMs) {
        return nowMs - computedAtMs >= ROUTE_CACHE_MS;
    }

    static boolean commandChanged(String activeCommandId, String commandId) {
        return activeCommandId != null && !activeCommandId.isEmpty() && !activeCommandId.equals(commandId);
    }

    static boolean aimAtFrontier(boolean frontierRoute, boolean finalWaypoint) {
        return frontierRoute && finalWaypoint;
    }

    static String driveSuffix(boolean frontierRoute, boolean nextWaypointBelow, boolean originalTargetBelow) {
        boolean descending = frontierRoute ? nextWaypointBelow : originalTargetBelow;
        return descending ? "_nav3d_descend" : "_nav3d";
    }

    static boolean reached(VoxelCell actualFeet, VoxelCell frontier) {
        return actualFeet != null && actualFeet.equals(frontier);
    }

    static boolean descendingStep(VoxelCell playerFeet, VoxelCell nextWaypoint) {
        return playerFeet != null && nextWaypoint != null && nextWaypoint.y() < playerFeet.y();
    }

    static Plan stageBeforeProgressingDescent(Plan plan, double targetX, double targetZ) {
        if (plan == null || plan.route().size() < 2) {
            return plan;
        }
        List<VoxelCell> route = plan.route();
        for (int index = 1; index < route.size(); index++) {
            VoxelCell before = route.get(index - 1);
            VoxelCell after = route.get(index);
            if (after.y() >= before.y()
                || horizontalDistance(after, targetX, targetZ) >= horizontalDistance(before, targetX, targetZ) - 0.01D) {
                continue;
            }
            double remainingDistance = horizontalDistance(before, targetX, targetZ);
            if (index < 2 || plan.startDistance() - remainingDistance < ExploreFrontierPlanner.MIN_PROGRESS_BLOCKS) {
                return null;
            }
            return new Plan(
                before,
                route.subList(0, index),
                "safe_drop_staging_frontier",
                plan.expandedNodes(),
                plan.startDistance(),
                remainingDistance
            );
        }
        return plan;
    }

    private static double horizontalDistance(VoxelCell cell, double targetX, double targetZ) {
        if (cell == null || !Double.isFinite(targetX) || !Double.isFinite(targetZ)) {
            return Double.POSITIVE_INFINITY;
        }
        return Math.hypot((cell.x() + 0.5D) - targetX, (cell.z() + 0.5D) - targetZ);
    }
}
