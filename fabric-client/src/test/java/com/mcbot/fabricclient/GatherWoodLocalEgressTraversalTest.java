package com.mcbot.fabricclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.vasilisdragon.voxel.LocalEgressPlanner;
import io.github.vasilisdragon.voxel.VoxelCell;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GatherWoodLocalEgressTraversalTest {
    @Test
    void limitsRecoveryToCp1ConsumersAndBoundedAttempts() {
        assertTrue(GatherWoodLocalEgressTraversal.cp1Consumer("exploration.hop"));
        assertTrue(GatherWoodLocalEgressTraversal.cp1Consumer("gather_tree.break_stance"));
        assertFalse(GatherWoodLocalEgressTraversal.cp1Consumer("mine_nearby_stone"));
        assertTrue(GatherWoodLocalEgressTraversal.canCompute(0));
        assertTrue(GatherWoodLocalEgressTraversal.canCompute(1));
        assertFalse(GatherWoodLocalEgressTraversal.canCompute(2));
        assertFalse(GatherWoodLocalEgressTraversal.movedHorizontally(
            4.0D, -2.0D, 4.0D, -2.0D, 0.04D));
        assertFalse(GatherWoodLocalEgressTraversal.movedHorizontally(
            4.1D, -2.0D, 4.0D, -2.0D, 0.04D));
        assertTrue(GatherWoodLocalEgressTraversal.movedHorizontally(
            4.3D, -2.0D, 4.0D, -2.0D, 0.04D));
        assertTrue(GatherWoodLocalEgressTraversal.canOpenTrigger("gather_tree.local", 3, false));
        assertFalse(GatherWoodLocalEgressTraversal.canOpenTrigger("gather_tree.local", 4, false));
        assertTrue(GatherWoodLocalEgressTraversal.canOpenTrigger("gather_tree.local", 4, true));
        assertFalse(GatherWoodLocalEgressTraversal.shouldStartForTreeSelection(
            "reachable_tree_log", false));
        assertFalse(GatherWoodLocalEgressTraversal.shouldStartForTreeSelection(
            "no_reachable_tree_logs", true));
        assertTrue(GatherWoodLocalEgressTraversal.shouldStartForTreeSelection(
            "no_reachable_tree_logs", false));
        assertFalse(GatherWoodLocalEgressTraversal.shouldStartAtCommandAnchor(
            true, true, false, false, false));
        assertFalse(GatherWoodLocalEgressTraversal.shouldStartAtCommandAnchor(
            true, true, true, false, true));
        assertFalse(GatherWoodLocalEgressTraversal.shouldStartAtCommandAnchor(
            false, true, true, false, false));
        assertFalse(GatherWoodLocalEgressTraversal.shouldStartAtCommandAnchor(
            true, false, true, false, false));
        assertTrue(GatherWoodLocalEgressTraversal.shouldStartAtCommandAnchor(
            true, true, true, false, false));
        assertTrue(GatherWoodLocalEgressTraversal.shouldStartAtCommandAnchor(
            true, true, false, true, false));
        assertFalse(GatherWoodLocalEgressTraversal.shouldStartForSearch(true, false));
        assertFalse(GatherWoodLocalEgressTraversal.shouldStartForSearch(false, true));
        assertTrue(GatherWoodLocalEgressTraversal.shouldStartForSearch(false, false));
    }

    @Test
    void modeTimeoutsStayBounded() {
        assertEquals(3_000L, GatherWoodLocalEgressTraversal.timeoutMs(LocalEgressPlanner.Mode.SETTLE));
        assertEquals(6_000L, GatherWoodLocalEgressTraversal.timeoutMs(LocalEgressPlanner.Mode.STEP));
        assertEquals(8_000L, GatherWoodLocalEgressTraversal.timeoutMs(LocalEgressPlanner.Mode.SWIM));
        assertFalse(GatherWoodLocalEgressTraversal.timedOut(
            LocalEgressPlanner.Mode.STEP, 1_000L, 6_999L));
        assertTrue(GatherWoodLocalEgressTraversal.timedOut(
            LocalEgressPlanner.Mode.STEP, 1_000L, 7_000L));
    }

    @Test
    void normalizationSettleDryAndSwimHaveStrictArrivalSemantics() {
        VoxelCell anchor = new VoxelCell(2, 65, 3);
        assertTrue(GatherWoodLocalEgressTraversal.reached(
            LocalEgressPlanner.Mode.NORMALIZED,
            new VoxelCell(2, 65, 3),
            65.0D,
            true,
            false,
            anchor
        ));
        assertTrue(GatherWoodLocalEgressTraversal.reached(
            LocalEgressPlanner.Mode.SETTLE,
            new VoxelCell(0, 64, 0),
            64.0D,
            true,
            false,
            new VoxelCell(0, 64, 0)
        ));
        assertFalse(GatherWoodLocalEgressTraversal.reached(
            LocalEgressPlanner.Mode.SWIM,
            anchor,
            65.0D,
            true,
            true,
            anchor
        ));
        assertTrue(GatherWoodLocalEgressTraversal.reached(
            LocalEgressPlanner.Mode.STEP,
            anchor,
            65.0D,
            true,
            false,
            anchor
        ));
    }

    @Test
    void waypointsRetainTrueYAndOnlyValidatedDropsReceiveSuffix() {
        List<VoxelCell> path = List.of(
            new VoxelCell(1, 65, 0),
            new VoxelCell(2, 62, 0)
        );
        assertEquals(new VoxelCell(1, 65, 0), GatherWoodLocalEgressTraversal.nextWaypoint(
            path, new VoxelCell(0, 64, 0)));
        assertEquals(new VoxelCell(2, 62, 0), GatherWoodLocalEgressTraversal.nextWaypoint(
            path, new VoxelCell(1, 65, 0)));
        List<VoxelCell> swimPath = List.of(
            new VoxelCell(0, 64, 0),
            new VoxelCell(1, 64, 0),
            new VoxelCell(2, 65, 0)
        );
        assertEquals(new VoxelCell(1, 64, 0), GatherWoodLocalEgressTraversal.nextWaypoint(
            swimPath, new VoxelCell(0, 64, 0)));
        assertEquals(new VoxelCell(2, 65, 0), GatherWoodLocalEgressTraversal.nextWaypoint(
            swimPath, new VoxelCell(1, 65, 0)));
        assertTrue(GatherWoodLocalEgressTraversal.validatedDescent(
            new VoxelCell(1, 65, 0), new VoxelCell(2, 62, 0)));
        assertEquals("_nav3d_descend", GatherWoodLocalEgressTraversal.driveSuffix(true));
        assertEquals("", GatherWoodLocalEgressTraversal.driveSuffix(false));
        assertFalse(GatherWoodLocalEgressTraversal.validatedDescent(
            new VoxelCell(1, 65, 0), new VoxelCell(2, 61, 0)));
    }

    @Test
    void boundedShorePlanUsesUnchangedTraversalArrivalAndTimeoutContracts() {
        var pond = new SurfaceReturnTrailGapPlannerTest.TestWorld(-8, 8, 60, 68, -8, 8);
        pond.floor(-8, 8, -8, 8, 63);
        for (int x = pond.minX(); x <= pond.maxX(); x++) {
            for (int z = pond.minZ(); z <= pond.maxZ(); z++) {
                if (z == 0 && (x == 1 || x == 2)) {
                    pond.support(x, 64, z);
                } else {
                    pond.water(x, 64, z);
                    pond.hazard(x, 64, z);
                }
            }
        }
        VoxelCell start = new VoxelCell(0, 64, 0);
        LocalEgressPlanner.Result result = LocalEgressPlanner.plan(
            pond, start, 64.2D, false, true, null, Set.of());
        assertTrue(result.found(), result.failureReason());
        LocalEgressPlanner.Plan plan = result.plan();
        VoxelCell waypoint = GatherWoodLocalEgressTraversal.nextWaypoint(plan.path(), start);
        assertEquals(plan.anchor(), waypoint);
        assertEquals(new GatherWoodLocalEgressTraversal.Drive(true, true, false),
            GatherWoodLocalEgressTraversal.drive(plan.mode(), true, true, false, start, waypoint));
        assertFalse(GatherWoodLocalEgressTraversal.reached(plan.mode(), waypoint, 65.0D, true, true, waypoint));
        assertFalse(GatherWoodLocalEgressTraversal.reached(plan.mode(), waypoint, 65.0D, false, false, waypoint));
        assertTrue(GatherWoodLocalEgressTraversal.reached(plan.mode(), waypoint, 65.0D, true, false, waypoint));
        assertFalse(GatherWoodLocalEgressTraversal.timedOut(plan.mode(), 1_000L, 8_999L));
        assertTrue(GatherWoodLocalEgressTraversal.timedOut(plan.mode(), 1_000L, 9_000L));
        assertFalse(GatherWoodLocalEgressTraversal.canCompute(2));
    }

    @Test
    void rotatesBeforeMovingAndUsesBoundedStepAndSwimControls() {
        VoxelCell feet = new VoxelCell(0, 64, 0);
        VoxelCell level = new VoxelCell(1, 64, 0);
        VoxelCell up = new VoxelCell(1, 65, 0);
        assertEquals(
            new GatherWoodLocalEgressTraversal.Drive(false, false, false),
            GatherWoodLocalEgressTraversal.drive(
                LocalEgressPlanner.Mode.STEP, false, false, true, feet, level)
        );
        assertEquals(
            new GatherWoodLocalEgressTraversal.Drive(true, true, false),
            GatherWoodLocalEgressTraversal.drive(
                LocalEgressPlanner.Mode.STEP, true, false, true, feet, up)
        );
        assertEquals(
            new GatherWoodLocalEgressTraversal.Drive(true, true, false),
            GatherWoodLocalEgressTraversal.drive(
                LocalEgressPlanner.Mode.SWIM, true, true, false, feet, level)
        );
        assertEquals(
            new GatherWoodLocalEgressTraversal.Drive(true, false, true),
            GatherWoodLocalEgressTraversal.drive(
                LocalEgressPlanner.Mode.SAFE_DROP,
                true,
                false,
                true,
                feet,
                new VoxelCell(1, 61, 0)
            )
        );
    }
}
