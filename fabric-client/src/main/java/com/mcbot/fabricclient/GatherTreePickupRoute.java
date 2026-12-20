package com.mcbot.fabricclient;

import com.mcbot.fabricclient.GatherTreeOwnedDropSideRouteCommitmentState.Commitment;
import com.mcbot.fabricclient.GatherTreeOwnedDropSideRouteCommitmentState.InstallResult;
import com.mcbot.fabricclient.GatherTreeOwnedDropSideRouteCommitmentState.Scope;
import io.github.vasilisdragon.voxel.CollectTarget3DPlanner;
import io.github.vasilisdragon.voxel.VoxelCell;
import io.github.vasilisdragon.voxel.VoxelPerception;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** One side route and at most one handoff to the voxel planner per broken log. */
final class GatherTreePickupRoute {
    static final String REASON = "gather_tree_collect_owned_side";
    static final double INTERMEDIATE_EPSILON = 0.45D;
    static final double ENDPOINT_EPSILON = 0.10D;

    record Plan(List<GridCell> cells, int stanceY) {
        Plan {
            cells = List.copyOf(cells);
        }

        GridCell endpoint() {
            return cells.getLast();
        }

        static Plan find(GridPerception grid, GridCell start, GridCell goal, int stanceY) {
            List<GridCell> cells = GridAStar.route(grid, start, goal);
            return validPath(grid, start, goal, stanceY, cells) ? new Plan(cells, stanceY) : null;
        }
    }

    final GatherTreeOwnedDropSideRouteCommitmentState side = new GatherTreeOwnedDropSideRouteCommitmentState();
    private OwnedDropTracker.Position plannedDrop;
    private boolean handedOff;
    private boolean nudged;

    // A one-cell path only describes standing on the candidate already. It cannot
    // substitute for a failed search and is never installed as a detour.
    static boolean validPath(GridPerception grid, GridCell start, GridCell goal, int stanceY, List<GridCell> path) {
        if (path == null || path.isEmpty() || !start.equals(path.getFirst()) || !goal.equals(path.getLast())) {
            return false;
        }
        Set<GridCell> seen = new HashSet<>();
        GridCell previous = null;
        for (GridCell cell : path) {
            if (cell == null || !seen.add(cell) || !grid.inBounds(cell.x(), cell.z())
                || grid.isBlocked(cell.x(), cell.z()) || grid.surfaceY(cell.x(), cell.z()).isEmpty()) {
                return false;
            }
            if (previous != null && (Math.abs(previous.x() - cell.x()) + Math.abs(previous.z() - cell.z()) != 1
                || grid.traversalIssue(previous, cell) != TraversalIssue.NONE)) {
                return false;
            }
            previous = cell;
        }
        return grid.surfaceY(goal.x(), goal.z()).getAsInt() == stanceY;
    }

    boolean choosing() {
        return !handedOff && side.commitment() == null;
    }

    static boolean canCollectFrom(VoxelCell cell, OwnedDropTracker.Position drop) {
        return cell != null && drop != null && CollectTarget3DPlanner.withinPickupRange(cell, drop.x(), drop.y(), drop.z());
    }

    boolean install(Scope scope, Plan plan, OwnedDropTracker.Position drop, int baseline, long startedAt, long nowMs) {
        if (!choosing() || plan == null || plan.cells().size() < 2
            || !canCollectFrom(new VoxelCell(plan.endpoint().x(), plan.stanceY(), plan.endpoint().z()), drop)) return false;
        // There can be only one revision in this episode. The immutable cells are also
        // compared directly when resolving the supplied navigation command.
        var frozen = new Commitment(scope, scope.ownedDropEpisode(), plan.cells().toString(),
            plan.cells(), plan.endpoint(), plan.stanceY(), baseline, startedAt);
        if (side.install(frozen, nowMs) != InstallResult.INSTALLED) return false;
        plannedDrop = drop;
        return true;
    }

    String commandId() {
        Scope scope = side.scope();
        return scope.commandId() + ":tree:collect:side:" + scope.ownedDropEpisode() + ":" + scope.entityId();
    }

    boolean matches(Scope scope, OwnedDropTracker.Position drop) {
        double limit = OwnedDropTraversal.REPLAN_ITEM_MOVEMENT;
        if (!side.active() || !side.matchesScope(scope) || plannedDrop.squaredDistanceTo(drop) > limit * limit) return false;
        var cell = side.commitment().pickupCandidate();
        return canCollectFrom(new VoxelCell(cell.x(), side.commitment().stanceY(), cell.z()), drop);
    }

    boolean acceptsNavigation(String id, List<GridCell> waypoints, GridCell feet, int index) {
        return side.active() && commandId().equals(id) && side.commitment().route().equals(waypoints)
            && StrictSuppliedRouteExecutionPolicy.assess("navigate_to_point", REASON, feet, waypoints, index,
                StrictSuppliedRouteExecutionPolicy.FORWARD_RESYNCHRONIZATION_WINDOW)
                == StrictSuppliedRouteExecutionPolicy.Rejection.NONE;
    }

    boolean handOff(String reason, long nowMs) {
        if (handedOff) return false;
        if (side.active()) side.handOff(side.scope(), reason, nowMs);
        handedOff = true;
        return true;
    }

    CollectTarget3DPlanner.TargetPlan voxelPlan(VoxelPerception world, VoxelCell start, OwnedDropTracker.Position drop) {
        if (!handedOff) throw new IllegalStateException("Side route still owns this pickup");
        return world.isStandable(start.x(), start.y(), start.z())
            ? CollectTarget3DPlanner.chooseTarget(world, start, drop.x(), drop.y(), drop.z())
            : new CollectTarget3DPlanner.TargetPlan(null, List.of(), "start_unstandable");
    }

    boolean takeFinalNudge(GatherTreeOwnedDropSideRouteCommitmentState.FinalDirectEvidence evidence, long nowMs) {
        if (nudged || side.endpointConfirmationExpired(nowMs)
            || side.finalDirectAdmission(evidence) != GatherTreeOwnedDropSideRouteCommitmentState.FinalDirectAdmission.ADMITTED) {
            return false;
        }
        nudged = true;
        return true;
    }

    void reset() {
        side.resetLifecycle();
        plannedDrop = null;
        handedOff = false;
        nudged = false;
    }
}
