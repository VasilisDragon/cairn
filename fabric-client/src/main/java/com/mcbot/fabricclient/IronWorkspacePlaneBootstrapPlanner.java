package com.mcbot.fabricclient;

import io.github.vasilisdragon.voxel.VoxelAStar;
import io.github.vasilisdragon.voxel.VoxelCell;
import io.github.vasilisdragon.voxel.VoxelPerception;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Finds a short, reversible detour to either spacing-three lane origin when ordinary
 * prospecting is blocked. The lane keeps its heading and must be productive on its own.
 */
final class IronWorkspacePlaneBootstrapPlanner {
    static final int MAX_CONNECTOR_CELLS_INCLUDING_SOURCE = 8;
    static final int MAX_CONNECTOR_EDGES = MAX_CONNECTOR_CELLS_INCLUDING_SOURCE - 1;
    static final int MAX_EXPANDED_CELLS = 128;
    static final int MAX_TURNS = 2;
    static final int MAX_CONNECTOR_BREAKS = 8;

    private static final VoxelCell[] CARDINALS = {
        new VoxelCell(0, 0, -1),
        new VoxelCell(1, 0, 0),
        new VoxelCell(0, 0, 1),
        new VoxelCell(-1, 0, 0)
    };

    enum Action {
        SELECT_BOOTSTRAP,
        DEFER,
        REJECT
    }

    interface Perception extends IronExposureLanePlanner.Perception {
        boolean isLoaded(VoxelCell block);

        boolean isGravityBlock(VoxelCell block);
    }

    record Request(
        VoxelCell origin,
        StaircaseDescentPlanner.Direction2d heading,
        Perception perception,
        Set<IronProspectAtlas.InspectedCell> inspectedCells,
        Set<IronProspectAtlas.LaneSignature> completedLanes,
        Set<IronProspectAtlas.ConnectorSignature> completedConnectors,
        boolean missionOwned,
        boolean exactWorkspaceStance,
        boolean visibleIronAvailable,
        boolean connectedVeinAvailable,
        boolean ordinaryPlaneExhausted,
        boolean bootstrapWorkOccurred,
        boolean atlasSaturated
    ) {
        Request {
            inspectedCells = inspectedCells == null ? Set.of() : Set.copyOf(inspectedCells);
            completedLanes = completedLanes == null ? Set.of() : Set.copyOf(completedLanes);
            completedConnectors = completedConnectors == null
                ? Set.of()
                : Set.copyOf(completedConnectors);
        }

        static Request fromAtlas(
            VoxelCell origin,
            StaircaseDescentPlanner.Direction2d heading,
            Perception perception,
            IronProspectAtlas atlas,
            boolean missionOwned,
            boolean exactWorkspaceStance,
            boolean visibleIronAvailable,
            boolean connectedVeinAvailable,
            boolean ordinaryPlaneExhausted,
            boolean bootstrapWorkOccurred
        ) {
            return new Request(
                origin,
                heading,
                perception,
                atlas == null ? Set.of() : atlas.inspectedCells(),
                atlas == null ? Set.of() : atlas.laneSignatures(),
                atlas == null ? Set.of() : atlas.connectorSignatures(),
                missionOwned,
                exactWorkspaceStance,
                visibleIronAvailable,
                connectedVeinAvailable,
                ordinaryPlaneExhausted,
                bootstrapWorkOccurred,
                atlas != null && atlas.saturated()
            );
        }
    }

    record Plan(
        IronProspectAtlas.PlaneRegion plane,
        VoxelCell origin,
        VoxelCell laneOrigin,
        StaircaseDescentPlanner.Direction2d heading,
        List<VoxelCell> connector,
        List<VoxelCell> lane,
        IronProspectAtlas.LaneSignature laneSignature,
        IronProspectAtlas.ConnectorSignature connectorSignature,
        IronProspectAtlas.ConnectorKind connectorKind,
        int connectorBreaks,
        int turns,
        int laneFreshShellCells,
        int laneOverlapCells,
        int laneProjectedBreaks,
        double laneFreshShellPerBreak,
        int expandedCells
    ) {
        Plan {
            connector = connector == null ? List.of() : List.copyOf(connector);
            lane = lane == null ? List.of() : List.copyOf(lane);
        }

        /** Connector size as reported externally; it includes the already occupied source. */
        int connectorCellCount() {
            return connector.size() + 1;
        }

        List<VoxelCell> completeRoute() {
            List<VoxelCell> route = new ArrayList<>(1 + connector.size() + lane.size());
            route.add(origin);
            route.addAll(connector);
            route.addAll(lane);
            return List.copyOf(route);
        }

        /** Adapts the frozen package to the existing lane motor without widening its planner. */
        IronExposureLanePlanner.Plan exposureLanePlan() {
            return new IronExposureLanePlanner.Plan(
                plane,
                origin,
                laneOrigin,
                heading,
                connector,
                lane,
                laneSignature,
                connectorSignature,
                laneFreshShellCells,
                laneOverlapCells,
                connectorBreaks + laneProjectedBreaks,
                laneFreshShellPerBreak,
                false
            );
        }
    }

    record Result(Action action, Plan plan, String reason, int expandedCells) {
        Result {
            action = action == null ? Action.REJECT : action;
            reason = reason == null ? "" : reason;
        }

        boolean selected() {
            return action == Action.SELECT_BOOTSTRAP && plan != null;
        }
    }

    private IronWorkspacePlaneBootstrapPlanner() {
    }

    static Result plan(Request request) {
        return plan(request, MAX_EXPANDED_CELLS);
    }

    static Result plan(Request request, int maxExpandedCells) {
        String admissionFailure = admissionFailure(request);
        if (!admissionFailure.isEmpty()) {
            Action action = admissionFailure.endsWith("_priority")
                || admissionFailure.equals("ordinary_lane_available")
                ? Action.DEFER
                : Action.REJECT;
            return new Result(action, null, admissionFailure, 0);
        }

        VoxelCell origin = request.origin();
        Perception perception = request.perception();
        Set<VoxelCell> completedFootprint =
            IronExposureLanePlanner.completedLaneFootprint(request.completedLanes());
        Set<VoxelCell> destinations = Set.of(
            IronExposureLanePlanner.lateralConnector(origin, request.heading(), -1).getLast(),
            IronExposureLanePlanner.lateralConnector(origin, request.heading(), 1).getLast()
        );
        int budget = Math.clamp(maxExpandedCells, 0, MAX_EXPANDED_CELLS);
        PriorityQueue<SearchNode> open = new PriorityQueue<>(SEARCH_ORDER);
        Set<SearchKey> closed = new HashSet<>();
        open.add(new SearchNode(List.of(origin), 0, 0, 0, 0));
        Candidate best = null;
        int expanded = 0;

        while (!open.isEmpty()) {
            SearchNode node = open.poll();
            int edges = node.route().size() - 1;
            if (best != null && edges > best.node().route().size() - 1) {
                break;
            }
            if (!closed.add(node.key())) {
                continue;
            }
            if (expanded >= budget) {
                return best == null
                    ? rejected("expanded_budget", expanded)
                    : selected(request, best, expanded);
            }
            expanded++;
            VoxelCell current = node.current();
            if (destinations.contains(current) && edges > 0) {
                Candidate candidate = evaluateLane(request, node, completedFootprint);
                if (candidate != null && (best == null || CANDIDATE_ORDER.compare(candidate, best) < 0)) {
                    best = candidate;
                }
                continue;
            }
            if (best != null || edges >= MAX_CONNECTOR_EDGES) {
                continue;
            }

            for (int cardinal = 0; cardinal < CARDINALS.length; cardinal++) {
                VoxelCell delta = CARDINALS[cardinal];
                VoxelCell next = new VoxelCell(
                    current.x() + delta.x(),
                    origin.y(),
                    current.z() + delta.z()
                );
                int nextTurns = node.direction() == 0 || node.direction() == cardinal + 1
                    ? node.turns()
                    : node.turns() + 1;
                int distance = minimumDistance(next, destinations);
                if (nextTurns > MAX_TURNS
                    || edges + 1 + distance > MAX_CONNECTOR_EDGES
                    || node.route().contains(next)
                    || completedFootprint.contains(next)
                    || !bidirectionallyReversibleLevelEdge(perception, current, next)) {
                    continue;
                }
                int nextBreaks = node.breaks() + bodyBreaks(perception, next);
                if (nextBreaks > MAX_CONNECTOR_BREAKS) {
                    continue;
                }
                List<VoxelCell> route = new ArrayList<>(node.route());
                route.add(next);
                open.add(new SearchNode(
                    route,
                    cardinal + 1,
                    nextTurns,
                    nextBreaks,
                    distance
                ));
            }
        }

        return best == null
            ? rejected("no_safe_connector", expanded)
            : selected(request, best, expanded);
    }

    private static String admissionFailure(Request request) {
        if (request == null
            || request.origin() == null
            || request.heading() == null
            || request.perception() == null) {
            return "invalid_request";
        }
        if (!request.missionOwned()) {
            return "not_mission_owned";
        }
        if (!request.exactWorkspaceStance()) {
            return "not_at_verified_workspace";
        }
        if (request.visibleIronAvailable()) {
            return "visible_iron_priority";
        }
        if (request.connectedVeinAvailable()) {
            return "connected_vein_priority";
        }
        if (!request.ordinaryPlaneExhausted()) {
            return "ordinary_lane_available";
        }
        if (request.bootstrapWorkOccurred()) {
            return "bootstrap_work_already_started";
        }
        if (request.atlasSaturated()) {
            return "atlas_saturated";
        }
        if (request.origin().y() < IronExposureLanePlanner.MIN_PRODUCTIVE_FEET_Y
            || request.origin().y() > IronExposureLanePlanner.MAX_PRODUCTIVE_FEET_Y) {
            return "outside_productive_band";
        }
        return safeSource(request.perception(), request.origin()) ? "" : "origin_unsafe";
    }

    private static Candidate evaluateLane(
        Request request,
        SearchNode node,
        Set<VoxelCell> completedFootprint
    ) {
        VoxelCell laneOrigin = node.current();
        IronProspectAtlas.LaneSignature laneSignature = new IronProspectAtlas.LaneSignature(
            laneOrigin.y(),
            laneOrigin.x(),
            laneOrigin.z(),
            request.heading().dx(),
            request.heading().dz(),
            IronExposureLanePlanner.LANE_LENGTH
        );
        if (request.completedLanes().contains(laneSignature)) {
            return null;
        }
        IronProspectAtlas.ConnectorSignature connectorSignature =
            new IronProspectAtlas.ConnectorSignature(
                request.origin().y(),
                request.origin().x(),
                request.origin().z(),
                laneOrigin.x(),
                laneOrigin.z()
            );
        if (request.completedConnectors().contains(connectorSignature)) {
            return null;
        }

        List<VoxelCell> lane = new ArrayList<>(IronExposureLanePlanner.LANE_LENGTH);
        for (int step = 1; step <= IronExposureLanePlanner.LANE_LENGTH; step++) {
            VoxelCell feet = new VoxelCell(
                laneOrigin.x() + request.heading().dx() * step,
                laneOrigin.y(),
                laneOrigin.z() + request.heading().dz() * step
            );
            if (completedFootprint.contains(feet)
                || node.route().contains(feet)
                || !safeProspectiveStance(request.perception(), feet)) {
                return null;
            }
            lane.add(feet);
        }

        List<VoxelCell> laneOnlyRoute = new ArrayList<>(1 + lane.size());
        laneOnlyRoute.add(laneOrigin);
        laneOnlyRoute.addAll(lane);
        IronExposureLanePlanner.Exposure exposure = IronExposureLanePlanner.measureExposure(
            request.perception(), laneOnlyRoute, request.inspectedCells());
        return exposure.productive()
            ? new Candidate(node, lane, laneSignature, connectorSignature, exposure)
            : null;
    }

    private static Result selected(Request request, Candidate best, int expanded) {
        SearchNode node = best.node();
        IronExposureLanePlanner.Exposure exposure = best.exposure();
        Plan plan = new Plan(
            IronProspectAtlas.PlaneRegion.at(
                request.origin().y(),
                request.origin().x(),
                request.origin().z()
            ),
            request.origin(),
            node.current(),
            request.heading(),
            node.route().subList(1, node.route().size()),
            best.lane(),
            best.laneSignature(),
            best.connectorSignature(),
            IronProspectAtlas.ConnectorKind.WORKSPACE_EGRESS,
            node.breaks(),
            node.turns(),
            exposure.freshShellCells(),
            exposure.overlapCells(),
            exposure.projectedBreaks(),
            exposure.freshShellPerBreak(),
            expanded
        );
        return new Result(Action.SELECT_BOOTSTRAP, plan, "selected", expanded);
    }

    private static Result rejected(String reason, int expanded) {
        return new Result(Action.REJECT, null, reason, expanded);
    }

    private static boolean safeSource(Perception perception, VoxelCell feet) {
        VoxelCell head = new VoxelCell(feet.x(), feet.y() + 1, feet.z());
        VoxelCell support = new VoxelCell(feet.x(), feet.y() - 1, feet.z());
        return loaded(perception, feet, head, support)
            && perception.isClear(feet)
            && perception.isClear(head)
            && perception.isStableSupport(feet)
            && !perception.isGravityBlock(support)
            && safeEnvironment(perception, feet, head)
            && !perception.isExcluded(support);
    }

    private static boolean safeProspectiveStance(Perception perception, VoxelCell feet) {
        VoxelCell head = new VoxelCell(feet.x(), feet.y() + 1, feet.z());
        VoxelCell support = new VoxelCell(feet.x(), feet.y() - 1, feet.z());
        return loaded(perception, feet, head, support)
            && !perception.isGravityBlock(support)
            && IronExposureLanePlanner.safeProspectiveStance(perception, feet);
    }

    private static boolean loaded(
        Perception perception,
        VoxelCell feet,
        VoxelCell head,
        VoxelCell support
    ) {
        return perception.isLoaded(feet)
            && perception.isLoaded(head)
            && perception.isLoaded(support);
    }

    private static boolean safeEnvironment(
        Perception perception,
        VoxelCell feet,
        VoxelCell head
    ) {
        return !perception.isLiquid(feet)
            && !perception.isLiquid(head)
            && !perception.isHazard(feet)
            && !perception.isHazard(head)
            && !perception.isAdjacentLava(feet);
    }

    private static int bodyBreaks(Perception perception, VoxelCell feet) {
        int breaks = 0;
        if (!perception.isClear(feet) && perception.isProspectable(feet)) {
            breaks++;
        }
        VoxelCell head = new VoxelCell(feet.x(), feet.y() + 1, feet.z());
        if (!perception.isClear(head) && perception.isProspectable(head)) {
            breaks++;
        }
        return breaks;
    }

    /** Counts unique, currently physical body blockers in a frozen connector suffix. */
    static int projectedConnectorBreaks(
        Perception perception,
        List<VoxelCell> connector,
        int firstConnectorIndex
    ) {
        if (perception == null || connector == null || connector.isEmpty()) {
            return 0;
        }
        int first = Math.clamp(firstConnectorIndex, 0, connector.size());
        return IronExposureLanePlanner.projectedBreaks(perception, connector, first);
    }

    /** Require the exact level edge in both directions, even if the resolver finds a step or drop. */
    static boolean bidirectionallyReversibleLevelEdge(
        Perception perception,
        VoxelCell from,
        VoxelCell to
    ) {
        if (perception == null || from == null || to == null
            || from.y() != to.y()
            || Math.abs(from.x() - to.x()) + Math.abs(from.z() - to.z()) != 1) {
            return false;
        }
        VoxelPerception resolverPerception = traversalPerception(perception, from);
        VoxelCell forwardDelta = new VoxelCell(
            to.x() - from.x(),
            0,
            to.z() - from.z()
        );
        VoxelAStar.Move forward = VoxelAStar.resolveTraversalMove(
            resolverPerception,
            from,
            forwardDelta
        );
        if (!to.equals(forward.destination())) {
            return false;
        }
        VoxelAStar.Move reverse = VoxelAStar.resolveTraversalMove(
            resolverPerception,
            to,
            new VoxelCell(-forwardDelta.x(), 0, -forwardDelta.z())
        );
        return from.equals(reverse.destination());
    }

    private static VoxelPerception traversalPerception(
        Perception perception,
        VoxelCell trustedSource
    ) {
        return new VoxelPerception() {
            @Override public int minX() { return Integer.MIN_VALUE; }
            @Override public int maxX() { return Integer.MAX_VALUE; }
            @Override public int minY() { return Integer.MIN_VALUE; }
            @Override public int maxY() { return Integer.MAX_VALUE; }
            @Override public int minZ() { return Integer.MIN_VALUE; }
            @Override public int maxZ() { return Integer.MAX_VALUE; }
            @Override public boolean isSolid(int x, int y, int z) { return false; }
            @Override public boolean isHazard(int x, int y, int z) {
                return perception.isHazard(new VoxelCell(x, y, z));
            }
            @Override public boolean isStandable(int x, int y, int z) {
                if (y != trustedSource.y()) {
                    return false;
                }
                VoxelCell feet = new VoxelCell(x, y, z);
                return feet.equals(trustedSource)
                    ? safeSource(perception, feet) || safeProspectiveStance(perception, feet)
                    : safeProspectiveStance(perception, feet);
            }
        };
    }

    private static int minimumDistance(VoxelCell cell, Set<VoxelCell> targets) {
        int result = Integer.MAX_VALUE;
        for (VoxelCell target : targets) {
            result = Math.min(
                result,
                Math.abs(cell.x() - target.x()) + Math.abs(cell.z() - target.z())
            );
        }
        return result;
    }

    private static final Comparator<SearchNode> SEARCH_ORDER =
        Comparator.comparingInt((SearchNode node) -> node.route().size())
            .thenComparingInt(SearchNode::breaks)
            .thenComparingInt(SearchNode::turns)
            .thenComparingInt(SearchNode::heuristic)
            .thenComparingInt(node -> node.current().z())
            .thenComparingInt(node -> node.current().x())
            .thenComparingInt(SearchNode::direction);

    private static final Comparator<Candidate> CANDIDATE_ORDER =
        Comparator.comparingInt((Candidate candidate) -> candidate.node().route().size())
            .thenComparingInt(candidate -> candidate.node().breaks())
            .thenComparingInt(candidate -> candidate.node().turns())
            .thenComparing(candidate -> candidate.exposure().freshShellCells(), Comparator.reverseOrder())
            .thenComparingInt(candidate -> candidate.node().current().z())
            .thenComparingInt(candidate -> candidate.node().current().x());

    private record Candidate(
        SearchNode node,
        List<VoxelCell> lane,
        IronProspectAtlas.LaneSignature laneSignature,
        IronProspectAtlas.ConnectorSignature connectorSignature,
        IronExposureLanePlanner.Exposure exposure
    ) {
    }

    private record SearchKey(
        VoxelCell current,
        int direction,
        int turns,
        int breaks,
        Set<VoxelCell> visited
    ) {
    }

    private record SearchNode(
        List<VoxelCell> route,
        int direction,
        int turns,
        int breaks,
        int heuristic
    ) {
        SearchNode {
            route = List.copyOf(route);
        }

        VoxelCell current() {
            return route.getLast();
        }

        SearchKey key() {
            return new SearchKey(current(), direction, turns, breaks, Set.copyOf(route));
        }
    }
}
