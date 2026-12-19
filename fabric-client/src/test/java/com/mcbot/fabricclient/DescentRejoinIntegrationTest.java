package com.mcbot.fabricclient;

import static org.junit.jupiter.api.Assertions.*;
import io.github.vasilisdragon.voxel.VoxelCell;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

class DescentRejoinIntegrationTest {
    private static BrainLink.Intent intent(String action, String command) {
        return new BrainLink.Intent(action, false, false, false, false, false, false,
            null, null, null, null, List.of(), List.of(), null, List.of(), 45000, "mission:DESCEND", command);
    }
    private static DescentExecutor.DescentRun install(DescentExecutor executor) throws Exception {
        var run = new DescentExecutor.DescentRun("held", new BlockPos(0, 64, 0), StaircaseDescentPlanner.north(), 6, 1000, 20);
        run.depthReached = 4;
        run.stepIndex = 5;
        run.reroutes = 2;
        run.rejoinCommandDeadlineMs = 45000;
        Field active = DescentExecutor.class.getDeclaredField("activeRun");
        active.setAccessible(true);
        active.set(executor, run);
        return run;
    }
    @Test void reflexObserverPreservesIdentityProgressDeadlinesAndRecoveryBudgets() throws Exception {
        var executor = new DescentExecutor(null);
        var run = install(executor);
        for (int i = 0; i < 20; i++) executor.preemptForReflex(intent("descend_staircase", "held"), i % 2 == 0 ? "combat" : "survival");
        assertTrue(run.rejoinPreempted);
        assertEquals("held", run.commandId);
        assertEquals(4, run.depthReached);
        assertEquals(5, run.stepIndex);
        assertEquals(2, run.reroutes);
        assertEquals(1000, run.startedAtMs);
        assertEquals(45000, run.rejoinCommandDeadlineMs);
        assertFalse(run.rejoinTraversal.active());
        assertTrue(run.rejoinRoute.isEmpty());
    }
    @Test void unrelatedOrMissingCommandProvenanceDoesNotArmRejoin() throws Exception {
        var executor = new DescentExecutor(null);
        var run = install(executor);
        executor.preemptForReflex(null, "combat");
        executor.preemptForReflex(intent("descend_staircase", "other"), "combat");
        executor.preemptForReflex(intent("mine_nearby_stone", "held"), "combat");
        assertFalse(run.rejoinPreempted);
    }
    @Test void upfrontLongLifetimeRemainsFrozenAcrossReflexesAndReplacementIntentExpiry() throws Exception {
        var executor = new DescentExecutor(null);
        var run = install(executor);
        run.rejoinCommandDeadlineMs = 256000;
        var newerExpiry = new BrainLink.Intent("descend_staircase", false, false, false, false, false, false,
            null, null, null, null, List.of(), List.of(), null, List.of(), 999000, "mission:DESCEND", "held");
        for (int i = 0; i < 100; i++) executor.preemptForReflex(newerExpiry, i % 2 == 0 ? "combat" : "survival");
        assertEquals(256000, run.rejoinCommandDeadlineMs);
        assertEquals(1000, run.startedAtMs);
        assertEquals(4, run.depthReached);
        assertEquals(5, run.stepIndex);
        assertEquals(2, run.reroutes);
        assertEquals(new BlockPos(0, 64, 0), run.currentFeet);
    }
    @Test void upfrontLifetimeDoesNotChangeRejoinExpiryOrRouteTimeoutRules() {
        var ready = new DescentRejoinPolicy.Stance(true, true, true, true, true);
        assertEquals(DescentRejoinPolicy.Admission.READY, DescentRejoinPolicy.admission(ready, 255999, 256000));
        assertEquals(DescentRejoinPolicy.Admission.EXPIRED, DescentRejoinPolicy.admission(ready, 256000, 256000));
        assertEquals(DescentRejoinPolicy.Admission.EXPIRED, DescentRejoinPolicy.admission(ready, 8000, 8000));
        assertEquals(70000, DescentRejoinPolicy.deadline(50000, 256000, 2));
        assertEquals(256000, DescentRejoinPolicy.deadline(250000, 256000, 2));
    }
    @Test void lifetimeFormulaMatchesTheExistingNormalDescentBound() {
        for (int[] sample : List.of(new int[]{70,20,255000}, new int[]{35,19,243000},
            new int[]{24,8,111000}, new int[]{18,2,39000}, new int[]{16,1,27000})) {
            int depth = StaircaseDescentPlanner.boundedDepth(sample[0] - 16, 20);
            assertEquals(sample[1], depth);
            assertEquals(sample[2], McbotFabricClient.DESCENT_BASE_TIMEOUT_MS
                + depth * McbotFabricClient.DESCENT_STEP_TIMEOUT_MS);
        }
    }
    @Test void lifetimeAndStanceTelemetryCannotRenewDeadlinesOrRelaxAdmission() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/mcbot/fabricclient/DescentExecutor.java"));
        assertEquals(1, source.split("activeRun.rejoinCommandDeadlineMs = effective.expiresAtMs\\(\\);", -1).length - 1);
        assertTrue(source.contains("descent.lifetime instanceId={}"));
        assertTrue(source.contains("receivedRemainingMs={} boundedDepth={}"));
        String observation = source.substring(source.indexOf("private void logDescentRejoinStance("),
            source.indexOf("// Descent retry-rotation"));
        for (String field : List.of("grounded={}", "dry={}", "bodyClear={}", "supportStable={}", "hazardFree={}", "commandRemainingMs={}")) {
            assertTrue(observation.contains(field), field);
        }
        for (String mutation : List.of("rejoinCommandDeadlineMs =", "rejoinDeadlineMs =", "currentFeet =",
            "depthReached =", "reroutes =", "setPressed(", "setVelocity(", "setBlockState(", "breakDescentBlock(")) {
            assertFalse(observation.contains(mutation), mutation);
        }
    }
    @Test void interruptionOfActiveTraversalDoesNotRestartItsDeadlineOrCursor() throws Exception {
        var executor = new DescentExecutor(null);
        var run = install(executor);
        run.rejoinRoute = List.of(new VoxelCell(0, 64, 0), new VoxelCell(1, 63, 0));
        assertTrue(run.rejoinTraversal.begin(MiningWorkspaceTraversalController.Mode.RESUME, run.rejoinRoute, run.rejoinRoute.getFirst(), 1500));
        run.rejoinDeadlineMs = 21500;
        run.rejoinStartedAtMs = 1500;
        int cursor = run.rejoinTraversal.waypointIndex();
        executor.preemptForReflex(intent("descend_staircase", "held"), "combat");
        assertEquals(21500, run.rejoinDeadlineMs);
        assertEquals(1500, run.rejoinStartedAtMs);
        assertEquals(cursor, run.rejoinTraversal.waypointIndex());
    }
    @Test void rejoinUsesExistingTraversalWithoutConstructiveWorkOrInputWrites() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/mcbot/fabricclient/DescentExecutor.java"));
        String block = source.substring(source.indexOf("private ControlDecision resolveDescentRejoin("), source.indexOf("private static VoxelCell rejoinCell("));
        for (String forbidden : List.of("setPressed(", "setVelocity(", "setBlockState(", "clickSlot(", "breakDescentBlock(", "placeBlock(", "depthReached =", "reroutes =")) assertFalse(block.contains(forbidden), forbidden);
        assertTrue(block.contains("rejoinTraversal.tick("));
        assertTrue(block.contains("player.getBoundingBox()"));
        assertTrue(block.contains("new DescentRejoinPolicy.Footprint("));
        assertTrue(block.contains("nowMs >= run.rejoinCommandDeadlineMs"));
        assertTrue(block.contains("nowMs >= run.rejoinDeadlineMs"));
        assertTrue(block.contains("DescentRejoinPolicy.sameTrail("));
        assertTrue(block.contains("DescentRejoinPolicy.validRoute("));
        assertTrue(block.contains("run.stage = DescentControlPlanner.Stage.BREAK_SIGHT"));
        assertTrue(block.indexOf("nowMs >= run.rejoinCommandDeadlineMs") < block.indexOf("DescentRejoinPolicy.plan("));
        assertTrue(block.indexOf("rejoinAttempts.claim(run.commandId)") < block.indexOf("DescentRejoinPolicy.plan("));
        assertTrue(block.indexOf("run.rejoinPlayer != player || run.worldIdentity != client.world") < block.indexOf("DescentRejoinPolicy.plan("));
        assertTrue(block.contains("run.rejoinRouteKind = plan.routeKind()"));
    }
    @Test void repeatedReflexInterruptionsPreserveAdjacentReturnStateAndBudgets() throws Exception {
        var executor = new DescentExecutor(null);
        var run = install(executor);
        run.rejoinRoute = List.of(new VoxelCell(0,64,1),new VoxelCell(0,64,0));
        run.rejoinRouteKind = "adjacent_return";
        run.rejoinTrail = new DescentRejoinPolicy.Trail(true,true,7,9,List.of(new VoxelCell(0,64,0)));
        run.rejoinStartedAtMs = 1500;
        run.rejoinDeadlineMs = 21500;
        assertTrue(run.rejoinTraversal.begin(MiningWorkspaceTraversalController.Mode.RESUME,run.rejoinRoute,run.rejoinRoute.getFirst(),1500));
        var route = run.rejoinRoute; var trail = run.rejoinTrail; var accepted = run.currentFeet;
        var reached = List.copyOf(run.reachedFeet);
        int cursor = run.rejoinTraversal.waypointIndex();
        for(int i=0;i<100;i++) executor.preemptForReflex(intent("descend_staircase","held"),i%2==0?"combat":"survival");
        assertSame(route,run.rejoinRoute); assertSame(trail,run.rejoinTrail);
        assertEquals("adjacent_return",run.rejoinRouteKind);
        assertEquals(accepted,run.currentFeet); assertEquals(reached,run.reachedFeet);
        assertEquals(4,run.depthReached); assertEquals(5,run.stepIndex); assertEquals(2,run.reroutes);
        assertEquals(45000,run.rejoinCommandDeadlineMs); assertEquals(1500,run.rejoinStartedAtMs);
        assertEquals(21500,run.rejoinDeadlineMs); assertEquals(cursor,run.rejoinTraversal.waypointIndex());
    }
    @Test void shellReflexesNotifyBeforeControlReturnsAndRouteViewIsReadOnly() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/mcbot/fabricclient/McbotFabricClient.java"));
        assertTrue(source.contains("descentExecutor.preemptForReflex(effective, \"combat\")"));
        assertTrue(source.contains("descentExecutor.preemptForReflex(effective, \"survival\")"));
        String trail = source.substring(source.indexOf("public DescentRejoinPolicy.Trail descentRejoinTrail()"), source.indexOf("static boolean canonicalTrailContainsSupport("));
        assertFalse(trail.contains("restoreVerifiedPrefix"));
        assertFalse(trail.contains("appendObserved"));
        assertTrue(trail.contains("List.copyOf(surfaceReturnTrailStore.trail())"));
    }
}
