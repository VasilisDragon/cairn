package com.mcbot.fabricclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.vasilisdragon.voxel.ExploreFrontierPlanner.Plan;
import io.github.vasilisdragon.voxel.VoxelCell;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExploreFrontierPolicyTest {
    @Test
    void authorityAndControllerPredicatesStayNarrow() {
        assertTrue(ExploreFrontierPolicy.reasonAllowed("exploration:wood:leg_1:hop_1"));
        assertFalse(ExploreFrontierPolicy.reasonAllowed("gather_tree_search"));
        assertFalse(ExploreFrontierPolicy.reasonAllowed(null));
        assertTrue(ExploreFrontierPolicy.reached(new VoxelCell(1, 64, 2), new VoxelCell(1, 64, 2)));
        assertFalse(ExploreFrontierPolicy.reached(new VoxelCell(1, 64, 1), new VoxelCell(1, 64, 2)));
        assertTrue(ExploreFrontierPolicy.descendingStep(new VoxelCell(1, 64, 1), new VoxelCell(2, 62, 1)));
        assertFalse(ExploreFrontierPolicy.descendingStep(new VoxelCell(1, 64, 1), new VoxelCell(2, 64, 1)));
    }

    @Test
    void controllerStagesBeforeAProgressingDescentSoSafeDropReplansAtTheLip() {
        List<VoxelCell> route = List.of(
            new VoxelCell(0, 64, 0),
            new VoxelCell(1, 64, 0),
            new VoxelCell(2, 64, 0),
            new VoxelCell(3, 61, 0),
            new VoxelCell(4, 61, 0)
        );
        Plan plan = new Plan(
            route.getLast(), route, "reachable_frontier", 17, 5.0D, 1.0D);

        Plan staged = ExploreFrontierPolicy.stageBeforeProgressingDescent(
            plan, 5.5D, 0.5D);

        assertEquals(new VoxelCell(2, 64, 0), staged.frontier());
        assertEquals(route.subList(0, 3), staged.route());
        assertEquals("safe_drop_staging_frontier", staged.reason());
        assertEquals(3.0D, staged.remainingDistance());
    }

    @Test
    void controllerRetainsLateralDescentAndDefersImmediateProgressingDescent() {
        List<VoxelCell> lateralRoute = List.of(
            new VoxelCell(0, 64, 0),
            new VoxelCell(1, 64, 0),
            new VoxelCell(1, 61, 1),
            new VoxelCell(3, 61, 1)
        );
        Plan lateral = new Plan(
            lateralRoute.getLast(), lateralRoute, "reachable_frontier", 12, 5.0D, 2.0D);
        assertEquals(lateral, ExploreFrontierPolicy.stageBeforeProgressingDescent(lateral, 5.5D, 0.5D));

        List<VoxelCell> earlyRoute = List.of(
            new VoxelCell(0, 64, 0),
            new VoxelCell(1, 61, 0),
            new VoxelCell(4, 61, 0)
        );
        Plan early = new Plan(
            earlyRoute.getLast(), earlyRoute, "reachable_frontier", 9, 5.0D, 1.0D);
        assertNull(ExploreFrontierPolicy.stageBeforeProgressingDescent(early, 5.5D, 0.5D));
    }

    @Test
    void controllerPreservesRecoveryOrderCachingAimResetAndEdgeAuthority() {
        String reason = "exploration:wood:leg_1:hop_1";
        VoxelCell start = new VoxelCell(0, 64, 0);
        assertFalse(ExploreFrontierPolicy.shouldAttempt(reason, true, false, false));
        assertFalse(ExploreFrontierPolicy.shouldAttempt(reason, false, true, false));
        assertFalse(ExploreFrontierPolicy.shouldAttempt("gather_tree_search", false, false, false));
        assertTrue(ExploreFrontierPolicy.shouldAttempt(reason, false, false, false));
        assertFalse(ExploreFrontierPolicy.shouldAttempt(reason, false, false, true));
        assertEquals(ExploreFrontierPolicy.attemptKey("one", start), ExploreFrontierPolicy.attemptKey("one", start));
        assertFalse(ExploreFrontierPolicy.attemptKey("one", start)
            .equals(ExploreFrontierPolicy.attemptKey("one", new VoxelCell(1, 64, 0))));
        assertFalse(ExploreFrontierPolicy.routeStale(1_000L, 2_499L));
        assertTrue(ExploreFrontierPolicy.routeStale(1_000L, 2_500L));
        assertTrue(ExploreFrontierPolicy.aimAtFrontier(true, true));
        assertFalse(ExploreFrontierPolicy.aimAtFrontier(false, true));
        assertTrue(ExploreFrontierPolicy.commandChanged("one", "two"));
        assertFalse(ExploreFrontierPolicy.commandChanged("one", "one"));
        assertEquals("_nav3d_descend", ExploreFrontierPolicy.driveSuffix(true, true, false));
        assertEquals("_nav3d", ExploreFrontierPolicy.driveSuffix(true, false, true));
        assertEquals("_nav3d_descend", ExploreFrontierPolicy.driveSuffix(false, false, true));
        assertEquals("_nav3d", ExploreFrontierPolicy.driveSuffix(false, false, false));
    }
}
