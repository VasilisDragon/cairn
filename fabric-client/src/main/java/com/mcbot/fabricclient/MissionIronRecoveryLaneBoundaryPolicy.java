package com.mcbot.fabricclient;

import io.github.vasilisdragon.voxel.VoxelCell;
import java.util.List;

/** End a recovery lane at its verified endpoint. A new lane needs a fresh plan and a new command. */
final class MissionIronRecoveryLaneBoundaryPolicy {
    enum Outcome {
        NOT_APPLICABLE,
        ALREADY_HANDLED,
        REJECT,
        INVENTORY_COMPLETE,
        ASSESS_CONTINUATION,
        SAME_PLANE_CONTINUE,
        PLANE_EXHAUSTED
    }

    record Request(
        boolean recoveryActive,
        boolean boundaryHandled,
        boolean commandContextValid,
        MissionIronProductiveBandRecoveryPolicy.Decision admission,
        MissionIronProductiveBandRecoveryPolicy.Request live,
        IronExposureLanePlanner.Plan completedLane,
        int reachedRouteIndex,
        boolean inventorySatisfied,
        IronExposureLanePlanner.Result normalContinuation
    ) {
    }

    record Decision(Outcome outcome, String reason) {
    }

    private MissionIronRecoveryLaneBoundaryPolicy() {
    }

    static Decision assess(Request request) {
        if (request == null) {
            return reject("missing_boundary_request");
        }
        if (!request.recoveryActive()) {
            return new Decision(Outcome.NOT_APPLICABLE, "not_productive_band_recovery");
        }
        if (request.boundaryHandled()) {
            return new Decision(Outcome.ALREADY_HANDLED, "boundary_already_handled");
        }
        if (!request.commandContextValid()) {
            return reject("command_context_changed");
        }
        String revalidation = MissionIronProductiveBandRecoveryPolicy.revalidationFailure(
            request.admission(), request.live()
        );
        if (!revalidation.isEmpty()) {
            return reject(revalidation);
        }
        if (!matchesCompletedFrozenLane(request)) {
            return reject("recovery_lane_completion_unverified");
        }
        // Inventory decides completion even if the planner could select another lane.
        if (request.inventorySatisfied()) {
            return new Decision(Outcome.INVENTORY_COMPLETE, "inventory_requirement_satisfied");
        }
        IronExposureLanePlanner.Result continuation = request.normalContinuation();
        if (continuation == null) {
            return new Decision(Outcome.ASSESS_CONTINUATION, "fresh_normal_continuation_required");
        }
        if (!continuation.selected()) {
            String reason = continuation.reason().isBlank() ? "plane_exhausted" : continuation.reason();
            return new Decision(Outcome.PLANE_EXHAUSTED, reason);
        }
        IronExposureLanePlanner.Plan next = continuation.plan();
        if (!request.live().feet().equals(next.origin())
            || next.plane() == null
            || next.plane().feetY() != request.live().feet().y()) {
            return reject("continuation_frontier_changed");
        }
        return new Decision(Outcome.SAME_PLANE_CONTINUE, "recovery_lane_boundary");
    }

    private static boolean matchesCompletedFrozenLane(Request request) {
        MissionIronProductiveBandRecoveryPolicy.Decision admission = request.admission();
        IronExposureLanePlanner.Plan plan = request.completedLane();
        if (plan == null || admission.feet() == null || admission.heading() == null
            || !admission.feet().equals(plan.origin())
            || !admission.heading().equals(plan.heading())
            || plan.plane() == null || plan.plane().feetY() != admission.feet().y()
            || plan.lane().size() != IronExposureLanePlanner.LANE_LENGTH
            || (!plan.connector().isEmpty()
                && plan.connector().size() != IronExposureLanePlanner.LANE_SPACING)) {
            return false;
        }
        List<VoxelCell> route = plan.completeRoute();
        if (request.reachedRouteIndex() != route.size()
            || !route.getLast().equals(request.live().feet())) {
            return false;
        }
        for (int index = 1; index < route.size(); index++) {
            VoxelCell prior = route.get(index - 1);
            VoxelCell current = route.get(index);
            long dx = (long) current.x() - prior.x();
            long dz = (long) current.z() - prior.z();
            if (current.y() != admission.feet().y() || Math.abs(dx) + Math.abs(dz) != 1L) {
                return false;
            }
        }
        VoxelCell end = route.getLast();
        long dx = (long) end.x() - admission.feet().x();
        long dz = (long) end.z() - admission.feet().z();
        long forward = dx * admission.heading().dx() + dz * admission.heading().dz();
        long lateral = Math.abs(dx * -admission.heading().dz() + dz * admission.heading().dx());
        return forward == IronExposureLanePlanner.LANE_LENGTH
            && (lateral == 0L || lateral == IronExposureLanePlanner.LANE_SPACING);
    }

    private static Decision reject(String reason) {
        return new Decision(Outcome.REJECT, reason);
    }
}
