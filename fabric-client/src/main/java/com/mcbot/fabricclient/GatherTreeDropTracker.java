package com.mcbot.fabricclient;

import java.util.List;
import java.util.UUID;

final class GatherTreeDropTracker extends OwnedDropTracker {
    private final GatherTreeOwnedDropRecoveryState recovery = new GatherTreeOwnedDropRecoveryState();
    private long episode;

    @Override
    int attributableDelta(Observation observation) {
        // One tree target is a single log, even if the first visible stack is already merged.
        return Math.min(1, super.attributableDelta(observation));
    }

    record Sample(Update tracking, GatherTreeOwnedDropRecoveryState.Assessment pickup) {
        boolean awaitingInventory() {
            return !pickup.entityPresent() && pickup.pendingRemovalUnits() > 0;
        }
    }

    // Resolve a possible UUID change before treating a missing stack as a pickup.
    // Each binding starts from the inventory visible at that moment.
    Sample sample(String commandId, List<Observation> drops, Position player, int inventory, long nowMs) {
        UUID previous = entityId();
        // Hold the identity through packet reordering. If it reappears, observeEntity
        // cancels the pending removal. A replacement must go through normal reacquisition.
        if (recovery.active() && drops.stream().noneMatch(d -> previous.equals(d.entityId()) && d.alive())
            && replacement(drops) == null) {
            var missing = recovery.observe(new GatherTreeOwnedDropRecoveryState.Observation(
                new GatherTreeOwnedDropRecoveryState.Scope(commandId, episode),
                previous, false, 0, null, position(player), inventory, nowMs));
            if (missing.complete() || missing.pendingRemovalUnits() > 0) {
                return new Sample(currentUpdate(null, false, false, false), missing);
            }
        }
        Update tracking = update(drops, nowMs);
        Observation item = tracking.observation();
        if (tracking.latchedNow()) episode++;
        var scope = new GatherTreeOwnedDropRecoveryState.Scope(commandId, episode);
        if (tracking.phase() == Phase.REJECTED) {
            recovery.reset();
        } else if (tracking.latchedNow()) {
            recovery.begin(new GatherTreeOwnedDropRecoveryState.Attribution(
                scope, entityId(), attributedStackDelta(), item.stackCount(), position(item.position()), inventory, nowMs));
        } else if (tracking.reacquiredNow()) {
            recovery.rebind(new GatherTreeOwnedDropRecoveryState.Rebind(
                scope, previous, entityId(), item.stackCount(), position(item.position()), inventory, nowMs));
        } else if (item != null && recovery.active()) {
            recovery.observe(new GatherTreeOwnedDropRecoveryState.Observation(
                scope, entityId(), true, item.stackCount(), position(item.position()), position(player), inventory, nowMs));
        }
        return new Sample(tracking, recovery.assessment());
    }

    @Override
    void reset() {
        super.reset();
        recovery.reset();
    }

    private static GatherTreeOwnedDropRecoveryState.Position position(Position value) {
        return new GatherTreeOwnedDropRecoveryState.Position(value.x(), value.y(), value.z());
    }
}
