package com.mcbot.fabricclient;

import io.github.vasilisdragon.voxel.VoxelCell;
import io.github.vasilisdragon.voxel.VoxelPerception;
import java.util.HashSet;
import java.util.Set;

final class TestVoxelWorld implements VoxelPerception {
    private final int minX;
    private final int maxX;
    private final int minY;
    private final int maxY;
    private final int minZ;
    private final int maxZ;
    final Set<VoxelCell> solid = new HashSet<>();
    private final Set<VoxelCell> hazards = new HashSet<>();

    TestVoxelWorld(int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        this.minX = minX;
        this.maxX = maxX;
        this.minY = minY;
        this.maxY = maxY;
        this.minZ = minZ;
        this.maxZ = maxZ;
    }

    void floor(int minX, int maxX, int minZ, int maxZ, int y) {
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                support(x, y, z);
            }
        }
    }

    void support(int x, int y, int z) {
        solid.add(new VoxelCell(x, y, z));
    }

    void hazard(int x, int y, int z) {
        hazards.add(new VoxelCell(x, y, z));
    }

    @Override
    public int minX() {
        return minX;
    }

    @Override
    public int maxX() {
        return maxX;
    }

    @Override
    public int minY() {
        return minY;
    }

    @Override
    public int maxY() {
        return maxY;
    }

    @Override
    public int minZ() {
        return minZ;
    }

    @Override
    public int maxZ() {
        return maxZ;
    }

    @Override
    public boolean isSolid(int x, int y, int z) {
        return solid.contains(new VoxelCell(x, y, z));
    }

    @Override
    public boolean isHazard(int x, int y, int z) {
        return hazards.contains(new VoxelCell(x, y, z));
    }
}
