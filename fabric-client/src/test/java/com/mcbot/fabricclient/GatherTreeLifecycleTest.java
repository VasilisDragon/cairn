package com.mcbot.fabricclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.vasilisdragon.voxel.VoxelCell;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

class GatherTreeLifecycleTest {
    private final McbotFabricClient client = new McbotFabricClient();

    @Test
    void anInterruptedPickupCannotResumeItsOldRouteOrInventoryGoal() throws Exception {
        var tree = new McbotFabricClient.GatherTreeRun(null, "wood", BlockPos.ORIGIN, 2, 20, 1,
            Set.of(BlockPos.ORIGIN), null, 5, null);
        tree.currentTarget = tree.seed;
        var scope = new GatherTreeOwnedDropSideRouteCommitmentState.Scope("wood", 1, UUID.randomUUID(),
            "world", "overworld");
        var path = List.of(new GridCell(0, 0), new GridCell(1, 0));
        assertTrue(tree.pickupRoute.install(scope, new GatherTreePickupRoute.Plan(path, 1),
            new OwnedDropTracker.Position(1.5, 1, 0.5), 2, 1, 2));
        field("activeGatherTree").set(client, tree);
        field("activeNavigationCommandId").set(client, tree.pickupRoute.commandId());
        field("activeNavigationWaypoints").set(client, path);
        var latch = (GatherTreeInventoryRequirementLatch) field("gatherTreeRequirementLatch").get(client);
        Object world = new Object();
        latch.freeze(world, "wood", 5, null);

        client.clearGatherTreeForLifecycle();

        assertNull(field("activeGatherTree").get(client));
        assertNull(tree.currentTarget);
        assertTrue(tree.pickupRoute.choosing());
        assertEquals(List.of(), field("activeNavigationWaypoints").get(client));
        assertEquals(8, latch.freeze(world, "wood", 8, null).requiredLogs());
    }

    @Test
    void aSearchBeforeTheFirstTreeCanOwnBothNavigationAndTheVoxelApproach() throws Exception {
        field("activeGatherTreeSearch").set(client, new McbotFabricClient.GatherTreeSearchRun(
            "wood", new GridCell(0, 0), 64, 1));
        var escape = (McbotFabricClient.GatherWoodLocalEgressRun) field("gatherWoodLocalEgress").get(client);
        escape.commandId = "wood";
        escape.consumer = "gather_tree.local_search";
        escape.canonicalOverride = new VoxelCell(0, 64, 0);
        escape.gatherTreeTriggerKeys.add("blocked");
        field("activeNavigationCommandId").set(client, "wood:tree:search");
        field("nav3dDriveReasonPrefix").set(client, "nav3d_approach");
        field("nav3dDigCommandId").set(client, "wood:tree:search");
        field("nav3dCollectRoute").set(client, List.of(new VoxelCell(0, 64, 0)));

        client.clearGatherTreeForLifecycle();

        assertNull(field("activeGatherTreeSearch").get(client));
        assertNull(escape.canonicalOverride);
        assertTrue(escape.gatherTreeTriggerKeys.isEmpty());
        assertEquals("", field("activeNavigationCommandId").get(client));
        assertEquals(List.of(), field("nav3dCollectRoute").get(client));
    }

    @Test
    void retiringAStaleSearchLeavesAnExplorationRouteIntactAcrossManualTicks() throws Exception {
        field("activeGatherTreeSearch").set(client, new McbotFabricClient.GatherTreeSearchRun(
            "wood", new GridCell(0, 0), 64, 1));
        var route = List.of(new VoxelCell(6, 64, 3), new VoxelCell(7, 64, 3));
        var escape = (McbotFabricClient.GatherWoodLocalEgressRun) field("gatherWoodLocalEgress").get(client);
        escape.commandId = "explore";
        escape.consumer = "exploration.hop";
        escape.canonicalOverride = route.getFirst();
        field("activeNavigationCommandId").set(client, "explore");
        field("nav3dDigCommandId").set(client, "explore");
        field("nav3dCollectRoute").set(client, route);
        field("exploreFrontierCommandId").set(client, "explore");

        client.clearGatherTreeForLifecycle();
        client.clearGatherTreeForLifecycle();

        assertNull(field("activeGatherTreeSearch").get(client));
        assertEquals(route.getFirst(), escape.canonicalOverride);
        assertEquals("explore", field("activeNavigationCommandId").get(client));
        assertEquals("explore", field("exploreFrontierCommandId").get(client));
        assertEquals(route, field("nav3dCollectRoute").get(client));
    }

    private static Field field(String name) throws ReflectiveOperationException {
        Field field = McbotFabricClient.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
