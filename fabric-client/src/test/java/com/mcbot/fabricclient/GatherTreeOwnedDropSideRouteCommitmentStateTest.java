package com.mcbot.fabricclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mcbot.fabricclient.GatherTreeOwnedDropSideRouteCommitmentState.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

final class GatherTreeOwnedDropSideRouteCommitmentStateTest {
    private static final Scope SCOPE = scope(1);
    private static final List<GridCell> ROUTE = List.of(new GridCell(0, 0), new GridCell(1, 0), new GridCell(2, 0));

    @Test
    void installFreezesTheRouteAndBindsItToOneDropEpisode() {
        var state = new GatherTreeOwnedDropSideRouteCommitmentState();
        var cells = new ArrayList<>(ROUTE);
        var plan = plan(SCOPE, cells);
        cells.clear();
        assertEquals(InstallResult.INSTALLED, state.install(plan, 0));
        assertEquals(ROUTE, state.commitment().route());
        assertThrows(UnsupportedOperationException.class, () -> state.commitment().route().clear());
        state.observe(step(100, 1, 0.5));
        assertEquals(InstallResult.IDEMPOTENT, state.install(plan(SCOPE, ROUTE), 200));
        assertEquals(1, state.cursorIndex());
        assertEquals(InstallResult.CONFLICT, state.install(plan(scope(2), ROUTE), 200));
    }

    @Test
    void duplicateCellsAndExpiredPlansLeaveTheControllerIdle() {
        var state = new GatherTreeOwnedDropSideRouteCommitmentState();
        var repeated = List.of(ROUTE.getFirst(), ROUTE.getLast(), ROUTE.getFirst());
        assertEquals(InstallResult.INVALID, state.install(plan(SCOPE, repeated), 0));
        assertEquals(InstallResult.INVALID, state.install(plan(SCOPE, ROUTE), 8_000));
        assertEquals(Phase.IDLE, state.phase());
        assertNull(state.commitment());
    }

    @Test
    void groundedCursorCanAdvanceEightCellsButCannotGoBack() {
        var route = IntStream.range(0, 12).mapToObj(x -> new GridCell(x, 0)).toList();
        var state = start(route);
        var advance = state.observe(step(100, 8, 7.5));
        assertTrue(advance.forwardResynchronized());
        assertEquals(8, advance.cursorIndex());
        assertEquals(3, advance.remainingCells());
        assertEquals("route_regression", state.observe(step(200, 7, 7.5)).reason());
        assertEquals("forward_resynchronization_limit", start(route).observe(step(100, 9, 8.5)).reason());
    }

    @Test
    void airborneChangesCannotAdvanceRegressOrDelayAStall() {
        var state = start(ROUTE);
        state.observe(step(100, 1, 0.5));
        var airborne = state.observe(sample(200, 2, 4.5, 65, false, true, true));
        assertEquals(1, airborne.cursorIndex());
        assertFalse(airborne.retirementRequired());
        assertFalse(state.observe(sample(4_099, 0, 4.5, 65, false, true, true)).retirementRequired());
        assertEquals("route_stalled", state.observe(sample(4_100, 2, 4.5, 65, false, true, true)).reason());
        assertEquals("follower_index_out_of_range",
            start(ROUTE).observe(sample(100, 4, 4.5, 65, false, true, true)).reason());
    }

    @Test
    void onlyGroundedProgressOfAtLeastFiveHundredthsRefreshesTheStallClock() {
        var state = start(ROUTE);
        state.observe(step(100, 1, 0.50));
        assertFalse(state.observe(step(200, 1, 0.54)).preciseProgress());
        assertFalse(state.observe(sample(300, 1, 0.60, 65, false, true, true)).preciseProgress());
        assertTrue(state.observe(step(400, 1, 0.56)).preciseProgress());
        assertFalse(state.observe(step(4_399, 1, 0.56)).retirementRequired());
        assertEquals("route_stalled", state.observe(step(4_400, 1, 0.56)).reason());
    }

    @Test
    void finalCellApproachStillCountsAsMotionUntilTheFollowerFinishes() {
        var state = start(ROUTE);
        var approach = state.observe(step(100, 2, 2.20));
        assertEquals(0, approach.endpointStablePolls());
        var closer = state.observe(step(150, 2, 2.38));
        assertTrue(closer.preciseProgress());
        assertEquals(0, closer.endpointStablePolls());

        var first = state.observe(step(200, 3, 2.50));
        assertEquals(2, first.cursorIndex());
        assertEquals(1, first.endpointStablePolls());
        assertEquals(Phase.TRAVERSING, first.phase());
        assertEquals(Phase.ENDPOINT_READY, state.observe(step(250, 3, 2.50)).phase());
        assertFalse(state.endpointConfirmationExpired(549));
        assertTrue(state.endpointConfirmationExpired(550));
    }

    @Test
    void onlyTheEndpointRequiresTwoConsecutiveGroundedDryStablePollsAtStanceHeight() {
        for (var interrupted : List.of(
            sample(150, 3, 2.5, 63, true, true, true),
            sample(150, 3, 2.5, 64, false, true, true),
            sample(150, 3, 2.5, 64, true, false, true),
            sample(150, 3, 2.5, 64, true, true, false)
        )) {
            var state = start(ROUTE);
            assertFalse(state.observe(sample(50, 1, 0.8, 63, true, true, true)).retirementRequired());
            assertEquals(1, state.observe(step(100, 3, 2.5)).endpointStablePolls());
            assertEquals(0, state.observe(interrupted).endpointStablePolls());
            assertEquals(1, state.observe(step(200, 3, 2.5)).endpointStablePolls());
            assertTrue(state.observe(step(250, 3, 2.5)).endpointReached());
        }
        assertEquals("follower_complete_off_endpoint", start(ROUTE).observe(step(100, 3, 1.5)).reason());
    }

    @Test
    void deviationFreezesProgressUntilOneScopedHandoffOrReset() {
        var state = start(ROUTE);
        assertEquals("route_deviation", state.observe(step(100, 1, 3.5)).reason());
        var latched = state.observe(step(200, 2, 1.5));
        assertTrue(latched.retirementRequired());
        assertEquals(0, latched.cursorIndex());
        assertFalse(state.handOff(scope(2), "stale", 200));
        assertTrue(state.handOff(SCOPE, state.retirementReason(), 200));
        assertEquals(Phase.HANDED_OFF, state.phase());
        assertFalse(state.handOff(SCOPE, "duplicate", 250));
        state.resetLifecycle();
        assertNull(state.scope());
        assertEquals(-1, state.cursorIndex());
        assertEquals(InstallResult.INSTALLED, state.install(plan(scope(2), ROUTE), 300));
        assertFalse(state.retirementRequired());
    }

    @Test
    void directApproachRequiresArrivalAndCurrentSafeEvidence() {
        var state = start(ROUTE);
        var safe = new FinalDirectEvidence(SCOPE, true, true, 1.5, true, true, true, true, true, true);
        assertEquals(FinalDirectAdmission.NOT_ENDPOINT_READY, state.finalDirectAdmission(safe));
        state.observe(step(100, 3, 2.5));
        state.observe(step(150, 3, 2.5));
        assertEquals(FinalDirectAdmission.ADMITTED, state.finalDirectAdmission(safe));
        assertEquals(FinalDirectAdmission.TOO_FAR, state.finalDirectAdmission(
            new FinalDirectEvidence(SCOPE, true, true, 1.501, true, true, true, true, true, true)));
        assertEquals(FinalDirectAdmission.STALE_SCOPE, state.finalDirectAdmission(
            new FinalDirectEvidence(scope(2), true, true, 1, true, true, true, true, true, true)));
        assertEquals(FinalDirectAdmission.ENTITY_INVALID, state.finalDirectAdmission(
            new FinalDirectEvidence(SCOPE, true, false, 1, true, true, true, true, true, true)));
        assertEquals(FinalDirectAdmission.VERTICAL_LIMIT, state.finalDirectAdmission(
            new FinalDirectEvidence(SCOPE, true, true, 1, false, true, true, true, true, true)));
        for (var unsafe : List.of(
            new FinalDirectEvidence(SCOPE, true, true, 1, true, false, true, true, true, true),
            new FinalDirectEvidence(SCOPE, true, true, 1, true, true, false, true, true, true),
            new FinalDirectEvidence(SCOPE, true, true, 1, true, true, true, false, true, true),
            new FinalDirectEvidence(SCOPE, true, true, 1, true, true, true, true, false, true),
            new FinalDirectEvidence(SCOPE, true, true, 1, true, true, true, true, true, false)
        )) {
            assertEquals(FinalDirectAdmission.UNSAFE_SEGMENT, state.finalDirectAdmission(unsafe), unsafe::toString);
        }
    }

    @Test
    void staleObservationsCannotCreditAnInventoryGainToAnotherRoute() {
        for (var stale : List.of(
            new Observation(SCOPE, 2, "detour", 0, ROUTE.getFirst(), 64, 0.5, 0.5, true, true, true, 20, true, 200),
            new Observation(SCOPE, 1, "other", 0, ROUTE.getFirst(), 64, 0.5, 0.5, true, true, true, 20, true, 200)
        )) {
            var rejected = start(ROUTE).observe(stale);
            assertEquals(Phase.REJECTED, rejected.phase());
            assertEquals("commitment_identity_changed", rejected.reason());
            assertFalse(rejected.retirementRequired());
        }
        var state = start(ROUTE);
        state.observe(step(200, 1, 0.5));
        assertEquals("invalid_observation", state.observe(step(100, 1, 0.5)).reason());
    }

    @Test
    void attributedGainCanBeatTheDeadlineEvenWhileWaitingForHandoff() {
        var state = start(ROUTE);
        assertTrue(state.observe(step(4_000, 0, 0.5)).retirementRequired());
        var success = state.observe(pickup(SCOPE, 20, true));
        assertEquals(Phase.RECOVERED, success.phase());
        assertEquals(1, success.inventoryDelta());
        assertFalse(success.retirementRequired());
        assertEquals("collection_deadline", start(ROUTE).observe(pickup(SCOPE, 20, false)).reason());
        assertEquals("collection_deadline", start(ROUTE).observe(pickup(SCOPE, 19, true)).reason());
        assertEquals("commitment_identity_changed", start(ROUTE).observe(pickup(scope(2), 20, true)).reason());
    }

    private static Scope scope(long episode) {
        return new Scope("gather", episode, new UUID(0, 1), "test", "overworld");
    }

    private static Commitment plan(Scope scope, List<GridCell> route) {
        return new Commitment(scope, 1, "detour", route, route.getLast(), 64, 19, 0);
    }

    private static GatherTreeOwnedDropSideRouteCommitmentState start(List<GridCell> route) {
        var state = new GatherTreeOwnedDropSideRouteCommitmentState();
        assertEquals(InstallResult.INSTALLED, state.install(plan(SCOPE, route), 0));
        return state;
    }

    private static Observation step(long ms, int cursor, double x) {
        return sample(ms, cursor, x, 64, true, true, true);
    }

    private static Observation sample(long ms, int cursor, double x, int y, boolean grounded, boolean dry, boolean stable) {
        return new Observation(SCOPE, 1, "detour", cursor, new GridCell((int) Math.floor(x), 0), y,
            x, 0.5, grounded, dry, stable, 19, false, ms);
    }

    private static Observation pickup(Scope scope, int inventory, boolean attributed) {
        return new Observation(scope, 1, "detour", 0, ROUTE.getFirst(), 64, 0.5, 0.5,
            true, true, true, inventory, attributed, 8_000);
    }
}
