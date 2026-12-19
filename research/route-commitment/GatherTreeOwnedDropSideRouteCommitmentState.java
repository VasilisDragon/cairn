package com.mcbot.fabricclient;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Pure episode-local authority for one attributed gather-tree owned-drop side route.
 *
 * <p>The commitment deliberately binds to {@code ownedDropEpisode}, not the break-stance
 * selection episode. A break-stance episode may be reset before the resulting item is attributed,
 * while the owned-drop episode remains the causal lifetime of collection.</p>
 */
final class GatherTreeOwnedDropSideRouteCommitmentState {
    static final long ROUTE_STALL_MS = 4_000L;
    static final long COLLECTION_DEADLINE_MS = 8_000L;
    // Preserve the recorded pickup grace period in this JDK-only experiment.
    static final long ENDPOINT_CONFIRMATION_MS = 300L;
    static final int MAX_FORWARD_RESYNC_CELLS = 8;
    static final int REQUIRED_ENDPOINT_POLLS = 2;
    static final double PRECISE_PROGRESS_BLOCKS = 0.05D;
    static final double MAX_FINAL_DIRECT_HORIZONTAL_DISTANCE = 1.5D;

    enum Phase {
        IDLE,
        TRAVERSING,
        ENDPOINT_READY,
        RECOVERED,
        HANDED_OFF,
        REJECTED
    }

    enum InstallResult {
        INSTALLED,
        IDEMPOTENT,
        CONFLICT,
        INVALID
    }

    enum FinalDirectAdmission {
        ADMITTED,
        NOT_ENDPOINT_READY,
        STALE_SCOPE,
        ENTITY_INVALID,
        TOO_FAR,
        VERTICAL_LIMIT,
        UNSAFE_SEGMENT,
        INVALID
    }

    record Scope(
        String commandId,
        long ownedDropEpisode,
        UUID entityId,
        String worldIdentity,
        String dimensionIdentity
    ) {
        Scope {
            commandId = normalize(commandId);
            worldIdentity = normalize(worldIdentity);
            dimensionIdentity = normalize(dimensionIdentity);
        }

        boolean valid() {
            return !commandId.isBlank()
                && ownedDropEpisode > 0L
                && entityId != null
                && !worldIdentity.isBlank()
                && !dimensionIdentity.isBlank();
        }
    }

    record Commitment(
        Scope scope,
        long routeRevision,
        String routeSignature,
        List<GridCell> route,
        GridCell pickupCandidate,
        int stanceY,
        int inventoryBaseline,
        long collectStartedAtMs
    ) {
        Commitment {
            routeSignature = normalize(routeSignature);
            List<GridCell> copy = route == null ? List.of() : new ArrayList<>(route);
            route = Collections.unmodifiableList(copy);
        }

        boolean valid() {
            if (scope == null
                || !scope.valid()
                || routeRevision < 0L
                || routeSignature.isBlank()
                || route.size() < 2
                || pickupCandidate == null
                || stanceY == Integer.MIN_VALUE
                || inventoryBaseline < 0
                || collectStartedAtMs < 0L
                || !pickupCandidate.equals(route.get(route.size() - 1))) {
                return false;
            }
            Set<GridCell> unique = new HashSet<>();
            for (GridCell cell : route) {
                if (cell == null || !unique.add(cell)) {
                    return false;
                }
            }
            return true;
        }
    }

    /** One physical observation of the frozen route and its attributed inventory proof. */
    record Observation(
        Scope scope,
        long routeRevision,
        String routeSignature,
        int followerWaypointIndex,
        GridCell feet,
        int feetY,
        double playerX,
        double playerZ,
        boolean grounded,
        boolean dry,
        boolean stable,
        int inventoryCount,
        boolean attributedInventoryGain,
        long observedAtMs
    ) {
        Observation {
            routeSignature = normalize(routeSignature);
        }

        boolean valid() {
            return scope != null
                && scope.valid()
                && routeRevision >= 0L
                && !routeSignature.isBlank()
                && feet != null
                && feetY != Integer.MIN_VALUE
                && Double.isFinite(playerX)
                && Double.isFinite(playerZ)
                && inventoryCount >= 0
                && observedAtMs >= 0L;
        }
    }

    /**
     * Geometry and provenance already resampled by the client for a possible final direct nudge.
     * This state only admits it at the committed endpoint.
     */
    record FinalDirectEvidence(
        Scope scope,
        boolean entityLive,
        boolean provenanceMatches,
        double horizontalDistance,
        boolean verticalLimitPasses,
        boolean supported,
        boolean bodyClear,
        boolean liquidFree,
        boolean hazardFree,
        boolean edgeSafe
    ) {
        boolean valid() {
            return scope != null
                && scope.valid()
                && Double.isFinite(horizontalDistance)
                && horizontalDistance >= 0.0D;
        }
    }

    record Step(
        Phase phase,
        String reason,
        boolean cursorAdvanced,
        boolean forwardResynchronized,
        boolean preciseProgress,
        boolean endpointReached,
        boolean recovered,
        boolean retirementRequired,
        int cursorIndex,
        int maximumCursorIndex,
        int remainingCells,
        int endpointStablePolls,
        long progressAgeMs,
        long collectionAgeMs,
        long collectionDeadlineRemainingMs,
        int inventoryDelta
    ) {
        boolean terminal() {
            return phase == Phase.RECOVERED
                || phase == Phase.HANDED_OFF
                || phase == Phase.REJECTED;
        }
    }

    private Commitment commitment;
    private Phase phase = Phase.IDLE;
    private String reason = "idle";
    private int cursorIndex = -1;
    private int maximumCursorIndex = -1;
    private int endpointStablePolls;
    private long endpointReadyAtMs = -1L;
    private long installedAtMs = -1L;
    private long lastProgressAtMs = -1L;
    private long lastObservedAtMs = -1L;
    private double bestWaypointDistance = Double.POSITIVE_INFINITY;
    private int currentInventoryCount = -1;
    private boolean retirementRequired;
    private String retirementReason = "";

    InstallResult install(Commitment next, long nowMs) {
        if (commitment != null) {
            return commitment.equals(next)
                ? InstallResult.IDEMPOTENT
                : InstallResult.CONFLICT;
        }
        if (next == null
            || !next.valid()
            || nowMs < next.collectStartedAtMs()
            || nowMs < 0L
            || nowMs - next.collectStartedAtMs() >= COLLECTION_DEADLINE_MS) {
            return InstallResult.INVALID;
        }
        commitment = next;
        phase = Phase.TRAVERSING;
        reason = "committed";
        cursorIndex = 0;
        maximumCursorIndex = 0;
        endpointStablePolls = 0;
        endpointReadyAtMs = -1L;
        installedAtMs = nowMs;
        lastProgressAtMs = nowMs;
        lastObservedAtMs = nowMs;
        bestWaypointDistance = Double.POSITIVE_INFINITY;
        currentInventoryCount = next.inventoryBaseline();
        retirementRequired = false;
        retirementReason = "";
        return InstallResult.INSTALLED;
    }

    Step observe(Observation observation) {
        if (commitment == null || phase == Phase.IDLE) {
            return snapshot(false, false, false, false, false, 0L);
        }
        if (terminal()) {
            return snapshot(false, false, false, false, false, observationTime(observation));
        }
        if (observation == null
            || !observation.valid()
            || observation.observedAtMs() < lastObservedAtMs) {
            return rejectInternal("invalid_observation", observationTime(observation));
        }
        long nowMs = observation.observedAtMs();
        lastObservedAtMs = nowMs;
        if (!matchesFrozenIdentity(observation)) {
            return rejectInternal("commitment_identity_changed", nowMs);
        }

        // Inventory proof wins at the exact deadline boundary. The boolean is supplied by the
        // causal owned-drop tracker; an unrelated positive inventory delta is never enough.
        if (observation.attributedInventoryGain()
            && observation.inventoryCount() > commitment.inventoryBaseline()) {
            currentInventoryCount = observation.inventoryCount();
            phase = Phase.RECOVERED;
            reason = "attributed_inventory_gain";
            retirementRequired = false;
            retirementReason = "";
            return snapshot(false, false, false, false, true, nowMs);
        }
        if (collectionAgeMs(nowMs) >= COLLECTION_DEADLINE_MS) {
            return rejectInternal("collection_deadline", nowMs);
        }
        currentInventoryCount = observation.inventoryCount();
        if (retirementRequired) {
            reason = retirementReason;
            return snapshot(false, false, false, false, false, nowMs);
        }
        if (phase == Phase.ENDPOINT_READY) {
            return snapshot(false, false, false, false, false, nowMs);
        }

        boolean cursorAdvanced = false;
        boolean forwardResynchronized = false;
        boolean preciseProgress = false;
        boolean endpointReached = false;
        int followerIndex = observation.followerWaypointIndex();
        int routeLength = commitment.route().size();
        if (followerIndex < 0 || followerIndex > routeLength) {
            return retireInternal("follower_index_out_of_range", nowMs);
        }
        // The shared follower can churn its cursor while a jump or fall is airborne. Route credit,
        // resynchronization, and regression are authoritative only once the feet are grounded again.
        // The range check above remains unconditional so corrupt follower output still fails closed.
        if (observation.grounded()) {
            if (!commitment.route().contains(observation.feet())) {
                return retireInternal("route_deviation", nowMs);
            }
            int observedCursor = followerIndex;
            if (followerIndex == routeLength) {
                if (!observation.feet().equals(commitment.pickupCandidate())) {
                    return retireInternal("follower_complete_off_endpoint", nowMs);
                }
                // PathFollower reports route.size() after consuming the final waypoint. Telemetry and
                // commitment progress remain route-cell indexed, so normalize that terminal cursor to
                // the last frozen cell only after proving the player's X/Z is the pickup candidate.
                observedCursor = routeLength - 1;
            }
            if (observedCursor < cursorIndex) {
                return retireInternal("route_regression", nowMs);
            }
            if (observedCursor > cursorIndex) {
                int advance = observedCursor - cursorIndex;
                if (advance > MAX_FORWARD_RESYNC_CELLS) {
                    return retireInternal("forward_resynchronization_limit", nowMs);
                }
                cursorIndex = observedCursor;
                maximumCursorIndex = Math.max(maximumCursorIndex, cursorIndex);
                cursorAdvanced = true;
                forwardResynchronized = advance > 1;
                lastProgressAtMs = nowMs;
                bestWaypointDistance = Double.POSITIVE_INFINITY;
            }
            if (followerIndex < routeLength) {
                GridCell waypoint = commitment.route().get(followerIndex);
                double distance = Math.hypot(
                    observation.playerX() - center(waypoint.x()),
                    observation.playerZ() - center(waypoint.z())
                );
                if (!Double.isFinite(bestWaypointDistance)) {
                    bestWaypointDistance = distance;
                } else if (bestWaypointDistance - distance >= PRECISE_PROGRESS_BLOCKS) {
                    bestWaypointDistance = distance;
                    lastProgressAtMs = nowMs;
                    preciseProgress = true;
                } else if (distance < bestWaypointDistance) {
                    // Sub-threshold improvements accumulate until a genuine 0.05-block advance.
                    // Do not move the baseline here.
                }
            }
        }

        boolean exactStableEndpoint = observation.grounded()
            && observation.dry()
            && observation.stable()
            && followerIndex == routeLength
            && observation.feetY() == commitment.stanceY()
            && observation.feet().equals(commitment.pickupCandidate())
            && cursorIndex == commitment.route().size() - 1;
        endpointStablePolls = exactStableEndpoint ? endpointStablePolls + 1 : 0;
        if (endpointStablePolls >= REQUIRED_ENDPOINT_POLLS) {
            phase = Phase.ENDPOINT_READY;
            reason = "endpoint_ready";
            endpointReadyAtMs = nowMs;
            endpointReached = true;
            return snapshot(
                cursorAdvanced,
                forwardResynchronized,
                preciseProgress,
                endpointReached,
                false,
                nowMs
            );
        }
        if (progressAgeMs(nowMs) >= ROUTE_STALL_MS) {
            return retireInternal("route_stalled", nowMs);
        }
        reason = cursorAdvanced
            ? (forwardResynchronized ? "forward_resynchronized" : "cursor_advanced")
            : preciseProgress ? "precise_progress" : "traversing";
        return snapshot(
            cursorAdvanced,
            forwardResynchronized,
            preciseProgress,
            endpointReached,
            false,
            nowMs
        );
    }

    FinalDirectAdmission finalDirectAdmission(FinalDirectEvidence evidence) {
        if (evidence == null || !evidence.valid()) {
            return FinalDirectAdmission.INVALID;
        }
        if (commitment == null || !commitment.scope().equals(evidence.scope())) {
            return FinalDirectAdmission.STALE_SCOPE;
        }
        if (phase != Phase.ENDPOINT_READY) {
            return FinalDirectAdmission.NOT_ENDPOINT_READY;
        }
        if (!evidence.entityLive() || !evidence.provenanceMatches()) {
            return FinalDirectAdmission.ENTITY_INVALID;
        }
        if (evidence.horizontalDistance() > MAX_FINAL_DIRECT_HORIZONTAL_DISTANCE) {
            return FinalDirectAdmission.TOO_FAR;
        }
        if (!evidence.verticalLimitPasses()) {
            return FinalDirectAdmission.VERTICAL_LIMIT;
        }
        if (!evidence.supported()
            || !evidence.bodyClear()
            || !evidence.liquidFree()
            || !evidence.hazardFree()
            || !evidence.edgeSafe()) {
            return FinalDirectAdmission.UNSAFE_SEGMENT;
        }
        return FinalDirectAdmission.ADMITTED;
    }

    boolean endpointConfirmationExpired(long nowMs) {
        return phase == Phase.ENDPOINT_READY
            && endpointReadyAtMs >= 0L
            && nowMs >= endpointReadyAtMs
            && nowMs - endpointReadyAtMs >= ENDPOINT_CONFIRMATION_MS;
    }

    boolean handOff(Scope expectedScope, String terminalReason, long nowMs) {
        return finish(expectedScope, Phase.HANDED_OFF, terminalReason, nowMs);
    }

    boolean reject(Scope expectedScope, String terminalReason, long nowMs) {
        return finish(expectedScope, Phase.REJECTED, terminalReason, nowMs);
    }

    void resetLifecycle() {
        commitment = null;
        phase = Phase.IDLE;
        reason = "lifecycle_reset";
        cursorIndex = -1;
        maximumCursorIndex = -1;
        endpointStablePolls = 0;
        endpointReadyAtMs = -1L;
        installedAtMs = -1L;
        lastProgressAtMs = -1L;
        lastObservedAtMs = -1L;
        bestWaypointDistance = Double.POSITIVE_INFINITY;
        currentInventoryCount = -1;
        retirementRequired = false;
        retirementReason = "";
    }

    Phase phase() {
        return phase;
    }

    Commitment commitment() {
        return commitment;
    }

    boolean active() {
        return phase == Phase.TRAVERSING || phase == Phase.ENDPOINT_READY;
    }

    boolean terminal() {
        return phase == Phase.RECOVERED || phase == Phase.HANDED_OFF || phase == Phase.REJECTED;
    }

    int cursorIndex() {
        return cursorIndex;
    }

    int maximumCursorIndex() {
        return maximumCursorIndex;
    }

    long installedAtMs() {
        return installedAtMs;
    }

    long lastProgressAtMs() {
        return lastProgressAtMs;
    }

    Scope scope() {
        return commitment == null ? null : commitment.scope();
    }

    boolean matchesScope(Scope expectedScope) {
        return commitment != null
            && expectedScope != null
            && commitment.scope().equals(expectedScope);
    }

    long progressAge(long nowMs) {
        return progressAgeMs(Math.max(0L, nowMs));
    }

    long collectionAge(long nowMs) {
        return collectionAgeMs(Math.max(0L, nowMs));
    }

    long collectionDeadlineRemaining(long nowMs) {
        return collectionDeadlineRemainingMs(Math.max(0L, nowMs));
    }

    boolean retirementRequired() {
        return retirementRequired;
    }

    String retirementReason() {
        return retirementReason;
    }

    private boolean finish(Scope expectedScope, Phase terminalPhase, String terminalReason, long nowMs) {
        if (!active()
            || commitment == null
            || expectedScope == null
            || !commitment.scope().equals(expectedScope)
            || nowMs < lastObservedAtMs) {
            return false;
        }
        phase = terminalPhase;
        reason = normalize(terminalReason);
        if (reason.isBlank()) {
            reason = terminalPhase == Phase.HANDED_OFF ? "handed_off" : "rejected";
        }
        lastObservedAtMs = nowMs;
        retirementRequired = false;
        retirementReason = "";
        return true;
    }

    private boolean matchesFrozenIdentity(Observation observation) {
        return commitment.scope().equals(observation.scope())
            && commitment.routeRevision() == observation.routeRevision()
            && commitment.routeSignature().equals(observation.routeSignature());
    }

    private Step rejectInternal(String terminalReason, long nowMs) {
        phase = Phase.REJECTED;
        reason = terminalReason;
        retirementRequired = false;
        retirementReason = "";
        return snapshot(false, false, false, false, false, nowMs);
    }

    private Step retireInternal(String terminalReason, long nowMs) {
        if (!retirementRequired) {
            retirementRequired = true;
            retirementReason = normalize(terminalReason);
            if (retirementReason.isBlank()) {
                retirementReason = "route_retirement_required";
            }
        }
        reason = retirementReason;
        return snapshot(false, false, false, false, false, nowMs);
    }

    private Step snapshot(
        boolean cursorAdvanced,
        boolean forwardResynchronized,
        boolean preciseProgress,
        boolean endpointReached,
        boolean recovered,
        long nowMs
    ) {
        int remaining = commitment == null || cursorIndex < 0
            ? 0
            : Math.max(0, commitment.route().size() - 1 - cursorIndex);
        int delta = commitment == null || currentInventoryCount < 0
            ? 0
            : currentInventoryCount - commitment.inventoryBaseline();
        return new Step(
            phase,
            reason,
            cursorAdvanced,
            forwardResynchronized,
            preciseProgress,
            endpointReached,
            recovered,
            retirementRequired,
            cursorIndex,
            maximumCursorIndex,
            remaining,
            endpointStablePolls,
            progressAgeMs(nowMs),
            collectionAgeMs(nowMs),
            collectionDeadlineRemainingMs(nowMs),
            delta
        );
    }

    private long progressAgeMs(long nowMs) {
        return lastProgressAtMs < 0L ? 0L : Math.max(0L, nowMs - lastProgressAtMs);
    }

    private long collectionAgeMs(long nowMs) {
        return commitment == null
            ? 0L
            : Math.max(0L, nowMs - commitment.collectStartedAtMs());
    }

    private long collectionDeadlineRemainingMs(long nowMs) {
        return commitment == null
            ? 0L
            : Math.max(0L, COLLECTION_DEADLINE_MS - collectionAgeMs(nowMs));
    }

    private static long observationTime(Observation observation) {
        return observation == null ? 0L : Math.max(0L, observation.observedAtMs());
    }

    private static double center(int coordinate) {
        return coordinate + 0.5D;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}
