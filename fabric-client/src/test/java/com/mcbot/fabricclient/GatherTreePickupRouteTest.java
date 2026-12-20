package com.mcbot.fabricclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mcbot.fabricclient.GatherTreeOwnedDropSideRouteCommitmentState.FinalDirectEvidence;
import com.mcbot.fabricclient.GatherTreeOwnedDropSideRouteCommitmentState.Observation;
import com.mcbot.fabricclient.GatherTreeOwnedDropSideRouteCommitmentState.Scope;
import io.github.vasilisdragon.voxel.VoxelCell;
import io.github.vasilisdragon.voxel.VoxelPerception;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class GatherTreePickupRouteTest {
    private static final GridCell START = new GridCell(0, 0);
    private static final GridCell GOAL = new GridCell(4, 0);
    private static final OwnedDropTracker.Position DROP = new OwnedDropTracker.Position(4.5, 1, 0.5);
    private static final Scope SCOPE = new Scope("tree", 1, UUID.randomUUID(), "world", "overworld");

    // The grid treats a wall column as blocked. Only the voxel search can use a
    // passage under its lintel. A gap at the far end gives the grid a detour.
    private record Terrain(boolean gap, boolean passage) implements GridPerception, VoxelPerception {
        public int minX() { return 0; }
        public int maxX() { return 4; }
        public int minY() { return 0; }
        public int maxY() { return 5; }
        public int minZ() { return 0; }
        public int maxZ() { return 2; }
        public boolean isBlocked(int x, int z) { return x == 2 && (!gap || z < 2); }
        public OptionalInt surfaceY(int x, int z) { return isBlocked(x, z) ? OptionalInt.empty() : OptionalInt.of(1); }
        public boolean isSolid(int x, int y, int z) {
            return y == 0 || (isBlocked(x, z) && !(passage && z == 0 && y < 3));
        }
        public boolean isHazard(int x, int y, int z) { return false; }
    }

    @Test
    void failedGridSearchCannotInventAShortcutOrSuppressAVoxelPassage() {
        for (boolean open : List.of(false, true)) {
            var world = new Terrain(false, open);
            var route = new GatherTreePickupRoute();
            var candidate = GatherTreePickupRoute.Plan.find(world, START, GOAL, 1);
            assertNull(candidate);
            assertFalse(GatherTreePickupRoute.validPath(world, START, GOAL, 1, List.of(GOAL)));
            assertTrue(GatherTreePickupRoute.validPath(world, GOAL, GOAL, 1, List.of(GOAL)));
            assertFalse(route.install(SCOPE, candidate, DROP, 19, 100, 200));
            assertTrue(route.handOff("no_side_route", 200));
            var voxel = route.voxelPlan(world, new VoxelCell(0, 1, 0), DROP);
            assertEquals(open, voxel.cell() != null);
            assertEquals(open, voxel.route().contains(new VoxelCell(2, 1, 0)));
            assertFalse(route.handOff("retry", 250));
            assertFalse(route.choosing());
        }
    }

    @Test
    void aReachableCellMustAlsoBeInPickupRangeAndAllowsOnlyOneFinalNudge() {
        var route = new GatherTreePickupRoute();
        var plan = GatherTreePickupRoute.Plan.find(new Terrain(true, false), START, GOAL, 1);
        var below = new OwnedDropTracker.Position(4.5, -1, 0.5);
        assertFalse(route.install(SCOPE, plan, below, 19, 100, 200));
        var adjacent = new OwnedDropTracker.Position(3.5, 1, 0.5);
        assertTrue(route.install(SCOPE, plan, adjacent, 19, 100, 200));
        var beyondReach = new OwnedDropTracker.Position(2.9, 1, 0.5);
        assertFalse(route.matches(SCOPE, beyondReach));
        assertFalse(GatherTreePickupRoute.canCollectFrom(new VoxelCell(4, 1, 0), beyondReach));
        var frozen = route.side.commitment();
        var nudge = new FinalDirectEvidence(SCOPE, true, true, 1, true, true, true, true, true, true);
        assertFalse(route.takeFinalNudge(nudge, 250));
        for (long time : List.of(300L, 350L)) {
            route.side.observe(new Observation(SCOPE, frozen.routeRevision(), frozen.routeSignature(),
                plan.cells().size(), GOAL, 1, 4.5, 0.5, true, true, true, 19, false, time));
        }
        assertTrue(route.takeFinalNudge(nudge, 400));
        assertFalse(route.takeFinalNudge(nudge, 450));
    }

    @Test
    void detourStaysCommittedInsideDirectRangeUntilAPhysicalEdgeFails() {
        var world = new Terrain(true, false);
        var plan = GatherTreePickupRoute.Plan.find(world, START, GOAL, 1);
        var route = new GatherTreePickupRoute();
        assertTrue(route.install(SCOPE, plan, DROP, 19, 100, 200));
        var cells = plan.cells();
        GridCell turn = new GridCell(2, 2);
        int index = cells.indexOf(turn);
        assertTrue(index > 0);
        assertTrue(Math.hypot(turn.x() + 0.5 - DROP.x(), turn.z() + 0.5 - DROP.z()) < 3.5);
        assertTrue(route.acceptsNavigation(route.commandId(), cells, turn, index));
        assertFalse(route.acceptsNavigation(route.commandId(), List.of(turn, GOAL), turn, index));
        assertFalse(route.acceptsNavigation("stale", cells, turn, index));
        var frozen = route.side.commitment();
        var step = route.side.observe(new Observation(SCOPE, frozen.routeRevision(), frozen.routeSignature(),
            index, turn, 1, 2.5, 2.5, true, true, true, 20, false, 1_100));
        assertFalse(step.recovered());
        assertEquals(7_000, step.collectionDeadlineRemainingMs());
        assertFalse(route.choosing());
        assertTrue(route.matches(SCOPE, DROP));
        assertFalse(route.matches(SCOPE, new OwnedDropTracker.Position(3.5, 1, 0.5)));
        assertFalse(route.matches(new Scope("tree", 1, UUID.randomUUID(), "world", "overworld"), DROP));
        assertFalse(GatherTreePickupRoute.validPath(new Terrain(false, true), START, GOAL, 1, cells));
        assertTrue(route.handOff("blocked", 1_200));
        assertFalse(route.acceptsNavigation(route.commandId(), cells, turn, index));
        assertFalse(route.install(SCOPE, plan, DROP, 19, 100, 1_300));
        assertFalse(route.handOff("blocked", 1_400));
        route.reset();
        var next = new Scope("tree", 2, SCOPE.entityId(), "world", "overworld");
        assertTrue(route.install(next, plan, DROP, 20, 2_000, 2_100));
        assertFalse(route.matches(SCOPE, DROP));
    }
}
