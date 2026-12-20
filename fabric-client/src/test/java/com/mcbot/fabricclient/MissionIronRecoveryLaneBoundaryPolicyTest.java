package com.mcbot.fabricclient;

import static com.mcbot.fabricclient.MissionIronRecoveryLaneBoundaryPolicy.assess;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mcbot.fabricclient.MissionIronRecoveryLaneBoundaryPolicy.Outcome;
import com.mcbot.fabricclient.MissionIronRecoveryLaneBoundaryPolicy.Request;
import io.github.vasilisdragon.voxel.VoxelCell;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class MissionIronRecoveryLaneBoundaryPolicyTest {
    private static final VoxelCell ORIGIN = new VoxelCell(0, 16, 0);
    private static final String COMMAND = "mission-recovery";

    @Test
    void aCompletedRecoveryLaneNeedsANewPlanFromItsActualEndpoint() {
        for (boolean shifted : List.of(false, true)) {
            var lane = recoveryLane(shifted);
            assertEquals(shifted ? 3 : 0, lane.connector().size());
            var endpoint = lane.completeRoute().getLast();
            var next = IronExposureLanePlanner.plan(new IronExposureLanePlanner.Request(
                endpoint, lane.heading(), new Terrain(endpoint, null), Set.of(), Set.of(lane.laneSignature()), Set.of()));
            assertTrue(next.selected());
            assertEquals(Outcome.ASSESS_CONTINUATION, assess(arrival(lane, false, null)).outcome());
            assertEquals(Outcome.SAME_PLANE_CONTINUE, assess(arrival(lane, false, next)).outcome());

            var stale = new IronExposureLanePlanner.Result(IronExposureLanePlanner.Action.SELECT_LANE, lane, "selected", 1);
            assertEquals("continuation_frontier_changed", assess(arrival(lane, false, stale)).reason());
        }
    }

    @Test
    void inventoryWinsAtTheEndpointAndAnEmptySearchKeepsItsFailureReason() {
        var lane = recoveryLane(false);
        var closed = new IronExposureLanePlanner.Result(IronExposureLanePlanner.Action.REJECT, null, "origin_unsafe", 0);
        assertEquals(Outcome.INVENTORY_COMPLETE, assess(arrival(lane, true, null)).outcome());
        assertEquals(Outcome.INVENTORY_COMPLETE, assess(arrival(lane, true, closed)).outcome());
        var exhausted = assess(arrival(lane, false, closed));
        assertEquals(Outcome.PLANE_EXHAUSTED, exhausted.outcome());
        assertEquals("origin_unsafe", exhausted.reason());
    }

    @Test
    void neitherAnIncompleteRouteNorAStaleCommandCanClaimInventorySuccess() {
        var lane = recoveryLane(true);
        var arrived = arrival(lane, true, null);
        int end = arrived.reachedRouteIndex();
        for (int cursor : List.of(end - 1, end + 1)) {
            assertEquals(Outcome.REJECT, assess(new Request(
                true, false, true, arrived.admission(), arrived.live(), lane, cursor, true, null)).outcome());
        }
        var beforeArrival = lane.completeRoute().get(end - 2);
        assertEquals("recovery_lane_completion_unverified", assess(new Request(
            true, false, true, arrived.admission(), observation(COMMAND, beforeArrival), lane, end, true, null)).reason());
        assertEquals("command_changed", assess(new Request(
            true, false, true, arrived.admission(), observation("mission-next", arrived.live().feet()),
            lane, end, true, null)).reason());
        assertEquals("command_context_changed", assess(new Request(
            true, false, false, arrived.admission(), arrived.live(), lane, end, true, null)).reason());
        assertEquals(Outcome.ALREADY_HANDLED, assess(new Request(
            true, true, true, arrived.admission(), arrived.live(), lane, end, true, null)).outcome());
    }

    private static IronExposureLanePlanner.Plan recoveryLane(boolean shifted) {
        var direction = new StaircaseDescentPlanner.Direction2d(1, 0, "east");
        var terrain = new Terrain(ORIGIN, shifted ? new VoxelCell(1, 16, 0) : null);
        var result = IronExposureLanePlanner.planProductiveBandRecovery(
            new IronExposureLanePlanner.Request(ORIGIN, direction, terrain, Set.of(), Set.of(), Set.of()));
        assertTrue(result.selected());
        return result.plan();
    }

    private static Request arrival(
        IronExposureLanePlanner.Plan lane, boolean satisfied, IronExposureLanePlanner.Result next
    ) {
        var admission = MissionIronProductiveBandRecoveryPolicy.assess(observation(COMMAND, ORIGIN));
        assertTrue(admission.admitted());
        var route = lane.completeRoute();
        return new Request(true, false, true, admission, observation(COMMAND, route.getLast()),
            lane, route.size(), satisfied, next);
    }

    private static MissionIronProductiveBandRecoveryPolicy.Request observation(String command, VoxelCell feet) {
        return new MissionIronProductiveBandRecoveryPolicy.Request(
            "mine_nearby_iron", "mission:MINE_IRON_RECOVERY", command, feet,
            12.5, null, 0.5, true, true, true, true, true, 1, 300, 700_000L);
    }

    record Terrain(VoxelCell origin, VoxelCell excluded) implements IronExposureLanePlanner.Perception {
        public boolean isClear(VoxelCell cell) {
            return cell.x() == origin.x() && cell.z() == origin.z()
                && (cell.y() == origin.y() || cell.y() == origin.y() + 1);
        }

        public boolean isProspectable(VoxelCell cell) { return !isClear(cell); }
        public boolean isStableSupport(VoxelCell feet) { return true; }
        public boolean isLiquid(VoxelCell cell) { return false; }
        public boolean isHazard(VoxelCell cell) { return false; }
        public boolean isAdjacentLava(VoxelCell feet) { return false; }
        public boolean isExcluded(VoxelCell cell) { return cell.equals(excluded); }
    }
}
