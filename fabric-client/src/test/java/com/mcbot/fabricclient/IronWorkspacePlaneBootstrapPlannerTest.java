package com.mcbot.fabricclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.vasilisdragon.voxel.VoxelCell;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class IronWorkspacePlaneBootstrapPlannerTest {
    private static final StaircaseDescentPlanner.Direction2d EAST =
        new StaircaseDescentPlanner.Direction2d(1, 0, "east");
    private static final VoxelCell ORIGIN = new VoxelCell(300, 16, 320);

    @Test
    void selectsOnlyAFixedSpacingThreeOriginAndKeepsTheRequestedHeading() {
        TestPerception perception = new TestPerception();

        IronWorkspacePlaneBootstrapPlanner.Result result =
            IronWorkspacePlaneBootstrapPlanner.plan(request(perception));

        assertTrue(result.selected());
        IronWorkspacePlaneBootstrapPlanner.Plan plan = result.plan();
        assertEquals(new VoxelCell(300, 16, 317), plan.laneOrigin());
        assertEquals(EAST, plan.heading());
        assertEquals(IronProspectAtlas.ConnectorKind.WORKSPACE_EGRESS, plan.connectorKind());
        assertTrue(plan.connectorCellCount() <= 8);
        assertTrue(plan.expandedCells() <= 128);
        assertEquals(12, plan.lane().size());
        assertTrue(plan.laneFreshShellCells() >= 24);
        assertTrue(plan.laneFreshShellPerBreak() >= 2.5D);
        assertTrue(plan.completeRoute().stream().allMatch(cell -> cell.y() == 16));
        assertEquals(plan.completeRoute(), plan.exposureLanePlan().completeRoute());
        assertEquals(6, plan.connectorBreaks());
        assertEquals(24, plan.laneProjectedBreaks());
        assertEquals(74, plan.laneFreshShellCells());
        assertEquals(plan.connectorBreaks() + plan.laneProjectedBreaks(),
            plan.exposureLanePlan().projectedBreaks());
    }

    @Test
    void blockedShiftsPermitATwoTurnEightCellDetourOnlyForWorkspaceEgress() {
        TestPerception perception = blockedShifts();
        perception.excluded.add(new VoxelCell(299, 16, 319));
        List<VoxelCell> detour = List.of(
            new VoxelCell(299, 16, 320),
            new VoxelCell(298, 16, 320),
            new VoxelCell(298, 16, 319),
            new VoxelCell(298, 16, 318),
            new VoxelCell(298, 16, 317),
            new VoxelCell(299, 16, 317),
            new VoxelCell(300, 16, 317)
        );
        for (VoxelCell cell : detour) {
            perception.clear.add(cell);
            perception.clear.add(new VoxelCell(cell.x(), cell.y() + 1, cell.z()));
        }

        IronWorkspacePlaneBootstrapPlanner.Result result =
            IronWorkspacePlaneBootstrapPlanner.plan(request(perception));
        assertTrue(result.selected(), result.reason());
        IronWorkspacePlaneBootstrapPlanner.Plan plan = result.plan();
        assertEquals(detour, plan.connector());
        assertEquals(2, plan.turns());
        assertEquals(8, plan.connectorCellCount());

        IronProspectAtlas atlas = new IronProspectAtlas();
        assertEquals(IronProspectAtlas.PlanRegistrationResult.INVALID_PLAN,
            atlas.registerPlan(plan.laneSignature(), plan.connectorSignature(), plan.connector(), plan.lane()));
        assertEquals(IronProspectAtlas.PlanRegistrationResult.REGISTERED,
            atlas.registerPlan(plan.laneSignature(), plan.connectorSignature(), plan.connectorKind(),
                plan.connector(), plan.lane()));
        assertEquals(plan.connectorKind(), atlas.connectorKind(plan.connectorSignature()));
        assertFalse(IronWorkspacePlaneBootstrapPlanner.plan(
            IronWorkspacePlaneBootstrapPlanner.Request.fromAtlas(
                ORIGIN, EAST, perception, atlas, true, true, false, false, true, false)).selected());
    }

    @Test
    void eightConnectorBreaksAreAllowedButNineAreRejected() {
        TestPerception perception = blockedShifts();
        // Five steps through solid rock. Clearing just the destination feet leaves nine breaks.
        perception.clear.add(new VoxelCell(300, 16, 317));
        assertEquals("no_safe_connector",
            IronWorkspacePlaneBootstrapPlanner.plan(request(perception)).reason());

        perception.clear.add(new VoxelCell(300, 17, 317));
        IronWorkspacePlaneBootstrapPlanner.Plan plan =
            IronWorkspacePlaneBootstrapPlanner.plan(request(perception)).plan();
        assertEquals(8, plan.connectorBreaks());
        assertEquals(32, plan.exposureLanePlan().projectedBreaks());

        // Recheck only the unconsumed portion, including any blocks that reappeared.
        VoxelCell firstBody = plan.connector().getFirst();
        perception.clear.add(firstBody);
        assertEquals(7, IronWorkspacePlaneBootstrapPlanner.projectedConnectorBreaks(
            perception, plan.connector(), 0));
        perception.clear.remove(firstBody);
        assertEquals(8, IronWorkspacePlaneBootstrapPlanner.projectedConnectorBreaks(
            perception, plan.connector(), 0));
        assertEquals(6, IronWorkspacePlaneBootstrapPlanner.projectedConnectorBreaks(
            perception, plan.connector(), 1));
    }

    @Test
    void connectorEdgesUseTheBidirectionalTraversalResolver() {
        TestPerception perception = new TestPerception();
        VoxelCell next = new VoxelCell(300, 16, 319);
        assertTrue(IronWorkspacePlaneBootstrapPlanner.bidirectionallyReversibleLevelEdge(
            perception, ORIGIN, next));

        // The same-level destination has irregular support. The resolver may find a lower cell,
        // but it must not reinterpret that as the frozen level connector edge.
        perception.unstable.add(next);
        assertFalse(IronWorkspacePlaneBootstrapPlanner.bidirectionallyReversibleLevelEdge(
            perception, ORIGIN, next));
    }

    @Test
    void laneMustBeProductiveWithoutConnectorExposure() {
        TestPerception perception = new TestPerception();
        Set<IronProspectAtlas.InspectedCell> bothLaneShells = new HashSet<>();
        for (int side : new int[] {-1, 1}) {
            VoxelCell laneOrigin = new VoxelCell(300, 16, 320 + side * 3);
            bothLaneShells.addAll(IronProspectAtlas.exposureShellForLane(laneOrigin, EAST, 12));
        }

        IronWorkspacePlaneBootstrapPlanner.Result result =
            IronWorkspacePlaneBootstrapPlanner.plan(request(perception, bothLaneShells));

        assertFalse(result.selected());
        assertEquals("no_safe_connector", result.reason());
    }

    @Test
    void directPriorityAndEligibilityFailuresNeverSearch() {
        TestPerception perception = new TestPerception();
        IronWorkspacePlaneBootstrapPlanner.Request base = request(perception);

        assertEquals("visible_iron_priority", IronWorkspacePlaneBootstrapPlanner.plan(
            copy(base, true, false, true, false)).reason());
        assertEquals("connected_vein_priority", IronWorkspacePlaneBootstrapPlanner.plan(
            copy(base, false, true, true, false)).reason());
        assertEquals("ordinary_lane_available", IronWorkspacePlaneBootstrapPlanner.plan(
            copy(base, false, false, false, false)).reason());
        assertEquals("bootstrap_work_already_started", IronWorkspacePlaneBootstrapPlanner.plan(
            copy(base, false, false, true, true)).reason());
        assertEquals(0, IronWorkspacePlaneBootstrapPlanner.plan(
            copy(base, true, false, true, false)).expandedCells());
    }

    @Test
    void unsafeAndExcludedGeometryIsImpassable() {
        TestPerception perception = new TestPerception();
        List<VoxelCell> exits = List.of(
            new VoxelCell(300, 16, 319),
            new VoxelCell(299, 16, 320),
            new VoxelCell(301, 16, 320),
            new VoxelCell(300, 16, 321)
        );
        for (Set<VoxelCell> blockers : List.of(perception.unloaded, perception.liquid,
            perception.hazard, perception.lavaAdjacent, perception.unstable, perception.excluded)) {
            blockers.addAll(exits);
            assertEquals("no_safe_connector",
                IronWorkspacePlaneBootstrapPlanner.plan(request(perception)).reason());
            blockers.clear();
        }
        for (VoxelCell exit : exits) {
            perception.gravity.add(new VoxelCell(exit.x(), exit.y() - 1, exit.z()));
        }
        assertEquals("no_safe_connector",
            IronWorkspacePlaneBootstrapPlanner.plan(request(perception)).reason());
    }

    @Test
    void exactExpansionBudgetFailsClosed() {
        TestPerception perception = new TestPerception();
        for (int budget : new int[] {0, 1}) {
            IronWorkspacePlaneBootstrapPlanner.Result result =
                IronWorkspacePlaneBootstrapPlanner.plan(request(perception), budget);
            assertEquals("expanded_budget", result.reason());
            assertEquals(budget, result.expandedCells());
        }
    }

    private static IronWorkspacePlaneBootstrapPlanner.Request request(TestPerception perception) {
        return request(perception, Set.of());
    }

    private static TestPerception blockedShifts() {
        TestPerception perception = new TestPerception();
        perception.excluded.add(new VoxelCell(300, 16, 319));
        perception.excluded.add(new VoxelCell(300, 16, 321));
        perception.excluded.add(new VoxelCell(300, 16, 323));
        return perception;
    }

    private static IronWorkspacePlaneBootstrapPlanner.Request request(
        TestPerception perception,
        Set<IronProspectAtlas.InspectedCell> inspected
    ) {
        return new IronWorkspacePlaneBootstrapPlanner.Request(
            ORIGIN, EAST, perception, inspected, Set.of(), Set.of(),
            true, true, false, false, true, false, false
        );
    }

    private static IronWorkspacePlaneBootstrapPlanner.Request copy(
        IronWorkspacePlaneBootstrapPlanner.Request request,
        boolean visible,
        boolean connected,
        boolean exhausted,
        boolean workOccurred
    ) {
        return new IronWorkspacePlaneBootstrapPlanner.Request(
            request.origin(), request.heading(), request.perception(), request.inspectedCells(),
            request.completedLanes(), request.completedConnectors(), true, true, visible,
            connected, exhausted, workOccurred, false
        );
    }

    private static final class TestPerception implements IronWorkspacePlaneBootstrapPlanner.Perception {
        private final Set<VoxelCell> clear = new HashSet<>();
        private final Set<VoxelCell> excluded = new HashSet<>();
        private final Set<VoxelCell> unloaded = new HashSet<>();
        private final Set<VoxelCell> liquid = new HashSet<>();
        private final Set<VoxelCell> hazard = new HashSet<>();
        private final Set<VoxelCell> lavaAdjacent = new HashSet<>();
        private final Set<VoxelCell> unstable = new HashSet<>();
        private final Set<VoxelCell> gravity = new HashSet<>();

        TestPerception() {
            clear.add(ORIGIN);
            clear.add(new VoxelCell(ORIGIN.x(), ORIGIN.y() + 1, ORIGIN.z()));
        }

        @Override public boolean isClear(VoxelCell block) { return clear.contains(block); }
        @Override public boolean isProspectable(VoxelCell block) {
            return !excluded.contains(block) && !liquid.contains(block) && !hazard.contains(block);
        }
        @Override public boolean isStableSupport(VoxelCell feet) { return !unstable.contains(feet); }
        @Override public boolean isLiquid(VoxelCell block) { return liquid.contains(block); }
        @Override public boolean isHazard(VoxelCell block) { return hazard.contains(block); }
        @Override public boolean isAdjacentLava(VoxelCell feet) { return lavaAdjacent.contains(feet); }
        @Override public boolean isExcluded(VoxelCell block) { return excluded.contains(block); }
        @Override public boolean isLoaded(VoxelCell block) { return !unloaded.contains(block); }
        @Override public boolean isGravityBlock(VoxelCell block) { return gravity.contains(block); }
    }
}
