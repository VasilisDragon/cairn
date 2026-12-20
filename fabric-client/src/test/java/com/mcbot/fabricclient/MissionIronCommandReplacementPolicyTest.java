package com.mcbot.fabricclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

final class MissionIronCommandReplacementPolicyTest {
    @Test
    void restockAndResumeChargeOnlyTheTwoMiningIntervals() {
        IronProspectAtlas atlas = new IronProspectAtlas(64, 8, 384, 900_000L);
        int epoch = atlas.beginEpoch();
        // Returning to an earlier command ID can start another interval of work.
        var before = replace("mission-iron", "mission-restock", false, true, 37, 41_000L);
        var after = replace("mission-iron", "mission-recovery", false, true, 11, 9_000L);
        for (var decision : List.of(before, after)) {
            assertTrue(decision.transition());
            assertTrue(decision.account());
            atlas.accountCommand(decision.prospectBlocks(), decision.activeMs());
        }
        assertEquals(epoch, atlas.epoch());
        assertEquals(336, atlas.remainingBlocks());
        assertEquals(850_000L, atlas.remainingActiveMs());
    }

    @Test
    void temporaryExpiryAndTheSameCommandDoNotReplaceTheCurrentRun() {
        assertFalse(replace("mission-iron", "  ", false, true, 8, 9_000L).transition());
        assertFalse(replace("mission-iron", "mission-iron", false, true, 8, 9_000L).transition());
        assertFalse(replace("stub-iron", "mission-iron", false, true, 8, 9_000L).transition());
    }

    @Test
    void replacementStillStopsAnInactiveEmptyOrAlreadyChargedRun() {
        for (var decision : List.of(
            replace("mission-iron", "operator-stop", false, false, 31, 70_000L),
            replace("mission-iron", "mission-recovery", false, true, 0, 0L),
            replace("mission-iron", "mission-recovery", true, true, 31, 70_000L)
        )) {
            assertTrue(decision.transition());
            assertFalse(decision.account());
        }
    }

    @Test
    void rejectedRecoveryAccountsForMovementOnlyOnceInItsOriginalEpoch() {
        assertTrue(rejected(true, true, true, 7, false, 0, 12_000L).account());
        assertTrue(rejected(true, true, true, 7, false, 3, 0L).account());
        assertFalse(rejected(true, true, true, 7, true, 3, 12_000L).account());
        assertFalse(rejected(true, true, false, 7, false, 3, 12_000L).account());
        assertFalse(rejected(true, true, true, 8, false, 3, 12_000L).account());
        assertFalse(rejected(true, true, true, 7, false, 0, 0L).account());
        assertFalse(rejected(false, false, true, 7, false, 0, 1L).account());
        assertFalse(rejected(true, false, true, 7, false, 0, 1L).account());
    }

    private static MissionIronCommandReplacementPolicy.Decision replace(
        String active, String next, boolean accounted, boolean epochActive, int blocks, long activeMs
    ) {
        return MissionIronCommandReplacementPolicy.assess(
            new MissionIronCommandReplacementPolicy.Request(active, next, accounted, epochActive, blocks, activeMs)
        );
    }

    private static MissionIronRecoveryRejectionAccountingPolicy.Decision rejected(
        boolean admitted, boolean started, boolean active, int epoch, boolean accounted, int blocks, long activeMs
    ) {
        return MissionIronRecoveryRejectionAccountingPolicy.assess(
            new MissionIronRecoveryRejectionAccountingPolicy.Request(
                admitted, started, active, 7, epoch, accounted, blocks, activeMs
            )
        );
    }
}
