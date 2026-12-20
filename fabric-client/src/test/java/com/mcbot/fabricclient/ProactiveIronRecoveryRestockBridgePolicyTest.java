package com.mcbot.fabricclient;

import static com.mcbot.fabricclient.ProactiveIronRecoveryRestockBridgePolicy.decide;
import static com.mcbot.fabricclient.ProactiveIronRecoveryRestockBridgePolicy.observePreparation;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mcbot.fabricclient.ProactiveIronRecoveryRestockBridgePolicy.*;
import java.util.List;
import org.junit.jupiter.api.Test;

final class ProactiveIronRecoveryRestockBridgePolicyTest {
    private static final String SOURCE = "mission-mine";
    private static final String IRON = "mission:MINE_IRON";
    private static final String EXHAUSTED = "mine_nearby_iron_plane_exhausted:plane_exhausted";

    @Test
    void onlyPrimaryPlaneExhaustionWithMissingToolsStartsPreparation() {
        assertTrue(decide(new Request(SOURCE, IRON, false, EXHAUSTED, true, true, false, false)).capture());
        assertEquals(Outcome.KEEP_EXISTING,
            decide(new Request(SOURCE, IRON, false, EXHAUSTED, true, true, false, true)).outcome());
        for (Request ignored : List.of(
            new Request(SOURCE, IRON, false, EXHAUSTED, true, true, true, false),
            new Request(SOURCE, IRON, true, EXHAUSTED, true, true, false, false),
            new Request(SOURCE, IRON, false, EXHAUSTED, false, true, false, false),
            new Request(SOURCE, IRON, false, EXHAUSTED, true, false, false, false),
            new Request(SOURCE, IRON, false, "mine_nearby_iron_timeout", true, true, false, false)
        )) {
            assertEquals(Outcome.IGNORE, decide(ignored).outcome());
        }
    }

    @Test
    void onlyTheAdmittedCraftMayReportItsCompletionBetweenCommands() {
        String previousId = "";
        String previousAction = "";
        for (String action : List.of("craft_planks", "craft_sticks", "craft_stone_pickaxe")) {
            String id = "mission-" + action;
            var next = observePreparation(SOURCE, previousId, previousAction, id, action, IRON, null, null, null);
            assertTrue(next.preserve());
            assertTrue(next.admitPreparationCommand());
            var stop = observePreparation(SOURCE, id, action, id, "stop", action + "_complete:inventory_delta",
                null, null, null);
            assertTrue(stop.preserve());
            assertFalse(stop.admitPreparationCommand());
            previousId = id;
            previousAction = action;
        }
        var recovery = observePreparation(SOURCE, previousId, previousAction, "mission-recovery",
            "mine_nearby_iron", "mission:MINE_IRON_RECOVERY", 12.5, null, 0.5);
        assertTrue(recovery.preserve());
        assertFalse(recovery.admitPreparationCommand());
    }

    @Test
    void transientInterruptionsKeepTheBridgeButFailedReplacedOrTargetedCraftsCancelIt() {
        assertEquals(PreparationStatus.IGNORE, observe(null, null, null, null).status());
        assertEquals(PreparationStatus.IGNORE, observe(SOURCE, "stop", "paused", null).status());
        assertTrue(observe("mission-tools", "stop",
            "craft_stone_pickaxe_complete:mining_workspace_local_fallback_required", null).preserve());
        assertTrue(observe("mission-local", "craft_stone_pickaxe", IRON, null).admitPreparationCommand());
        assertEquals(PreparationStatus.CLEAR, observe("mission-other", "stop",
            "craft_stone_pickaxe_complete:inventory_delta", null).status());
        assertEquals(PreparationStatus.CLEAR, observe("mission-tools", "stop",
            "craft_stone_pickaxe_failed:missing_inputs", null).status());
        assertEquals(PreparationStatus.CLEAR, observe("mission-tools", "stop",
            "craft_sticks_complete:inventory_delta", null).status());
        assertEquals(PreparationStatus.CLEAR, observe("mission-tools", "craft_stone_pickaxe", IRON, 12.5).status());
        assertEquals(PreparationStatus.CLEAR, observe("mission-other", "craft_table", IRON, null).status());
    }

    private static PreparationDecision observe(String id, String action, String reason, Double targetX) {
        return observePreparation(SOURCE, "mission-tools", "craft_stone_pickaxe", id, action, reason,
            targetX, null, null);
    }
}
