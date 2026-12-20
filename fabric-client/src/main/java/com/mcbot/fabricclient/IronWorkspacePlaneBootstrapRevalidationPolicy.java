package com.mcbot.fabricclient;

import io.github.vasilisdragon.voxel.VoxelCell;
import java.util.List;

/**
 * The return trail can already contain the grounded source when the lane motor runs.
 * Exempt only that verified stance while rechecking the remaining route.
 */
final class IronWorkspacePlaneBootstrapRevalidationPolicy {
    record Window(boolean valid, VoxelCell source, int nextIndex) {
        static Window rejected() {
            return new Window(false, null, -1);
        }
    }

    private IronWorkspacePlaneBootstrapRevalidationPolicy() {
    }

    static Window window(
        List<VoxelCell> route,
        int activeIndex,
        VoxelCell currentFeet
    ) {
        if (route == null || route.isEmpty() || currentFeet == null
            || activeIndex < 1 || activeIndex >= route.size()) {
            return Window.rejected();
        }

        VoxelCell consumedSource = route.get(activeIndex - 1);
        if (!currentFeet.equals(consumedSource)) {
            return Window.rejected();
        }
        return new Window(true, currentFeet, activeIndex);
    }

    static boolean surfaceTrailExcludes(
        VoxelCell block,
        List<VoxelCell> surfaceTrail,
        VoxelCell validatedSource
    ) {
        if (block == null || surfaceTrail == null
            || (validatedSource != null && inStanceEnvelope(block, validatedSource))) {
            return false;
        }
        for (VoxelCell trailFeet : surfaceTrail) {
            if (trailFeet != null && inStanceEnvelope(block, trailFeet)) {
                return true;
            }
        }
        return false;
    }

    private static boolean inStanceEnvelope(VoxelCell block, VoxelCell feet) {
        return block.x() == feet.x()
            && block.z() == feet.z()
            && block.y() >= feet.y() - 1
            && block.y() <= feet.y() + 1;
    }
}
