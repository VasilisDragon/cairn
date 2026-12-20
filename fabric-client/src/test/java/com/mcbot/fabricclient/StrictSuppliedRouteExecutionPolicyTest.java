package com.mcbot.fabricclient;

import static com.mcbot.fabricclient.StrictSuppliedRouteExecutionPolicy.Rejection.*;
import static com.mcbot.fabricclient.StrictSuppliedRouteExecutionPolicy.assess;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

final class StrictSuppliedRouteExecutionPolicyTest {
    private static final String ACTION = "navigate_to_point";
    private static final String REASON = "gather_tree_collect_owned_side";
    private static final int WINDOW = StrictSuppliedRouteExecutionPolicy.FORWARD_RESYNCHRONIZATION_WINDOW;
    private static final List<GridCell> ROUTE = IntStream.range(0, 12)
        .mapToObj(x -> new GridCell(x, 0)).toList();

    @Test
    void onlyOwnedSideNavigationRequiresAnExistingRoute() {
        assertEquals(NONE, assess(ACTION, "gather_tree_collect", null, null));
        assertEquals(NONE, assess("follow_player", REASON, null, null));
        assertEquals(MISSING_SUPPLIED_ROUTE, assess(ACTION, REASON, ROUTE.getFirst(), null));
        assertEquals(MISSING_SUPPLIED_ROUTE, assess(ACTION, REASON, ROUTE.getFirst(), List.of()));
        assertEquals(OFF_ROUTE, assess(ACTION, REASON, null, ROUTE));
        assertEquals(OFF_ROUTE, assess(ACTION, REASON, new GridCell(1, 1), ROUTE));
        assertEquals(NONE, assess(ACTION, REASON, ROUTE.getLast(), ROUTE));
    }

    @Test
    void executionAdmitsOnlyThePredecessorThroughEightCellsAhead() {
        assertEquals(OFF_ROUTE, assess(ACTION, REASON, ROUTE.get(0), ROUTE, 2, WINDOW));
        assertEquals(NONE, assess(ACTION, REASON, ROUTE.get(1), ROUTE, 2, WINDOW));
        assertEquals(NONE, assess(ACTION, REASON, ROUTE.get(2), ROUTE, 2, WINDOW));
        assertEquals(NONE, assess(ACTION, REASON, ROUTE.get(10), ROUTE, 2, WINDOW));
        assertEquals(OFF_ROUTE, assess(ACTION, REASON, ROUTE.get(11), ROUTE, 2, WINDOW));
    }

    @Test
    void arrivalStillTargetsTheCenterIfThePlayerCoastsBetweenPolls() {
        var cells = ROUTE.subList(0, 2);
        var first = PathFollower.follow(cells, 1, PathFollower.Progress.initial(),
            1.49, 0.5, -90.0, 0.45, 0.10, 45.0);
        assertEquals(cells.size(), first.waypointIndex());
        int index = StrictSuppliedRouteExecutionPolicy.followerIndex(cells, first.waypointIndex());
        var next = PathFollower.follow(cells, index, first.progress(), 1.64, 0.5, -90.0, 0.45, 0.10, 45.0);
        assertEquals(1, next.waypointIndex());
    }

    @Test
    void consumingAnIntermediateWaypointKeepsThePhysicalCellAdmissible() {
        var first = PathFollower.follow(ROUTE, 0, PathFollower.Progress.initial(),
            0.90, 0.5, -90.0, 0.45, 0.10, 45.0);
        assertEquals(1, first.waypointIndex());
        assertEquals(NONE, assess(ACTION, REASON, ROUTE.get(0), ROUTE, first.waypointIndex(), WINDOW));

        var next = PathFollower.follow(ROUTE, first.waypointIndex(), first.progress(),
            1.05, 0.5, -90.0, 0.45, 0.10, 45.0);
        assertEquals(2, next.waypointIndex());
        assertEquals(NONE, assess(ACTION, REASON, ROUTE.get(1), ROUTE, next.waypointIndex(), WINDOW));
        assertEquals(OFF_ROUTE, assess(ACTION, REASON, ROUTE.get(0), ROUTE, next.waypointIndex(), WINDOW));
    }
}
