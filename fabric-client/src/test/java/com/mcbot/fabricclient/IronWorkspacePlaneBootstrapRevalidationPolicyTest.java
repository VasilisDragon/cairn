package com.mcbot.fabricclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.vasilisdragon.voxel.VoxelCell;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class IronWorkspacePlaneBootstrapRevalidationPolicyTest {
    @Test
    void currentConsumedSourceStartsAtTheFrozenActiveWaypoint() {
        List<VoxelCell> route = route(12);

        IronWorkspacePlaneBootstrapRevalidationPolicy.Window window =
            IronWorkspacePlaneBootstrapRevalidationPolicy.window(route, 4, route.get(3));

        assertTrue(window.valid());
        assertEquals(route.get(3), window.source());
        assertEquals(4, window.nextIndex());
    }

    @Test
    void anyCellOtherThanTheExactConsumedSourceIsRejected() {
        List<VoxelCell> route = route(12);

        assertFalse(IronWorkspacePlaneBootstrapRevalidationPolicy
            .window(route, 4, route.get(4)).valid());
        assertFalse(IronWorkspacePlaneBootstrapRevalidationPolicy
            .window(route, 4, route.get(2)).valid());
        assertFalse(IronWorkspacePlaneBootstrapRevalidationPolicy
            .window(route, 4, route.get(9)).valid());
    }

    @Test
    void onlyValidatedSourceEnvelopeIsExemptFromCanonicalSurfaceTrail() {
        VoxelCell consumed = new VoxelCell(2, 16, 0);
        VoxelCell current = new VoxelCell(3, 16, 0);
        VoxelCell future = new VoxelCell(4, 16, 0);
        List<VoxelCell> trail = List.of(consumed, current, future);

        assertFalse(IronWorkspacePlaneBootstrapRevalidationPolicy.surfaceTrailExcludes(
            current, trail, current));
        assertFalse(IronWorkspacePlaneBootstrapRevalidationPolicy.surfaceTrailExcludes(
            new VoxelCell(3, 15, 0), trail, current));
        assertFalse(IronWorkspacePlaneBootstrapRevalidationPolicy.surfaceTrailExcludes(
            new VoxelCell(3, 17, 0), trail, current));

        assertTrue(IronWorkspacePlaneBootstrapRevalidationPolicy.surfaceTrailExcludes(
            consumed, trail, current));
        assertTrue(IronWorkspacePlaneBootstrapRevalidationPolicy.surfaceTrailExcludes(
            future, trail, current));
        assertTrue(IronWorkspacePlaneBootstrapRevalidationPolicy.surfaceTrailExcludes(
            new VoxelCell(4, 15, 0), trail, current));
        assertTrue(IronWorkspacePlaneBootstrapRevalidationPolicy.surfaceTrailExcludes(
            new VoxelCell(4, 17, 0), trail, current));
    }

    private static List<VoxelCell> route(int count) {
        List<VoxelCell> route = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            route.add(new VoxelCell(index, 16, 0));
        }
        return List.copyOf(route);
    }
}
