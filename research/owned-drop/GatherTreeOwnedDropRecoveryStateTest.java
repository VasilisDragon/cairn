package com.mcbot.fabricclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    @Test
    void trackerAdapterPrimesThenBindsExactEntityWithoutUsingCumulativeInventoryAsProof() {
        GatherTreeOwnedDropRecoveryState state = new GatherTreeOwnedDropRecoveryState();
        assertTrue(state.begin("gather-1", 7L, 19));
        GatherTreeDropTracker.Position trackerItem =
            new GatherTreeDropTracker.Position(ITEM.x(), ITEM.y(), ITEM.z());
        GatherTreeDropTracker.Position trackerPlayer =
            new GatherTreeDropTracker.Position(NEAR.x(), NEAR.y(), NEAR.z());
        GatherTreeDropTracker.Observation live = new GatherTreeDropTracker.Observation(
            ENTITY_A, 1, trackerItem, true, true);

        var inventoryFirst = state.observe(
            "gather-1", 7L, ENTITY_A, 1, 1, 19, 20, live, trackerPlayer, 150L);
        assertFalse(inventoryFirst.complete());
        assertTrue(state.hasPendingEvidence());

        var complete = state.observe(
            "gather-1", 7L, ENTITY_A, 1, 1, 19, 20, null, trackerPlayer, 200L);
        assertTrue(complete.complete());
        assertTrue(complete.entityConsumed());
        assertEquals(1, complete.trackedStackBefore());
        assertEquals(-1, complete.trackedStackAfter());
        assertEquals(1, complete.observedInventoryGain());
    }

    @Test
    void preAttributionInventoryGainIsExcessAndCannotCompleteAfterEntityBinding() {
        GatherTreeOwnedDropRecoveryState state = new GatherTreeOwnedDropRecoveryState();
        assertTrue(state.begin("gather-1", 7L, 19));

        var unrelated = state.observeUnattributedInventory("gather-1", 7L, 20, 125L);
        assertFalse(unrelated.complete());
        assertEquals(1, unrelated.excessInventoryGain());
        assertEquals(0, unrelated.pendingInventoryUnits());

        GatherTreeDropTracker.Position trackerItem =
            new GatherTreeDropTracker.Position(ITEM.x(), ITEM.y(), ITEM.z());
        GatherTreeDropTracker.Position trackerPlayer =
            new GatherTreeDropTracker.Position(NEAR.x(), NEAR.y(), NEAR.z());
        GatherTreeDropTracker.Observation live = new GatherTreeDropTracker.Observation(
            ENTITY_A, 1, trackerItem, true, true);
        var bound = state.observe(
            "gather-1", 7L, ENTITY_A, 1, 1, 19, 20, live, trackerPlayer, 150L);
        assertFalse(bound.complete());
        assertEquals(0, bound.pendingInventoryUnits());

        var removed = state.observe(
            "gather-1", 7L, ENTITY_A, 1, 1, 19, 20, null, trackerPlayer, 175L);
        assertFalse(removed.complete());
        assertEquals(1, removed.pendingRemovalUnits());
        assertEquals(0, removed.attributedInventoryGain());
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
