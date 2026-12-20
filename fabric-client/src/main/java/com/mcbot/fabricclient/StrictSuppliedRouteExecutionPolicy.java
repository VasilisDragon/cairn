package com.mcbot.fabricclient;

import java.util.List;

/**
 * Fail-closed execution policy for navigation commands whose supplied route is their authority.
 *
 * <p>Most navigation intents may discard a stale supplied route and ask the local collection or
 * grid planner for a replacement.  {@code gather_tree_collect_owned_side} is different: its route was
 * admitted together with an owned-drop identity and a replay-protected physical signature.  Once
 * the player is no longer on that exact route, silently computing a different route would bypass
 * the retirement/handoff contract.</p>
 */
final class StrictSuppliedRouteExecutionPolicy {
    static final int FORWARD_RESYNCHRONIZATION_WINDOW = GatherTreeOwnedDropSideRouteCommitmentState.MAX_FORWARD_RESYNC_CELLS;
    enum Rejection {
        NONE(""),
        MISSING_SUPPLIED_ROUTE("missing_supplied_route"),
        OFF_ROUTE("off_route");

        private final String eventCode;

        Rejection(String eventCode) {
            this.eventCode = eventCode;
        }

        String eventCode() {
            return eventCode;
        }
    }

    private StrictSuppliedRouteExecutionPolicy() {
    }

    static boolean applies(String action, String reason) {
        return "navigate_to_point".equals(action) && "gather_tree_collect_owned_side".equals(reason);
    }

    // The follower reports route.size() on arrival. Until the second stable
    // observation, keep aiming at the last cell in case the player coasts past it.
    static int followerIndex(List<GridCell> route, int activeWaypointIndex) {
        return Math.max(0, Math.min(route.size() - 1, activeWaypointIndex));
    }

    static Rejection assess(String action, String reason, GridCell canonicalStart, List<GridCell> route) {
        return assess(action, reason, canonicalStart, route, 0, Integer.MAX_VALUE);
    }

    static Rejection assess(
        String action,
        String reason,
        GridCell canonicalStart,
        List<GridCell> route,
        int activeWaypointIndex,
        int forwardResynchronizationWindow
    ) {
        if (!applies(action, reason)) {
            return Rejection.NONE;
        }
        if (route == null || route.isEmpty()) {
            return Rejection.MISSING_SUPPLIED_ROUTE;
        }
        if (canonicalStart == null) {
            return Rejection.OFF_ROUTE;
        }
        int active = followerIndex(route, activeWaypointIndex);
        int first = Math.max(0, active - 1);
        int last = Math.min(
            route.size() - 1,
            active + Math.max(0, forwardResynchronizationWindow)
        );
        for (int index = first; index <= last; index++) {
            if (canonicalStart.equals(route.get(index))) {
                return Rejection.NONE;
            }
        }
        return Rejection.OFF_ROUTE;
    }
}
