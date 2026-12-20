package com.mcbot.fabricclient;

import com.mcbot.fabricclient.GatherTreeOwnedDropSideRouteCommitmentState.*;
import java.util.List;
import java.util.UUID;

/** Synthetic observations. No client, game clock or item tracker. */
public final class RouteCommitmentDemo {
    private static final Scope SCOPE = new Scope("gather", 1, new UUID(0, 1), "demo", "overworld");
    private static final List<GridCell> ROUTE = List.of(
        new GridCell(0, 0), new GridCell(0, 1), new GridCell(1, 1),
        new GridCell(2, 1), new GridCell(2, 0)
    );
    private static final Commitment PLAN = new Commitment(
        SCOPE, 1, "detour", ROUTE, ROUTE.getLast(), 64, 19, 0
    );

    public static void main(String[] args) {
        earlyPickup();
        invalidatedRoute();
        stalledRoute();
        endpointWait();
        collectionDeadline();
    }

    private static void earlyPickup() {
        var state = start();
        state.observe(sample(500, 2, ROUTE.get(1), 19, false));
        var nearby = new FinalDirectEvidence(SCOPE, true, true, 1.0, true, true, true, true, true, true);
        check(state.finalDirectAdmission(nearby) == FinalDirectAdmission.NOT_ENDPOINT_READY,
            "Proximity alone allowed a shortcut");
        var pickup = state.observe(sample(1_000, 3, ROUTE.get(3), 20, true));
        check(pickup.recovered() && !pickup.endpointReached() && pickup.inventoryDelta() == 1,
            "Missed the tracked pickup on the way");
        System.out.println("Early pickup -> " + pickup.phase() + " before the last cell");
    }

    private static void invalidatedRoute() {
        var state = start();
        var offRoute = new GridCell(0, 2);
        var rejection = StrictSuppliedRouteExecutionPolicy.assess(
            "navigate_to_point", "gather_tree_collect_owned_side", offRoute, ROUTE, 1,
            StrictSuppliedRouteExecutionPolicy.FORWARD_RESYNCHRONIZATION_WINDOW
        );
        check(rejection == StrictSuppliedRouteExecutionPolicy.Rejection.OFF_ROUTE,
            "The navigation check accepted an off-route position");
        var step = state.observe(sample(500, 1, offRoute, 19, false));
        check(step.retirementRequired() && step.reason().equals("route_deviation"),
            "The route remained usable after deviation");
        check(state.handOff(SCOPE, step.reason(), 500), "First handoff failed");
        check(!state.handOff(SCOPE, step.reason(), 550), "Duplicate handoff succeeded");
        System.out.println(rejection.eventCode() + " -> " + state.phase() + " once");
    }

    private static void stalledRoute() {
        var state = start();
        check(!state.observe(sample(3_999, 0, ROUTE.getFirst(), 19, false)).retirementRequired(),
            "Route stalled too early");
        var stall = state.observe(sample(4_000, 0, ROUTE.getFirst(), 19, false));
        check(stall.retirementRequired() && stall.reason().equals("route_stalled"),
            "Stalled route did not request retirement");
        System.out.println(stall.progressAgeMs() + " ms without progress -> " + stall.reason());
    }

    private static void endpointWait() {
        var state = start();
        var approach = state.observe(sample(800, ROUTE.size() - 1, ROUTE.getLast(), 19, false));
        check(approach.endpointStablePolls() == 0, "Counted arrival before the follower finished");
        var first = state.observe(sample(900, ROUTE.size(), ROUTE.getLast(), 19, false));
        check(!first.endpointReached(), "One poll confirmed the endpoint");
        var next = state.observe(sample(1_000, ROUTE.size(), ROUTE.getLast(), 19, false));
        check(next.endpointReached() && !next.recovered(), "Arrival and recovery were conflated");
        check(!state.endpointConfirmationExpired(1_299) && state.endpointConfirmationExpired(1_300),
            "Incorrect confirmation window");
        System.out.println(next.phase() + " -> confirmation expired after 300 ms without pickup");
    }

    private static void collectionDeadline() {
        for (boolean attributed : List.of(false, true)) {
            var state = start();
            state.observe(sample(3_000, 1, ROUTE.get(1), 19, false));
            state.observe(sample(6_000, 2, ROUTE.get(2), 19, false));
            var result = state.observe(sample(8_000, 3, ROUTE.get(3), 20, attributed));
            check(result.phase() == (attributed ? Phase.RECOVERED : Phase.REJECTED),
                "Wrong decision at the collection deadline");
            System.out.println("8 s, 20 logs, attributed=" + attributed + " -> " + result.reason());
        }
    }

    private static GatherTreeOwnedDropSideRouteCommitmentState start() {
        var state = new GatherTreeOwnedDropSideRouteCommitmentState();
        check(state.install(PLAN, 0) == InstallResult.INSTALLED, "Cannot install detour");
        return state;
    }

    private static Observation sample(long ms, int cursor, GridCell feet, int logs, boolean attributed) {
        return new Observation(SCOPE, PLAN.routeRevision(), PLAN.routeSignature(), cursor, feet,
            PLAN.stanceY(), feet.x() + 0.5, feet.z() + 0.5, true, true, true, logs, attributed, ms);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
