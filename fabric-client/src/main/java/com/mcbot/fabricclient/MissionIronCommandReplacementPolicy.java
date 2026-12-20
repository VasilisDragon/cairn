package com.mcbot.fabricclient;

/** Charge the current mining run once when a new command replaces it, before a detour or restock. */
final class MissionIronCommandReplacementPolicy {
    private MissionIronCommandReplacementPolicy() {
    }

    record Request(
        String activeCommandId,
        String nextCommandId,
        boolean activeAlreadyAccounted,
        boolean epochActive,
        int prospectBlocks,
        long activeMs
    ) {
    }

    record Decision(boolean transition, boolean account, int prospectBlocks, long activeMs, String reason) {
    }

    static Decision assess(Request request) {
        if (request == null) {
            return rejected("request_missing");
        }
        String activeCommandId = normalized(request.activeCommandId());
        String nextCommandId = normalized(request.nextCommandId());
        if (!McbotFabricClient.isMissionCommandId(activeCommandId)) {
            return rejected("active_not_mission");
        }
        // A blank id is the synthetic intent-expired stop and is not a definitive handoff.
        if (nextCommandId.isEmpty()) {
            return rejected("next_command_missing");
        }
        if (activeCommandId.equals(nextCommandId)) {
            return rejected("same_command");
        }
        int prospectBlocks = Math.max(0, request.prospectBlocks());
        long activeMs = Math.max(0L, request.activeMs());
        boolean account = !request.activeAlreadyAccounted()
            && request.epochActive()
            && (prospectBlocks > 0 || activeMs > 0L);
        return new Decision(true, account, prospectBlocks, activeMs, "command_id_changed");
    }

    private static Decision rejected(String reason) {
        return new Decision(false, false, 0, 0L, reason);
    }

    private static String normalized(String value) {
        return value == null ? "" : value.trim();
    }
}
