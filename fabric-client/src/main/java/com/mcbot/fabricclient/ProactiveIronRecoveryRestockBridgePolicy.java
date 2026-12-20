package com.mcbot.fabricclient;

/**
 * Pure admission policy for carrying an exhausted productive-plane identity through the
 * brain-owned recovery preparation sequence.
 *
 * <p>The brain may need to craft planks and sticks before it emits the final stone-pickaxe
 * command.  None of those preparatory intents carries the later recovery target, so the client
 * retains only its own authoritative plane/frontier identity.  The exact recovery command is
 * frozen separately when it eventually arrives.</p>
 */
final class ProactiveIronRecoveryRestockBridgePolicy {
    enum Outcome {
        CAPTURE,
        KEEP_EXISTING,
        IGNORE
    }

    record Request(
        String commandId,
        String objectiveReason,
        boolean productiveBandRecovery,
        String terminalReason,
        boolean epochActive,
        boolean identityComplete,
        boolean toolBudgetAdmitted,
        boolean preparationAlreadyPending
    ) {
        Request {
            commandId = normalize(commandId);
            objectiveReason = normalize(objectiveReason);
            terminalReason = normalize(terminalReason);
        }
    }

    record Decision(Outcome outcome, String reason) {
        Decision {
            outcome = outcome == null ? Outcome.IGNORE : outcome;
            reason = normalize(reason);
        }

        boolean capture() {
            return outcome == Outcome.CAPTURE;
        }
    }

    enum PreparationStatus {
        PRESERVE,
        IGNORE,
        CLEAR
    }

    record PreparationDecision(
        PreparationStatus status,
        String reason,
        boolean admitPreparationCommand
    ) {
        PreparationDecision {
            status = status == null ? PreparationStatus.CLEAR : status;
            reason = normalize(reason);
        }

        boolean preserve() {
            return status == PreparationStatus.PRESERVE;
        }
    }

    private ProactiveIronRecoveryRestockBridgePolicy() {
    }

    static Decision decide(Request request) {
        if (request == null) {
            return ignore("missing_request");
        }
        if (!request.commandId().startsWith("mission-")
            || !"mission:MINE_IRON".equals(request.objectiveReason())) {
            return ignore("not_primary_mission_iron");
        }
        if (request.productiveBandRecovery()) {
            return ignore("already_recovering");
        }
        if (!request.terminalReason().startsWith("mine_nearby_iron_plane_exhausted:")) {
            return ignore("not_plane_exhausted");
        }
        if (!request.epochActive()) {
            return ignore("epoch_inactive");
        }
        if (!request.identityComplete()) {
            return ignore("identity_incomplete");
        }
        if (request.preparationAlreadyPending()) {
            return new Decision(Outcome.KEEP_EXISTING, "preparation_already_pending");
        }
        if (request.toolBudgetAdmitted()) {
            return ignore("tool_budget_ready");
        }
        return new Decision(Outcome.CAPTURE, "recovery_preparation_required");
    }

    static PreparationDecision observePreparation(
        String sourceCommandId,
        String admittedPreparationCommandId,
        String admittedPreparationAction,
        String commandId,
        String action,
        String reason,
        Double targetX,
        Double targetY,
        Double targetZ
    ) {
        String normalizedCommand = normalize(commandId);
        String normalizedAction = normalize(action);
        String normalizedReason = normalize(reason);
        if (normalizedCommand.isBlank() && normalizedAction.isBlank()) {
            return ignorePreparation("transient_no_intent");
        }
        if ("stop".equals(normalizedAction)) {
            if (normalizedCommand.isBlank()
                || normalize(sourceCommandId).equals(normalizedCommand)) {
                return ignorePreparation("transient_stop");
            }
            if (normalizedCommand.equals(normalize(admittedPreparationCommandId))
                && successfulCompletionOf(
                    normalize(admittedPreparationAction),
                    normalizedReason
                )) {
                return preservePreparation("preparation_completion_stop", false);
            }
            return clearPreparation("preparation_stop_changed");
        }
        if (normalize(sourceCommandId).equals(normalizedCommand)
            && "mine_nearby_iron".equals(normalizedAction)
            && "mission:MINE_IRON".equals(normalizedReason)) {
            return preservePreparation("source_command_held", false);
        }
        if ("mine_nearby_iron".equals(normalizedAction)
            && "mission:MINE_IRON_RECOVERY".equals(normalizedReason)
            && normalizedCommand.startsWith("mission-")) {
            return preservePreparation("exact_recovery_observed", false);
        }
        if (!normalizedCommand.startsWith("mission-")
            || !"mission:MINE_IRON".equals(normalizedReason)) {
            return clearPreparation("preparation_sequence_changed");
        }
        if (!("craft_planks".equals(normalizedAction)
            || "craft_sticks".equals(normalizedAction)
            || "craft_stone_pickaxe".equals(normalizedAction))) {
            return clearPreparation("preparation_sequence_changed");
        }
        // Preparation commands carry no navigation target.  The exact recovery command is the
        // only authority for target/heading and is validated against the frozen frontier later.
        if (targetX != null || targetY != null || targetZ != null) {
            return clearPreparation("preparation_target_forbidden");
        }
        return preservePreparation("preparation_identity_preserved", true);
    }

    private static boolean successfulCompletionOf(String action, String reason) {
        return switch (action) {
            case "craft_planks" -> reason.startsWith("craft_planks_complete:");
            case "craft_sticks" -> reason.startsWith("craft_sticks_complete:");
            case "craft_stone_pickaxe" -> reason.startsWith("craft_stone_pickaxe_complete:");
            default -> false;
        };
    }

    private static PreparationDecision preservePreparation(String reason, boolean admitCommand) {
        return new PreparationDecision(PreparationStatus.PRESERVE, reason, admitCommand);
    }

    private static PreparationDecision ignorePreparation(String reason) {
        return new PreparationDecision(PreparationStatus.IGNORE, reason, false);
    }

    private static PreparationDecision clearPreparation(String reason) {
        return new PreparationDecision(PreparationStatus.CLEAR, reason, false);
    }

    private static Decision ignore(String reason) {
        return new Decision(Outcome.IGNORE, reason);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}
