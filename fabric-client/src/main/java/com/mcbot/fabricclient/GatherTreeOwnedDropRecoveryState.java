package com.mcbot.fabricclient;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.UUID;

/**
 * Pure, bounded causal accounting for one attributed gather-tree owned-drop episode.
 *
 * <p>An inventory increase is not ownership proof by itself.  A unit becomes recovered only when
 * a positive inventory transition can be paired with a reduction of the exact tracked entity's
 * stack while the player is inside the pickup envelope.  The two observations may arrive in
 * either packet order, but their original timestamps must remain within the fixed grace window.
 * Cumulative episode inventory is retained for diagnostics only and never participates in the
 * recovery decision.</p>
 */
final class GatherTreeOwnedDropRecoveryState {
    static final long CAUSAL_GRACE_MS = 300L;
    static final double MAX_HORIZONTAL_PICKUP_DISTANCE = 2.0D;
    static final double MAX_VERTICAL_PICKUP_DISTANCE = 2.0D;
    static final int MAX_ATTRIBUTED_UNITS = 64;

    enum Outcome {
        INACTIVE,
        PENDING,
        PARTIAL,
        COMPLETE,
        INVALID_CLEARED,
        SCOPE_CHANGED_CLEARED
    }

    enum RebindResult {
        REBOUND,
        ALREADY_REBOUND,
        INACTIVE,
        INVALID,
        SCOPE_CHANGED_CLEARED,
        STALE_ENTITY_CLEARED
    }

    record Scope(String commandId, long ownedDropEpisode) {
        Scope {
            commandId = normalize(commandId);
        }

        boolean valid() {
            return !commandId.isBlank() && ownedDropEpisode > 0L;
        }
    }

    record Position(double x, double y, double z) {
        boolean valid() {
            return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
        }
    }

    record Attribution(
        Scope scope,
        UUID entityId,
        int attributedUnits,
        int entityStackCount,
        Position entityPosition,
        int inventoryCount,
        long observedAtMs
    ) {
        boolean valid() {
            return scope != null
                && scope.valid()
                && entityId != null
                && attributedUnits > 0
                && attributedUnits <= MAX_ATTRIBUTED_UNITS
                && entityStackCount >= attributedUnits
                && entityStackCount > 0
                && entityPosition != null
                && entityPosition.valid()
                && inventoryCount >= 0
                && observedAtMs >= 0L;
        }
    }

    /**
     * One exact observation of the currently bound entity.
     *
     * <p>{@code entityId} remains populated when {@code entityPresent} is false so absence proves
     * which exact identity was queried.  A different identity is never interpreted as the old
     * entity disappearing; callers must use {@link #rebind(Rebind)} explicitly.</p>
     */
    record Observation(
        Scope scope,
        UUID entityId,
        boolean entityPresent,
        int entityStackCount,
        Position entityPosition,
        Position playerPosition,
        int inventoryCount,
        long observedAtMs
    ) {
        boolean valid() {
            return scope != null
                && scope.valid()
                && entityId != null
                && playerPosition != null
                && playerPosition.valid()
                && inventoryCount >= 0
                && observedAtMs >= 0L
                && (entityPresent
                    ? entityStackCount > 0
                        && entityPosition != null
                        && entityPosition.valid()
                    : entityStackCount == 0
                        && (entityPosition == null || entityPosition.valid()));
        }
    }

    /** Explicit tracker reacquisition.  This is the only operation allowed to change identity. */
    record Rebind(
        Scope scope,
        UUID previousEntityId,
        UUID replacementEntityId,
        int replacementStackCount,
        Position replacementPosition,
        int inventoryCount,
        long observedAtMs
    ) {
        boolean valid() {
            return scope != null
                && scope.valid()
                && previousEntityId != null
                && replacementEntityId != null
                && !previousEntityId.equals(replacementEntityId)
                && replacementStackCount > 0
                && replacementPosition != null
                && replacementPosition.valid()
                && inventoryCount >= 0
                && observedAtMs >= 0L;
        }
    }

    record Assessment(
        Outcome outcome,
        String reason,
        Scope scope,
        UUID entityId,
        boolean rebound,
        boolean entityPresent,
        int entityStackCount,
        int entityStackHighWater,
        Position lastEntityPosition,
        int attributedUnits,
        int causallyRecoveredUnits,
        int remainingUnits,
        int pendingInventoryUnits,
        int pendingRemovalUnits,
        int attributedInventoryGain,
        int excessInventoryGain,
        int totalPositiveInventoryGain,
        int episodeInventoryBaseline,
        int currentInventoryCount,
        int cumulativeEpisodeInventoryDelta,
        long observedAtMs
    ) {
        boolean active() {
            return scope != null && entityId != null;
        }

        boolean complete() {
            return outcome == Outcome.COMPLETE;
        }

        /** Compatibility diagnostics used by the gather-tree event contract. */
        boolean entityConsumed() {
            return active()
                && attributedUnits > 0
                && causallyRecoveredUnits + pendingRemovalUnits >= attributedUnits;
        }

        int trackedStackBefore() {
            return entityStackHighWater;
        }

        int trackedStackAfter() {
            return entityPresent ? entityStackCount : -1;
        }

        int observedInventoryGain() {
            return Math.max(0, cumulativeEpisodeInventoryDelta);
        }
    }

    private static final class PendingEvent {
        private final long observedAtMs;
        private int units;

        private PendingEvent(long observedAtMs, int units) {
            this.observedAtMs = observedAtMs;
            this.units = units;
        }
    }

    private final Deque<PendingEvent> pendingInventory = new ArrayDeque<>();
    private final Deque<PendingEvent> pendingRemoval = new ArrayDeque<>();

    private Scope scope;
    private UUID entityId;
    private boolean rebound;
    private boolean entityPresent;
    private int entityStackCount;
    private int entityStackHighWater;
    private Position lastEntityPosition;
    private int attributedUnits;
    private int causallyRecoveredUnits;
    private int attributedInventoryGain;
    private int excessInventoryGain;
    private int totalPositiveInventoryGain;
    private int episodeInventoryBaseline = -1;
    private int currentInventoryCount = -1;
    private long lastObservedAtMs = -1L;
    private Outcome lastOutcome = Outcome.INACTIVE;
    private String lastReason = "inactive";

    boolean begin(Attribution attribution) {
        clearInternal(Outcome.INACTIVE, "inactive");
        if (attribution == null || !attribution.valid()) {
            lastOutcome = Outcome.INVALID_CLEARED;
            lastReason = "invalid_attribution";
            return false;
        }
        scope = attribution.scope();
        entityId = attribution.entityId();
        entityPresent = true;
        entityStackCount = attribution.entityStackCount();
        entityStackHighWater = entityStackCount;
        lastEntityPosition = attribution.entityPosition();
        attributedUnits = attribution.attributedUnits();
        episodeInventoryBaseline = attribution.inventoryCount();
        currentInventoryCount = attribution.inventoryCount();
        lastObservedAtMs = attribution.observedAtMs();
        lastOutcome = Outcome.PENDING;
        lastReason = "awaiting_causal_pair";
        return true;
    }

    Assessment observe(Observation observation) {
        if (!active()) {
            return assessment();
        }
        if (observation == null || !observation.valid() || observation.observedAtMs() < lastObservedAtMs) {
            clearInternal(Outcome.INVALID_CLEARED, "invalid_observation");
            return assessment();
        }
        if (!scope.equals(observation.scope())) {
            clearInternal(Outcome.SCOPE_CHANGED_CLEARED, "command_or_episode_changed");
            return assessment();
        }
        if (!entityId.equals(observation.entityId())) {
            clearInternal(Outcome.SCOPE_CHANGED_CLEARED, "entity_changed_without_rebind");
            return assessment();
        }
        if (lastOutcome == Outcome.COMPLETE) {
            lastObservedAtMs = observation.observedAtMs();
            return assessment();
        }

        expireUnmatched(observation.observedAtMs());
        observeInventory(observation.inventoryCount(), observation.observedAtMs(), true);
        observeEntity(observation);
        pairPendingEvents();
        expireUnmatched(observation.observedAtMs());
        lastObservedAtMs = observation.observedAtMs();
        updateOutcome();
        return assessment();
    }

    RebindResult rebind(Rebind rebind) {
        if (!active()) {
            return RebindResult.INACTIVE;
        }
        if (rebind == null || !rebind.valid() || rebind.observedAtMs() < lastObservedAtMs) {
            return RebindResult.INVALID;
        }
        if (!scope.equals(rebind.scope())) {
            clearInternal(Outcome.SCOPE_CHANGED_CLEARED, "command_or_episode_changed");
            return RebindResult.SCOPE_CHANGED_CLEARED;
        }
        if (!entityId.equals(rebind.previousEntityId())) {
            clearInternal(Outcome.SCOPE_CHANGED_CLEARED, "stale_rebind_identity");
            return RebindResult.STALE_ENTITY_CLEARED;
        }
        if (rebound) {
            return RebindResult.ALREADY_REBOUND;
        }

        expireUnmatched(rebind.observedAtMs());
        observeInventory(rebind.inventoryCount(), rebind.observedAtMs(), false);
        retirePendingAcrossRebind();
        entityId = rebind.replacementEntityId();
        rebound = true;
        entityPresent = true;
        entityStackCount = rebind.replacementStackCount();
        entityStackHighWater = entityStackCount;
        lastEntityPosition = rebind.replacementPosition();
        lastObservedAtMs = rebind.observedAtMs();
        updateOutcome();
        return RebindResult.REBOUND;
    }

    void reset() {
        clearInternal(Outcome.INACTIVE, "lifecycle_reset");
    }

    boolean active() {
        return scope != null && entityId != null;
    }

    Assessment assessment() {
        int cumulative = episodeInventoryBaseline < 0 || currentInventoryCount < 0
            ? 0
            : currentInventoryCount - episodeInventoryBaseline;
        return new Assessment(
            lastOutcome,
            lastReason,
            scope,
            entityId,
            rebound,
            entityPresent,
            entityStackCount,
            entityStackHighWater,
            lastEntityPosition,
            attributedUnits,
            causallyRecoveredUnits,
            Math.max(0, attributedUnits - causallyRecoveredUnits),
            pendingUnits(pendingInventory),
            pendingUnits(pendingRemoval),
            attributedInventoryGain,
            excessInventoryGain,
            totalPositiveInventoryGain,
            episodeInventoryBaseline,
            currentInventoryCount,
            cumulative,
            lastObservedAtMs
        );
    }

    private void observeInventory(int inventoryCount, long observedAtMs, boolean admitForPairing) {
        int increase = Math.max(0, inventoryCount - currentInventoryCount);
        currentInventoryCount = inventoryCount;
        if (increase <= 0) {
            return;
        }
        totalPositiveInventoryGain += increase;
        if (!admitForPairing) {
            excessInventoryGain += increase;
            return;
        }
        excessInventoryGain += addPending(pendingInventory, observedAtMs, increase);
    }

    private void observeEntity(Observation observation) {
        Position previousPosition = lastEntityPosition;
        int previousCount = entityPresent ? entityStackCount : 0;
        if (!observation.entityPresent()) {
            if (entityPresent && previousCount > 0
                && withinPickupEnvelope(observation.playerPosition(), previousPosition, null)) {
                addPending(pendingRemoval, observation.observedAtMs(), previousCount);
            }
            entityPresent = false;
            entityStackCount = 0;
            return;
        }

        Position currentPosition = observation.entityPosition();
        int currentCount = observation.entityStackCount();
        if (!entityPresent) {
            // A transient absence is not consumption if the exact UUID reappears before pairing.
            pendingRemoval.clear();
        } else if (currentCount < previousCount
            && withinPickupEnvelope(observation.playerPosition(), previousPosition, currentPosition)) {
            addPending(pendingRemoval, observation.observedAtMs(), previousCount - currentCount);
        }
        entityPresent = true;
        entityStackCount = currentCount;
        entityStackHighWater = Math.max(entityStackHighWater, currentCount);
        lastEntityPosition = currentPosition;
    }

    // Keep the newest real changes, bounded by the number of units still attributable.
    // Repeated observations of an unchanged stack never extend a pairing window.
    private int addPending(Deque<PendingEvent> queue, long observedAtMs, int units) {
        int capacity = attributedUnits - causallyRecoveredUnits;
        int admitted = Math.min(capacity, units);
        int displaced = Math.max(0, pendingUnits(queue) + admitted - capacity);
        int remaining = displaced;
        while (remaining > 0) {
            PendingEvent oldest = queue.getFirst();
            int remove = Math.min(remaining, oldest.units);
            oldest.units -= remove;
            remaining -= remove;
            if (oldest.units == 0) queue.removeFirst();
        }
        if (admitted > 0) queue.addLast(new PendingEvent(observedAtMs, admitted));
        return units - admitted + displaced;
    }

    private void pairPendingEvents() {
        while (!pendingInventory.isEmpty()
            && !pendingRemoval.isEmpty()
            && causallyRecoveredUnits < attributedUnits) {
            PendingEvent inventory = pendingInventory.peekFirst();
            PendingEvent removal = pendingRemoval.peekFirst();
            long distance = Math.abs(inventory.observedAtMs - removal.observedAtMs);
            if (distance > CAUSAL_GRACE_MS) {
                if (inventory.observedAtMs < removal.observedAtMs) {
                    excessInventoryGain += inventory.units;
                    pendingInventory.removeFirst();
                } else {
                    pendingRemoval.removeFirst();
                }
                continue;
            }
            int units = Math.min(
                Math.min(inventory.units, removal.units),
                attributedUnits - causallyRecoveredUnits
            );
            causallyRecoveredUnits += units;
            attributedInventoryGain += units;
            inventory.units -= units;
            removal.units -= units;
            if (inventory.units == 0) {
                pendingInventory.removeFirst();
            }
            if (removal.units == 0) {
                pendingRemoval.removeFirst();
            }
        }
        if (causallyRecoveredUnits >= attributedUnits) {
            while (!pendingInventory.isEmpty()) {
                excessInventoryGain += pendingInventory.removeFirst().units;
            }
            pendingRemoval.clear();
        }
    }

    private void expireUnmatched(long nowMs) {
        while (!pendingInventory.isEmpty()
            && nowMs - pendingInventory.peekFirst().observedAtMs > CAUSAL_GRACE_MS) {
            excessInventoryGain += pendingInventory.removeFirst().units;
        }
        while (!pendingRemoval.isEmpty()
            && nowMs - pendingRemoval.peekFirst().observedAtMs > CAUSAL_GRACE_MS) {
            pendingRemoval.removeFirst();
        }
    }

    private void retirePendingAcrossRebind() {
        while (!pendingInventory.isEmpty()) {
            excessInventoryGain += pendingInventory.removeFirst().units;
        }
        pendingRemoval.clear();
    }

    private void updateOutcome() {
        if (causallyRecoveredUnits >= attributedUnits) {
            lastOutcome = Outcome.COMPLETE;
            lastReason = "causal_recovery_complete";
        } else if (causallyRecoveredUnits > 0) {
            lastOutcome = Outcome.PARTIAL;
            lastReason = "causal_recovery_partial";
        } else {
            lastOutcome = Outcome.PENDING;
            lastReason = pendingInventory.isEmpty() && pendingRemoval.isEmpty()
                ? "awaiting_causal_pair"
                : "causal_pair_pending";
        }
    }

    private void clearInternal(Outcome outcome, String reason) {
        pendingInventory.clear();
        pendingRemoval.clear();
        scope = null;
        entityId = null;
        rebound = false;
        entityPresent = false;
        entityStackCount = 0;
        entityStackHighWater = 0;
        lastEntityPosition = null;
        attributedUnits = 0;
        causallyRecoveredUnits = 0;
        attributedInventoryGain = 0;
        excessInventoryGain = 0;
        totalPositiveInventoryGain = 0;
        episodeInventoryBaseline = -1;
        currentInventoryCount = -1;
        lastObservedAtMs = -1L;
        lastOutcome = Objects.requireNonNull(outcome, "outcome");
        lastReason = normalize(reason);
    }

    private static boolean withinPickupEnvelope(
        Position player,
        Position previousItem,
        Position currentItem
    ) {
        return withinPickupEnvelope(player, currentItem)
            || withinPickupEnvelope(player, previousItem);
    }

    private static boolean withinPickupEnvelope(Position player, Position item) {
        if (player == null || item == null || !player.valid() || !item.valid()) {
            return false;
        }
        double dx = player.x() - item.x();
        double dz = player.z() - item.z();
        return dx * dx + dz * dz
                <= MAX_HORIZONTAL_PICKUP_DISTANCE * MAX_HORIZONTAL_PICKUP_DISTANCE
            && Math.abs(player.y() - item.y()) <= MAX_VERTICAL_PICKUP_DISTANCE;
    }

    private static int pendingUnits(Deque<PendingEvent> events) {
        int units = 0;
        for (PendingEvent event : events) {
            units += event.units;
        }
        return units;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}
