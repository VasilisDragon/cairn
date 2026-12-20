package com.mcbot.fabricclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mcbot.fabricclient.MiningWorkspaceRecoveryFrontierResumePolicy.RecoveryRequest;
import com.mcbot.fabricclient.MiningWorkspaceRecoveryFrontierResumePolicy.TableReuseEvidence;
import com.mcbot.fabricclient.MiningWorkspaceRecoveryFrontierResumePolicy.TransactionIdentity;
import com.mcbot.fabricclient.MiningWorkspaceTraversalController.Observation;
import com.mcbot.fabricclient.MiningWorkspaceTraversalController.Outcome;
import io.github.vasilisdragon.voxel.VoxelCell;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

final class MineNearbyIronExposureIntegrationTest {
    private static final Path CLIENT_SOURCE = Path.of(
        "src", "main", "java", "com", "mcbot", "fabricclient", "McbotFabricClient.java"
    );

    private static VoxelCell cell(int x) {
        return new VoxelCell(x, 14, 0);
    }

    @Test
    void restockReturnsToTheFrontierBeforePlanningTheRotatedLaneWithTheRemainingBudget() {
        var frontier = cell(0);
        var table = new VoxelCell(0, 14, 1);
        var atlas = new IronProspectAtlas();
        int epoch = atlas.beginEpoch();
        atlas.accountCommand(37, 41_000L);
        // The direct west lane was already mined. The table blocks the southern connector.
        assertTrue(atlas.rememberLane(new IronProspectAtlas.LaneSignature(14, 0, 0, -1, 0, 12)));

        var trip = new MiningWorkspaceTransaction();
        String craft = "mission-restock";
        assertTrue(trip.start("base", craft, "craft_stone_pickaxe", "mission:MINE_IRON",
            frontier, List.of(frontier, table), List.of(table, frontier), 2, 1, 1, true, 1000));
        var priorHeading = new StaircaseDescentPlanner.Direction2d(0, -1, "north");
        var identity = new TransactionIdentity(craft, trip.originalAction(), trip.objectiveReason(),
            new Object(), "minecraft:overworld", trip.workspaceId(), trip.workspaceSessionRevision(),
            trip.workspaceTrailRevision(), epoch, "plane", priorHeading, trip.frontier());
        var resume = new MiningWorkspaceRecoveryFrontierResumeState();
        resume.begin(identity);
        var returned = trip.traversal().tick(Observation.centered(table, true, true), table::equals, 1100);
        assertEquals(Outcome.RETURNED, returned.outcome());
        trip.markReturned();
        trip.observeResidentCommand(craft, trip.originalAction(), trip.objectiveReason());
        resume.observeExactTableReuse(new TableReuseEvidence(
            craft, trip.workspaceId(), trip.residentWorkstation(craft), trip.markReused(craft)));
        assertTrue(resume.observeFrozenCraftCompletion(
            craft, MiningWorkspaceRecoveryFrontierResumePolicy.TYPED_STONE_PICK_COMPLETION).armed());

        var request = new RecoveryRequest("mission-recovery", "mine_nearby_iron", "mission:MINE_IRON_RECOVERY",
            -12.0, null, 0.0, trip.atWorkspace(), identity, trip.resumeRoute());
        assertFalse(MiningWorkspaceTransaction.resumeAction(request.action(), request.reason()));
        assertTrue(resume.recordResumeStarted(resume.assessRecovery(request)));
        assertTrue(trip.beginResume(request.commandId(), returned.waypoint(), 1200));
        var live = new RecoveryRequest(request.commandId(), request.action(), request.reason(),
            request.targetX(), request.targetY(), request.targetZ(), trip.atWorkspace(), identity, trip.resumeRoute());
        assertTrue(resume.recordFrontierArrival(live, table, true, true, true, true).neutralFailure());
        var step = trip.traversal().tick(Observation.centered(frontier, true, true), frontier::equals, 1300);
        assertEquals(Outcome.RESUMED, step.outcome());
        var arrival = resume.recordFrontierArrival(live, step.waypoint(), true, true, true, true);
        assertTrue(arrival.restored());

        var command = arrival.recovery();
        var admission = MissionIronProductiveBandRecoveryPolicy.assess(new MissionIronProductiveBandRecoveryPolicy.Request(
            command.action(), command.reason(), command.commandId(), step.waypoint(),
            command.targetX(), command.targetY(), command.targetZ(), true, true, true, true, true,
            atlas.epoch(), atlas.remainingBlocks(), atlas.remainingActiveMs()), command.frontier());
        assertTrue(admission.admitted(), admission.reason());
        assertEquals(epoch, admission.epoch());
        assertEquals(IronProspectAtlas.DEFAULT_BLOCK_LIMIT - 37, admission.remainingBlocks());
        assertEquals(IronProspectAtlas.DEFAULT_TIME_LIMIT_MS - 41_000L, admission.remainingActiveMs());
        var heading = IronRecoveryResumeHeadingPolicy.select(true, admission.heading(), priorHeading);
        var terrain = new MissionIronRecoveryLaneBoundaryPolicyTest.Terrain(frontier, table);
        var lane = IronExposureLanePlanner.planProductiveBandRecovery(
            IronExposureLanePlanner.Request.fromAtlas(admission.feet(), heading, terrain, atlas, false, false));
        assertTrue(lane.selected(), lane.reason());
        assertEquals(command.heading(), lane.plan().heading());
        assertEquals(new VoxelCell(-12, 14, -3), lane.plan().completeRoute().getLast());
    }

    @Test
    void forwardResynchronizationChoosesFurthestReachedCellInsideEightCellWindow() {
        List<VoxelCell> route = List.of(
            cell(0), cell(1), cell(2), cell(3), cell(4), cell(5), cell(6), cell(7), cell(8), cell(9)
        );

        assertEquals(
            9,
            McbotFabricClient.forwardIronExposureRouteIndex(route, 1, cell(9), 8)
        );
    }

    @Test
    void routeCursorNeverRegressesToAnEarlierCell() {
        List<VoxelCell> route = List.of(cell(0), cell(1), cell(2), cell(3), cell(4));

        assertEquals(
            3,
            McbotFabricClient.forwardIronExposureRouteIndex(route, 3, cell(1), 8)
        );
    }

    @Test
    void routeCursorDoesNotResynchronizeBeyondBoundedWindow() {
        List<VoxelCell> route = List.of(
            cell(0), cell(1), cell(2), cell(3), cell(4), cell(5), cell(6), cell(7), cell(8), cell(9), cell(10)
        );

        assertEquals(
            1,
            McbotFabricClient.forwardIronExposureRouteIndex(route, 1, cell(10), 8)
        );
    }

    @Test
    void laneAndConnectorMovementWaitsForWrappedYawAlignment() {
        assertTrue(McbotFabricClient.ironExposureMoveAligned(0.0D, 24.0D));
        assertFalse(McbotFabricClient.ironExposureMoveAligned(0.0D, 24.01D));
        assertTrue(McbotFabricClient.ironExposureMoveAligned(179.0D, -179.0D));
        assertFalse(McbotFabricClient.ironExposureMoveAligned(179.0D, -150.0D));
    }

    @Test
    void missionPlaneUsesExactRecordingAndSuppressesArbitraryLocalRaster() throws IOException {
        String source = Files.readString(CLIENT_SOURCE).replace("\r\n", "\n");

        assertTrue(source.contains("ironProspectAtlas.recordClearedProspectBlock(completedTarget"));
        assertTrue(source.contains("ironProspectAtlas.recordGroundedLaneCell(feet)"));
        assertFalse(source.contains("ironProspectAtlas.recordCorridor("));
        assertTrue(source.contains("if (!missionIronExposurePlaneActive(run, oreKind)) {\n"
            + "                        run.currentTarget = selectVisibleOreProspectTarget"));
    }

    @Test
    void neutralBoundaryPersistsFrozenLaneAndPreservesEpoch() throws IOException {
        String source = Files.readString(CLIENT_SOURCE).replace("\r\n", "\n");

        assertTrue(source.contains("saveIronExposureLaneContinuation(run, false);"));
        assertTrue(source.contains("restoreIronExposureLaneContinuation(run, player, nowMs);"));
        assertTrue(source.contains("ironProspectAtlas.registerPlan("));
        assertTrue(source.contains("|| \"same_plane_continue\".equals(reason)"));
        assertTrue(source.contains("if (!\"same_plane_continue\".equals(reason)\n"
            + "                && !\"tool_reserve_required\".equals(reason)) {\n"
            + "                ironExposureLaneContinuation = null;"));
        assertTrue(source.contains("ironProspectAtlas.resetMission();"));
    }

    @Test
    void unproductiveCommandBoundariesAreClassifiedBeforeLegacyFailureHandoff() throws IOException {
        String source = Files.readString(CLIENT_SOURCE).replace("\r\n", "\n");

        assertFalse(source.contains("canContinueMissionIronExposurePlane("));
        assertTrue(source.contains("assessMissionIronExposureContinuation(client, player, run)"));
        assertTrue(count(source, "rejectIronExposurePlane(run, continuation.reason(), nowMs);") == 2);
        assertTrue(count(source,
            "\"mine_nearby_iron_plane_exhausted:\" + continuation.reason()") == 2);
    }

    @Test
    void productivePlaneRanksLowerVerticalVeinOreBeforeCloserUpperOre() {
        BlockPos lower = new BlockPos(-511, 14, -219);
        BlockPos upper = new BlockPos(-511, 15, -219);

        assertTrue(McbotFabricClient.betterMissionIronPlaneTarget(
            lower, 6.0D, upper, 1.0D, 14));
        assertFalse(McbotFabricClient.betterMissionIronPlaneTarget(
            upper, 1.0D, lower, 6.0D, 14));
        assertTrue(McbotFabricClient.betterMissionIronPlaneTarget(
            new BlockPos(-512, 14, -219), 1.0D, lower, 2.0D, 14));
        assertTrue(McbotFabricClient.betterMissionIronPlaneTarget(
            new BlockPos(-512, 14, -220), 2.0D,
            new BlockPos(-511, 14, -220), 2.0D, 14));
        assertFalse(McbotFabricClient.betterMissionIronPlaneTarget(
            new BlockPos(-511, 12, -219), 0.5D, lower, 6.0D, 14));
        assertFalse(McbotFabricClient.betterMissionIronPlaneTarget(
            new BlockPos(-511, 13, -219), 0.5D,
            new BlockPos(-511, 15, -219), 6.0D, 14));
        assertFalse(McbotFabricClient.betterMissionIronPlaneTarget(
            new BlockPos(-511, 12, -219), 0.5D,
            new BlockPos(-511, 16, -219), 6.0D, 14));
    }

    @Test
    void ownedDropContactUsesExactEntityEnvelopeAndPreciseGazeTarget() throws IOException {
        String source = Files.readString(CLIENT_SOURCE).replace("\r\n", "\n");

        assertTrue(source.contains("player.getBoundingBox().expand(1.0D, 0.5D, 1.0D)"));
        assertTrue(source.contains("pickupEnvelope.intersects(item.getBoundingBox())"));
        assertTrue(source.contains("pickupContactApproachPending()"));
        assertTrue(source.contains("ownedDropPlaneController.pickupContactX()"));
        assertTrue(source.contains("ownedDropPlaneController.pickupContactZ()"));
    }

    @Test
    void planeSpecificOreRankingRequiresFrozenIdentityAndConnectedVeinFiltering() throws IOException {
        String source = Files.readString(CLIENT_SOURCE).replace("\r\n", "\n");

        assertTrue(source.contains("!hasFrozenMissionIronExposurePlane(run)"));
        assertTrue(source.contains("allowedTargets != null && !allowedTargets.contains(candidate)"));
        assertTrue(source.contains(
            "return selectVisibleOreTargetForRun(client, player, run, oreKind, vein);"));
        assertTrue(source.contains("missionIronTargetDropRecoverable(client, player, run, candidate)"));
        assertTrue(source.contains("IronOwnedDropPlaneController.assessRoute("));
        assertTrue(source.contains("isIronOreBlock(state) || isProspectableMiningBlock"));
        assertTrue(source.contains("run.currentTargetIron = headIron;"));
        assertTrue(source.contains("run.currentProspectCell = headIron ? null"));
        assertTrue(source.contains("run.currentTargetIron = feetIron;"));
        assertTrue(source.contains("run.currentProspectCell = feetIron ? null"));
        assertTrue(McbotFabricClient.betterMissionIronPlaneTarget(
            new BlockPos(0, 14, 0), 2.0D,
            new BlockPos(0, 15, 0), 1.0D,
            Integer.MIN_VALUE));
    }

    @Test
    void frozenPlaneIdentitySurvivesCompletedLanesButClearsOnLifecycleReset() throws IOException {
        String source = Files.readString(CLIENT_SOURCE).replace("\r\n", "\n");

        assertTrue(source.contains("freezeIronExposurePlaneIdentity(run, plan.origin(), plan.heading());"));
        assertTrue(source.contains("run.exposurePlaneFeetY != Integer.MIN_VALUE\n"
            + "            && feet.y() != run.exposurePlaneFeetY"));
        assertTrue(source.contains("run.exposurePlaneId = \"\";"));
        assertTrue(source.contains("run.exposurePlaneFeetY = Integer.MIN_VALUE;"));
        assertTrue(source.contains("run.exposurePlaneOrigin = null;"));
        assertTrue(source.contains("run.exposurePlaneRegion = null;"));
        assertTrue(source.contains("run.exposureLastLaneHeading = null;"));
    }

    private static int count(String source, String token) {
        int total = 0;
        int cursor = 0;
        while ((cursor = source.indexOf(token, cursor)) >= 0) {
            total++;
            cursor += token.length();
        }
        return total;
    }
}
