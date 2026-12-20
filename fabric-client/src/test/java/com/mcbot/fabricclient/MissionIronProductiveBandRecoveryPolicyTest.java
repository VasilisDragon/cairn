package com.mcbot.fabricclient;

import static com.mcbot.fabricclient.MissionIronProductiveBandRecoveryPolicy.assess;
import static com.mcbot.fabricclient.MissionIronProductiveBandRecoveryPolicy.revalidationFailure;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mcbot.fabricclient.MissionIronProductiveBandRecoveryPolicy.Request;
import io.github.vasilisdragon.voxel.VoxelCell;
import java.util.List;
import org.junit.jupiter.api.Test;

final class MissionIronProductiveBandRecoveryPolicyTest {
    private static final String ACTION = "mine_nearby_iron";
    private static final String RECOVERY = "mission:MINE_IRON_RECOVERY";
    private static final String COMMAND = "mission-recovery";

    @Test
    void onlyTheRecoveryObjectiveBlocksTheOldDescentAndAdmitsHorizontalMining() {
        assertTrue(DescentExecutor.isForbiddenMissionIronRecoveryDescent(intent("descend_staircase", RECOVERY)));
        assertFalse(DescentExecutor.isForbiddenMissionIronRecoveryDescent(intent("descend_staircase", "mission:DESCEND")));
        assertFalse(DescentExecutor.isForbiddenMissionIronRecoveryDescent(intent(ACTION, RECOVERY)));
        assertFalse(MissionIronProductiveBandRecoveryPolicy.applies("descend_staircase", RECOVERY, COMMAND));
        assertFalse(MissionIronProductiveBandRecoveryPolicy.applies(ACTION, "mission:MINE_IRON", COMMAND));
        assertFalse(MissionIronProductiveBandRecoveryPolicy.applies(ACTION, RECOVERY, "stub-iron"));
        assertTrue(MissionIronProductiveBandRecoveryPolicy.applies(ACTION, RECOVERY, COMMAND));
    }

    @Test
    void eachProductiveLevelAdmitsOnlyHorizontalTargets() {
        for (int y = 13; y <= 16; y++) {
            var decision = assess(target(y, 12.5, null, 0.5));
            assertTrue(decision.admitted());
            assertEquals(y, decision.feet().y());
            assertEquals("east", decision.heading().name());
            assertEquals(384, decision.remainingBlocks());
            assertEquals(900_000L, decision.remainingActiveMs());
        }
        reject(target(12, 12.5, null, 0.5), "outside_productive_band");
        reject(target(17, 12.5, null, 0.5), "outside_productive_band");
        reject(target(14, 12.5, 14.0, 0.5), "target_y_forbidden");
        reject(target(14, 12.5, 12.0, 0.5), "target_y_forbidden");
    }

    @Test
    void aValidHeadingFromTheWrongRestockPositionCannotStartRecovery() {
        var request = target(14, 12.5, null, 0.5);
        assertTrue(assess(request, request.feet()).admitted());
        // The target is east of the current block but north of the saved tunnel end.
        var decision = assess(request, new VoxelCell(12, 14, 12));
        assertFalse(decision.admitted());
        assertEquals("frontier_not_restored", decision.reason());
    }

    @Test
    void targetMustBeExactlyOneLaneAwayInBlockCoordinates() {
        assertEquals("north", assess(target(14, 0.5, null, -11.5)).heading().name());
        assertEquals("west", assess(target(14, -11.5, null, 0.5)).heading().name());
        assertEquals("south", assess(target(14, 0.5, null, 12.5)).heading().name());
        reject(target(14, null, null, 0.5), "missing_horizontal_target");
        reject(target(14, Double.NaN, null, 0.5), "non_finite_horizontal_target");
        reject(target(14, 0.5, null, 0.5), "target_not_cardinal");
        reject(target(14, 12.5, null, -0.5), "target_not_cardinal");
        reject(target(14, 11.5, null, 0.5), "target_distance_mismatch");
        reject(target(14, 13.5, null, 0.5), "target_distance_mismatch");
    }

    @Test
    void stanceMustStaySafeFromAdmissionThroughArrival() {
        var original = assess(target(14, 12.5, null, 0.5));
        var reasons = List.of("not_grounded", "wet_stance", "body_unclear", "unstable_support", "unsafe_stance");
        for (int i = 0; i < reasons.size(); i++) {
            var unsafe = new Request(ACTION, RECOVERY, COMMAND, original.feet(), 12.5, null, 0.5,
                i != 0, i != 1, i != 2, i != 3, i != 4, 1, 384, 900_000L);
            reject(unsafe, reasons.get(i));
            assertEquals(reasons.get(i), revalidationFailure(original, unsafe));
        }
    }

    @Test
    void aRecoveryNeedsTimeAndBlocksLeftInAnExistingEpoch() {
        reject(budget(0, 1, 1), "invalid_epoch");
        reject(budget(1, 0, 1), "epoch_blocks_exhausted");
        reject(budget(1, 385, 1), "epoch_block_budget_increased");
        reject(budget(1, 1, 0), "epoch_time_exhausted");
        reject(budget(1, 1, 900_001), "epoch_time_budget_increased");
    }

    @Test
    void liveChecksPreserveTheOriginalTargetAndRemainingBudget() {
        var frozen = assess(budget(1, 300, 700_000));
        assertEquals("", revalidationFailure(frozen, budget(1, 250, 600_000)));
        assertEquals("plane_changed", revalidationFailure(frozen, target(13, 12.5, null, 0.5)));
        assertEquals("target_changed", revalidationFailure(frozen, target(14, 0.5, null, 12.5)));
        assertEquals("epoch_changed", revalidationFailure(frozen, budget(2, 300, 700_000)));
        assertEquals("epoch_block_budget_increased", revalidationFailure(frozen, budget(1, 301, 700_000)));
        assertEquals("epoch_time_budget_increased", revalidationFailure(frozen, budget(1, 300, 700_001)));
    }

    private static BrainLink.Intent intent(String action, String reason) {
        return new BrainLink.Intent(action, false, false, false, false, false, false,
            null, null, null, null, List.of(), List.of(), null, List.of(), 45_000, reason, COMMAND);
    }

    private static Request target(int y, Double x, Double targetY, Double z) {
        return new Request(ACTION, RECOVERY, COMMAND, new VoxelCell(0, y, 0),
            x, targetY, z, true, true, true, true, true, 1, 384, 900_000L);
    }

    private static Request budget(int epoch, int blocks, long time) {
        return new Request(ACTION, RECOVERY, COMMAND, new VoxelCell(0, 14, 0),
            12.5, null, 0.5, true, true, true, true, true, epoch, blocks, time);
    }

    private static void reject(Request request, String reason) {
        var decision = assess(request);
        assertFalse(decision.admitted());
        assertEquals(reason, decision.reason());
        assertNull(decision.heading());
    }
}
