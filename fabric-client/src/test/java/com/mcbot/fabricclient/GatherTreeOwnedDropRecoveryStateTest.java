package com.mcbot.fabricclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class GatherTreeOwnedDropRecoveryStateTest {
    private static final GatherTreeOwnedDropRecoveryState.Scope SCOPE =
        new GatherTreeOwnedDropRecoveryState.Scope("gather-1", 7L);
    private static final UUID ENTITY_A = new UUID(0L, 0xa1L);
    private static final UUID ENTITY_B = new UUID(0L, 0xb2L);
    private static final GatherTreeOwnedDropRecoveryState.Position ITEM = position(10.5D, 64.0D, 10.5D);
    private static final GatherTreeOwnedDropRecoveryState.Position NEAR = position(10.0D, 64.0D, 10.0D);
    private static final GatherTreeOwnedDropRecoveryState.Position FAR = position(20.0D, 64.0D, 20.0D);

    @Test
    void sameTickDisappearanceAndInventoryIncrementCompleteCausally() {
        GatherTreeOwnedDropRecoveryState state = begin(1, 1, 19, 100L);

        var result = state.observe(absent(ENTITY_A, NEAR, 20, 150L));

        assertTrue(result.complete());
        assertEquals(1, result.causallyRecoveredUnits());
        assertEquals(1, result.attributedInventoryGain());
        assertEquals(0, result.excessInventoryGain());
        assertEquals(1, result.cumulativeEpisodeInventoryDelta());
    }

    @Test
    void inventoryFirstPacketOrderingPairsWithinFixedGrace() {
        GatherTreeOwnedDropRecoveryState state = begin(1, 1, 19, 100L);

        var inventoryFirst = state.observe(live(ENTITY_A, 1, ITEM, NEAR, 20, 150L));
        assertFalse(inventoryFirst.complete());
        assertEquals(1, inventoryFirst.pendingInventoryUnits());

        var removedSecond = state.observe(absent(ENTITY_A, NEAR, 20, 450L));
        assertTrue(removedSecond.complete(), "the exact 300ms boundary remains admissible");
    }

    @Test
    void removalFirstPacketOrderingPairsWithinFixedGrace() {
        GatherTreeOwnedDropRecoveryState state = begin(1, 1, 19, 100L);

        var removalFirst = state.observe(absent(ENTITY_A, NEAR, 19, 150L));
        assertFalse(removalFirst.complete());
        assertEquals(1, removalFirst.pendingRemovalUnits());

        var inventorySecond = state.observe(absent(ENTITY_A, NEAR, 20, 450L));
        assertTrue(inventorySecond.complete());
    }

    @Test
    void unrelatedGainWhileEntityLivesExpiresAndCannotPairLater() {
        GatherTreeOwnedDropRecoveryState state = begin(1, 1, 19, 100L);

        state.observe(live(ENTITY_A, 1, ITEM, NEAR, 20, 150L));
        var expired = state.observe(live(ENTITY_A, 1, ITEM, NEAR, 20, 451L));
        assertEquals(0, expired.pendingInventoryUnits());
        assertEquals(1, expired.excessInventoryGain());

        var laterDisappearance = state.observe(absent(ENTITY_A, NEAR, 20, 452L));
        assertFalse(laterDisappearance.complete());
        assertEquals(1, laterDisappearance.pendingRemovalUnits());
        assertEquals(0, laterDisappearance.attributedInventoryGain());
    }

    @Test
    void distinctNewEventsCanPairAfterOlderUnmatchedEventsExpire() {
        var gains = begin(1, 2, 19, 100L);
        gains.observe(live(ENTITY_A, 2, ITEM, NEAR, 20, 150L));
        gains.observe(live(ENTITY_A, 2, ITEM, NEAR, 21, 400L));
        var pickup = gains.observe(live(ENTITY_A, 1, ITEM, NEAR, 21, 500L));
        assertTrue(pickup.complete());
        assertEquals(1, pickup.excessInventoryGain());

        var reductions = begin(1, 3, 19, 100L);
        reductions.observe(live(ENTITY_A, 2, ITEM, NEAR, 19, 150L));
        reductions.observe(live(ENTITY_A, 1, ITEM, NEAR, 19, 400L));
        assertTrue(reductions.observe(live(ENTITY_A, 1, ITEM, NEAR, 20, 500L)).complete());
    }

    @Test
    void explicitRekeyNeverTreatsOldIdentityOrPendingGainAsConsumption() {
        GatherTreeOwnedDropRecoveryState state = begin(1, 1, 19, 100L);
        state.observe(live(ENTITY_A, 1, ITEM, NEAR, 20, 150L));

        var rebound = state.rebind(new GatherTreeOwnedDropRecoveryState.Rebind(
            SCOPE, ENTITY_A, ENTITY_B, 1, position(10.75D, 64.0D, 10.5D), 20, 175L));
        assertEquals(GatherTreeOwnedDropRecoveryState.RebindResult.REBOUND, rebound);
        assertEquals(1, state.assessment().excessInventoryGain());
        assertEquals(0, state.assessment().pendingInventoryUnits());

        var removedReplacement = state.observe(absent(ENTITY_B, NEAR, 20, 200L));
        assertFalse(removedReplacement.complete());
        assertEquals(0, removedReplacement.attributedInventoryGain());
        assertEquals(
            GatherTreeOwnedDropRecoveryState.RebindResult.ALREADY_REBOUND,
            state.rebind(new GatherTreeOwnedDropRecoveryState.Rebind(
                SCOPE, ENTITY_B, ENTITY_A, 1, ITEM, 20, 225L))
        );
    }

    @Test
    void sameIdentityMergeGrowthBecomesExactHighWaterAndPartialReductionCanRecover() {
        GatherTreeOwnedDropRecoveryState state = begin(1, 1, 19, 100L);

        var grown = state.observe(live(ENTITY_A, 3, position(10.6D, 64.0D, 10.5D), NEAR, 19, 150L));
        assertEquals(3, grown.entityStackHighWater());
        assertEquals(3, grown.entityStackCount());

        var reduced = state.observe(live(ENTITY_A, 2, position(10.7D, 64.0D, 10.5D), NEAR, 20, 175L));
        assertTrue(reduced.complete());
        assertEquals(1, reduced.causallyRecoveredUnits());
        assertEquals(2, reduced.entityStackCount());
    }

    @Test
    void multiUnitRecoveryAccumulatesOnlyCausallyPairedUnits() {
        GatherTreeOwnedDropRecoveryState state = begin(3, 3, 19, 100L);

        var first = state.observe(live(ENTITY_A, 2, ITEM, NEAR, 20, 150L));
        assertEquals(GatherTreeOwnedDropRecoveryState.Outcome.PARTIAL, first.outcome());
        assertEquals(1, first.causallyRecoveredUnits());
        assertEquals(2, first.remainingUnits());

        var second = state.observe(live(ENTITY_A, 1, ITEM, NEAR, 21, 200L));
        assertEquals(GatherTreeOwnedDropRecoveryState.Outcome.PARTIAL, second.outcome());
        assertEquals(2, second.causallyRecoveredUnits());

        var complete = state.observe(absent(ENTITY_A, NEAR, 25, 250L));
        assertTrue(complete.complete());
        assertEquals(3, complete.attributedInventoryGain());
        assertEquals(3, complete.excessInventoryGain());
        assertEquals(6, complete.totalPositiveInventoryGain());
        assertEquals(6, complete.cumulativeEpisodeInventoryDelta(),
            "the cumulative episode delta remains diagnostic and may exceed attribution");
    }

    @Test
    void disappearanceOutsidePickupEnvelopeNeverCountsEvenIfInventoryGrows() {
        GatherTreeOwnedDropRecoveryState state = begin(1, 1, 19, 100L);

        var far = state.observe(absent(ENTITY_A, FAR, 20, 150L));
        assertFalse(far.complete());
        assertEquals(0, far.pendingRemovalUnits());
        assertEquals(1, far.pendingInventoryUnits());

        var expired = state.observe(absent(ENTITY_A, NEAR, 20, 451L));
        assertFalse(expired.complete());
        assertEquals(1, expired.excessInventoryGain());
        assertEquals(0, expired.attributedInventoryGain());
    }

    @Test
    void unmatchedRemovalExpiresOnNonResettingDeadline() {
        GatherTreeOwnedDropRecoveryState state = begin(1, 1, 19, 100L);
        state.observe(absent(ENTITY_A, NEAR, 19, 150L));

        var stillPendingAtBoundary = state.observe(absent(ENTITY_A, NEAR, 19, 450L));
        assertEquals(1, stillPendingAtBoundary.pendingRemovalUnits());

        var expired = state.observe(absent(ENTITY_A, NEAR, 19, 451L));
        assertEquals(0, expired.pendingRemovalUnits());
        var laterGain = state.observe(absent(ENTITY_A, NEAR, 20, 452L));
        assertFalse(laterGain.complete());
    }

    @Test
    void scopeEntityAndLifecycleChangesClearAllEvidence() {
        GatherTreeOwnedDropRecoveryState state = begin(2, 2, 19, 100L);
        state.observe(live(ENTITY_A, 2, ITEM, NEAR, 20, 150L));

        var changedCommand = state.observe(new GatherTreeOwnedDropRecoveryState.Observation(
            new GatherTreeOwnedDropRecoveryState.Scope("gather-2", 7L),
            ENTITY_A, true, 2, ITEM, NEAR, 20, 175L));
        assertEquals(GatherTreeOwnedDropRecoveryState.Outcome.SCOPE_CHANGED_CLEARED, changedCommand.outcome());
        assertFalse(changedCommand.active());
        assertNull(changedCommand.entityId());
        assertEquals(0, changedCommand.pendingInventoryUnits());

        assertTrue(state.begin(attribution(ENTITY_A, 1, 1, 20, 200L)));
        var changedEntity = state.observe(live(ENTITY_B, 1, ITEM, NEAR, 20, 225L));
        assertEquals(GatherTreeOwnedDropRecoveryState.Outcome.SCOPE_CHANGED_CLEARED, changedEntity.outcome());
        assertFalse(changedEntity.active());

        assertTrue(state.begin(attribution(ENTITY_A, 1, 1, 20, 250L)));
        state.reset();
        assertFalse(state.assessment().active());
        assertEquals(GatherTreeOwnedDropRecoveryState.Outcome.INACTIVE, state.assessment().outcome());
        assertEquals("lifecycle_reset", state.assessment().reason());
    }

    @Test
    void invalidAndBackwardTimestampInputsFailClosedDeterministically() {
        GatherTreeOwnedDropRecoveryState state = new GatherTreeOwnedDropRecoveryState();
        assertFalse(state.begin(new GatherTreeOwnedDropRecoveryState.Attribution(
            SCOPE, ENTITY_A, 65, 65, ITEM, 19, 100L)));
        assertEquals(GatherTreeOwnedDropRecoveryState.Outcome.INVALID_CLEARED, state.assessment().outcome());

        assertTrue(state.begin(attribution(ENTITY_A, 1, 1, 19, 100L)));
        var backwards = state.observe(live(ENTITY_A, 1, ITEM, NEAR, 19, 99L));
        assertEquals(GatherTreeOwnedDropRecoveryState.Outcome.INVALID_CLEARED, backwards.outcome());
        assertFalse(backwards.active());
    }

    private static final GatherTreeDropTracker.Position DROP = new GatherTreeDropTracker.Position(10.5, 64, 10.5);

    private static GatherTreeDropTracker tracker() {
        var tracker = new GatherTreeDropTracker();
        tracker.arm(Map.of(), DROP, 0L);
        tracker.beginAcquisition(50L);
        return tracker;
    }

    private static GatherTreeDropTracker.Observation stack(UUID id, int count) {
        return new GatherTreeDropTracker.Observation(id, count, DROP, true, true);
    }

    @Test
    void trackerBindsCurrentInventoryAndOnlyCreditsTheOriginalUnitAfterAMerge() {
        var tracker = tracker();
        tracker.sample("gather", List.of(), DROP, 19, 60L);
        tracker.sample("gather", List.of(stack(ENTITY_A, 1)), DROP, 20, 100L);
        var grown = tracker.sample("gather", List.of(stack(ENTITY_A, 3)), DROP, 20, 150L);
        assertEquals(3, grown.pickup().trackedStackBefore());
        assertEquals(1, tracker.attributedStackDelta());
        var reduced = tracker.sample("gather", List.of(stack(ENTITY_A, 2)), DROP, 20, 200L);
        assertFalse(reduced.pickup().complete());
        var pickup = tracker.sample("gather", List.of(stack(ENTITY_A, 2)), DROP, 22, 250L).pickup();
        assertTrue(pickup.complete());
        assertEquals(1, pickup.attributedInventoryGain());
        assertEquals(1, pickup.excessInventoryGain());
        assertEquals(2, pickup.trackedStackAfter());
    }

    @Test
    void aNewIdentityCanAlreadyContainOtherLogsOnTheFirstObservation() {
        var tracker = new GatherTreeDropTracker();
        tracker.arm(Map.of(ENTITY_A, 2), DROP, 0L);
        tracker.beginAcquisition(50L);
        var first = tracker.sample("gather", List.of(stack(ENTITY_B, 3)), DROP, 19, 100L);
        assertEquals(3, first.pickup().trackedStackBefore());
        assertEquals(1, first.pickup().attributedUnits());
        var reduced = tracker.sample("gather", List.of(stack(ENTITY_B, 2)), DROP, 20, 150L);
        assertTrue(reduced.pickup().complete());
    }

    @Test
    void oneReductionCannotBeReplayedByLaterUnchangedObservations() {
        var tracker = tracker();
        tracker.sample("gather", List.of(stack(ENTITY_A, 1)), DROP, 19, 100L);
        tracker.sample("gather", List.of(stack(ENTITY_A, 3)), DROP, 19, 125L);
        tracker.sample("gather", List.of(stack(ENTITY_A, 2)), DROP, 19, 150L);
        var late = tracker.sample("gather", List.of(stack(ENTITY_A, 2)), DROP, 20, 451L);
        assertFalse(late.pickup().complete());
        assertEquals(0, late.pickup().pendingRemovalUnits());
    }

    @Test
    void trackerRebindDropsOldEvidenceThenAllowsDelayedPickupOfTheReplacement() {
        var tracker = tracker();
        tracker.sample("gather", List.of(stack(ENTITY_A, 1)), DROP, 19, 100L);
        tracker.sample("gather", List.of(stack(ENTITY_A, 5)), DROP, 20, 150L);
        var rebound = tracker.sample("gather", List.of(stack(ENTITY_B, 2)), DROP, 21, 200L);
        assertTrue(rebound.tracking().reacquiredNow());
        assertEquals(2, rebound.pickup().trackedStackBefore());
        var missing = tracker.sample("gather", List.of(), DROP, 21, 250L);
        assertTrue(missing.awaitingInventory());
        assertFalse(missing.pickup().complete());
        var pickup = tracker.sample("gather", List.of(), DROP, 22, 550L);
        assertTrue(pickup.pickup().complete());
        assertEquals(1, pickup.pickup().attributedInventoryGain());
    }

    @Test
    void lossOfSightAndResetCannotTurnAnUnrelatedGainIntoRecovery() {
        var tracker = tracker();
        tracker.sample("gather", List.of(stack(ENTITY_A, 1)), DROP, 19, 100L);
        assertTrue(tracker.sample("gather", List.of(), DROP, 19, 150L).awaitingInventory());
        var returned = tracker.sample("gather", List.of(stack(ENTITY_A, 1)), DROP, 19, 200L);
        assertFalse(returned.awaitingInventory());
        assertTrue(returned.pickup().active());
        assertFalse(tracker.sample("gather", List.of(stack(ENTITY_A, 1)), DROP, 20, 225L).pickup().complete());
        tracker.arm(Map.of(ENTITY_A, 1), DROP, 250L);
        tracker.beginAcquisition(300L);
        var next = tracker.sample("gather", List.of(stack(ENTITY_A, 2)), DROP, 20, 350L);
        assertEquals(1, next.pickup().attributedUnits());
        assertFalse(tracker.sample("gather", List.of(stack(ENTITY_A, 1)), DROP, 20, 400L).pickup().complete());
        assertTrue(tracker.sample("gather", List.of(stack(ENTITY_A, 1)), DROP, 21, 450L).pickup().complete());
    }

    private static GatherTreeOwnedDropRecoveryState begin(
        int attributedUnits,
        int entityCount,
        int inventoryCount,
        long nowMs
    ) {
        GatherTreeOwnedDropRecoveryState state = new GatherTreeOwnedDropRecoveryState();
        assertTrue(state.begin(attribution(ENTITY_A, attributedUnits, entityCount, inventoryCount, nowMs)));
        return state;
    }

    private static GatherTreeOwnedDropRecoveryState.Attribution attribution(
        UUID entity,
        int attributedUnits,
        int entityCount,
        int inventoryCount,
        long nowMs
    ) {
        return new GatherTreeOwnedDropRecoveryState.Attribution(
            SCOPE, entity, attributedUnits, entityCount, ITEM, inventoryCount, nowMs);
    }

    private static GatherTreeOwnedDropRecoveryState.Observation live(
        UUID entity,
        int count,
        GatherTreeOwnedDropRecoveryState.Position item,
        GatherTreeOwnedDropRecoveryState.Position player,
        int inventory,
        long nowMs
    ) {
        return new GatherTreeOwnedDropRecoveryState.Observation(
            SCOPE, entity, true, count, item, player, inventory, nowMs);
    }

    private static GatherTreeOwnedDropRecoveryState.Observation absent(
        UUID entity,
        GatherTreeOwnedDropRecoveryState.Position player,
        int inventory,
        long nowMs
    ) {
        return new GatherTreeOwnedDropRecoveryState.Observation(
            SCOPE, entity, false, 0, null, player, inventory, nowMs);
    }

    private static GatherTreeOwnedDropRecoveryState.Position position(double x, double y, double z) {
        return new GatherTreeOwnedDropRecoveryState.Position(x, y, z);
    }
}
