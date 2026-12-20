package com.mcbot.fabricclient;

import static com.mcbot.fabricclient.MiningWorkspaceRecoveryFrontierResumePolicy.TYPED_STONE_PICK_COMPLETION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mcbot.fabricclient.MiningWorkspaceRecoveryFrontierResumePolicy.*;
import com.mcbot.fabricclient.MiningWorkspaceRecoveryFrontierResumeState.BeginResult;
import com.mcbot.fabricclient.MiningWorkspaceRecoveryFrontierResumeState.EvidenceResult;
import com.mcbot.fabricclient.MiningWorkspaceTransaction.Workstation;
import com.mcbot.fabricclient.StaircaseDescentPlanner.Direction2d;
import io.github.vasilisdragon.voxel.VoxelCell;
import java.util.List;
import org.junit.jupiter.api.Test;

final class MiningWorkspaceRecoveryFrontierResumeStateTest {
    private static final String RESTOCK = "mission-restock";
    private static final String RETURN = "mission-recovery";
    private static final VoxelCell TABLE_FEET = new VoxelCell(-2, 15, -1);
    private static final VoxelCell FRONTIER = new VoxelCell(-1, 15, -1);
    private static final List<VoxelCell> ROUTE = List.of(TABLE_FEET, FRONTIER);
    private static final Direction2d NORTH = new Direction2d(0, -1, "north");
    private static final Direction2d EAST = new Direction2d(1, 0, "east");
    private static final TableReuseEvidence TABLE = new TableReuseEvidence(RESTOCK, "base", Workstation.TABLE, true);

    private final Object world = new Object();
    private final TransactionIdentity original = identity(world, 1, 1, NORTH);
    private final MiningWorkspaceRecoveryFrontierResumeState state = new MiningWorkspaceRecoveryFrontierResumeState();

    @Test
    void onlyTheExactTableAndTypedCraftForThisCommandCanArmAReturn() {
        assertEquals(BeginResult.STARTED, state.begin(original));
        assertFalse(state.observeFrozenCraftCompletion("mission-other", TYPED_STONE_PICK_COMPLETION).armed());
        assertFalse(state.observeFrozenCraftCompletion(RESTOCK,
            "craft_stone_pickaxe_complete:mining_workspace_local_fallback_required").armed());
        assertTrue(state.assessRecovery(request(original)).neutralFailure());
        assertEquals(EvidenceResult.OBSERVED, state.observeFrozenCraftCompletion(RESTOCK, TYPED_STONE_PICK_COMPLETION).result());

        for (TableReuseEvidence invalid : List.of(
            new TableReuseEvidence(RESTOCK, "base", Workstation.TABLE, false),
            new TableReuseEvidence(RESTOCK, "other", Workstation.TABLE, true),
            new TableReuseEvidence(RESTOCK, "base", Workstation.FURNACE, true),
            new TableReuseEvidence("mission-other", "base", Workstation.TABLE, true)
        )) {
            assertEquals(EvidenceResult.REJECTED, state.observeExactTableReuse(invalid).result());
            assertTrue(state.assessRecovery(request(original)).neutralFailure());
        }
        assertEquals(EvidenceResult.ARMED, state.observeExactTableReuse(TABLE).result());
        assertEquals(EvidenceResult.DUPLICATE, state.observeExactTableReuse(TABLE).result());
        assertTrue(state.assessRecovery(request(original)).resumeRequired());
    }

    @Test
    void aReplacementCannotAdoptReceiptsAndClearingDiscardsAnUnclaimedAdmission() {
        arm();
        Admission admission = state.assessRecovery(request(original));
        var before = state.snapshot();
        for (TransactionIdentity changed : List.of(
            identity(new Object(), 1, 1, NORTH),
            identity(world, 2, 1, NORTH),
            identity(world, 1, 2, NORTH),
            identity(world, 1, 1, EAST)
        )) {
            assertEquals(BeginResult.REJECTED, state.begin(changed));
            assertTrue(state.assessRecovery(request(changed)).neutralFailure());
            assertEquals(before, state.snapshot());
        }
        state.clear();
        assertFalse(state.active());
        assertEquals(BeginResult.STARTED, state.begin(original));
        assertFalse(state.recordResumeStarted(admission));
        assertFalse(state.observeExactTableReuse(TABLE).armed());
    }

    @Test
    void admissionRequiresASeparateRecoveryCommandAnExactLaneAndARouteToTheFrontier() {
        arm();
        for (RecoveryRequest invalid : List.of(
            request(RESTOCK, 11.5, null, -0.5, true, original, ROUTE),
            request(RETURN, 11.5, 15.0, -0.5, true, original, ROUTE),
            request(RETURN, 11.5, null, 0.5, true, original, ROUTE),
            request(RETURN, 10.5, null, -0.5, true, original, ROUTE),
            request(RETURN, Double.NaN, null, -0.5, true, original, ROUTE),
            request(RETURN, 11.5, null, -0.5, false, original, ROUTE),
            request(RETURN, 11.5, null, -0.5, true, original, List.of(TABLE_FEET))
        )) {
            assertTrue(state.assessRecovery(invalid).neutralFailure());
        }
        assertFalse(state.resumeStarted());
        assertEquals(AdmissionStatus.NOT_APPLICABLE, state.assessRecovery(new RecoveryRequest(
            RETURN, "mine_nearby_iron", "mission:MINE_IRON", null, null, null, true, original, ROUTE
        )).status());
    }

    @Test
    void trailRepairRetainsTheOneReturnAndCannotResetItsClockOrRepairAllowance() {
        var trip = new MiningWorkspaceTransaction();
        assertTrue(trip.start("base", RESTOCK, "craft_stone_pickaxe", "mission:MINE_IRON",
            FRONTIER, List.of(FRONTIER, TABLE_FEET), ROUTE, ROUTE.size(), 1, 1, true, 1000));
        trip.markReturned();
        trip.traversal().clear();
        arm();
        RecoveryRequest request = request(RETURN, 11.5, null, -0.5, trip.atWorkspace(), original, trip.resumeRoute());
        Admission admission = state.assessRecovery(request);
        assertTrue(state.recordResumeStarted(admission));
        assertTrue(trip.beginResume(admission.recovery().commandId(), TABLE_FEET, 2000));
        var mode = MiningWorkspaceTraversalController.Mode.RESUME;
        assertTrue(trip.claimRouteSuffixRepair(mode));
        var before = state.snapshot();
        assertFalse(state.rebindAfterVerifiedTrailRepair(identity(world, 1, 3, NORTH)));
        assertFalse(state.rebindAfterVerifiedTrailRepair(identity(world, 1, 2, EAST)));
        assertEquals(before, state.snapshot());

        var prior = trip.traversal().routeSnapshot();
        List<VoxelCell> detour = List.of(TABLE_FEET, new VoxelCell(-2, 15, 0), new VoxelCell(-1, 15, 0), FRONTIER);
        assertTrue(trip.applyCanonicalRepair(mode, prior, 1, 1, ROUTE, detour, 2));
        TransactionIdentity repaired = identity(world, trip.workspaceSessionRevision(), trip.workspaceTrailRevision(), NORTH);
        assertTrue(state.rebindAfterVerifiedTrailRepair(repaired));
        RecoveryRequest updated = request(RETURN, 11.5, null, -0.5, trip.atWorkspace(), repaired, trip.resumeRoute());
        assertEquals(BeginResult.ALREADY_ACTIVE, state.begin(repaired));
        assertEquals(repaired, state.recovery().transaction());
        assertTrue(state.armed());
        assertFalse(state.recordResumeStarted(admission));
        assertTrue(state.assessRecovery(updated).neutralFailure());
        assertFalse(trip.claimRouteSuffixRepair(mode));
        assertEquals(prior.deadlineAtMs(), trip.traversal().routeSnapshot().deadlineAtMs());
        assertEquals(2500, trip.elapsedMs(3500));
        assertTrue(arrive(request, FRONTIER).neutralFailure());
        assertTrue(arrive(updated, FRONTIER).restored());
    }

    @Test
    void arrivalRejectsDriftOrUnsafeFeetAndRestoresTheRotatedCommandOnlyOnce() {
        arm();
        assertTrue(state.recordResumeStarted(state.assessRecovery(request(original))));
        var before = state.snapshot();
        RecoveryRequest live = request(RETURN, 11.5, null, -0.5, false, original, ROUTE);
        assertTrue(arrive(live, TABLE_FEET).neutralFailure());
        assertTrue(arrive(request("mission-other", 11.5, null, -0.5, false, original, ROUTE), FRONTIER).neutralFailure());
        assertTrue(arrive(request(RETURN, 11.6, null, -0.5, false, original, ROUTE), FRONTIER).neutralFailure());
        assertTrue(state.recordFrontierArrival(live, FRONTIER, false, true, true, true).neutralFailure());
        assertTrue(state.recordFrontierArrival(live, FRONTIER, true, false, true, true).neutralFailure());
        assertTrue(state.recordFrontierArrival(live, FRONTIER, true, true, false, true).neutralFailure());
        assertTrue(state.recordFrontierArrival(live, FRONTIER, true, true, true, false).neutralFailure());
        assertEquals(before, state.snapshot());

        Arrival arrival = arrive(live, FRONTIER);
        assertTrue(arrival.restored());
        assertEquals(RETURN, arrival.recovery().commandId());
        assertEquals(new VoxelCell(11, 15, -1), arrival.recovery().targetCell());
        assertEquals(EAST, IronRecoveryResumeHeadingPolicy.select(true, arrival.recovery().heading(), NORTH));
        assertEquals(NORTH, IronRecoveryResumeHeadingPolicy.select(false, arrival.recovery().heading(), NORTH));
        assertTrue(arrive(live, FRONTIER).neutralFailure());
    }

    private void arm() {
        assertEquals(BeginResult.STARTED, state.begin(original));
        assertEquals(EvidenceResult.OBSERVED, state.observeExactTableReuse(TABLE).result());
        assertTrue(state.observeFrozenCraftCompletion(RESTOCK, TYPED_STONE_PICK_COMPLETION).armed());
    }

    private Arrival arrive(RecoveryRequest request, VoxelCell feet) {
        return state.recordFrontierArrival(request, feet, true, true, true, true);
    }

    private static TransactionIdentity identity(Object world, long session, long trail, Direction2d heading) {
        return new TransactionIdentity(RESTOCK, "craft_stone_pickaxe", "mission:MINE_IRON", world,
            "minecraft:overworld", "base", session, trail, 1, "plane", heading, FRONTIER);
    }

    private static RecoveryRequest request(TransactionIdentity identity) {
        return request(RETURN, 11.5, null, -0.5, true, identity, ROUTE);
    }

    private static RecoveryRequest request(
        String id, Double x, Double y, Double z, boolean atWorkspace, TransactionIdentity identity, List<VoxelCell> route
    ) {
        return new RecoveryRequest(id, "mine_nearby_iron", "mission:MINE_IRON_RECOVERY",
            x, y, z, atWorkspace, identity, route);
    }
}
