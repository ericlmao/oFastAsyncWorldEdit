package com.fastasyncworldedit.bukkit.nms;

import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.LevelLightEngine;

import java.util.Arrays;
import java.util.function.Supplier;

/**
 * Light access of one {@link PaperweightGetBlocks}. Takes no locks besides the monitor of the data layer being written, the
 * owner is responsible for calling {@link #reset()} under its own monitor.
 */
final class ChunkLight {

    private final ServerLevel level;
    private final Supplier<LevelChunk> chunk;
    private final int minSectionPosition;
    private final int sectionCount;
    private DataLayer[] blockLight;
    private DataLayer[] skyLight;
    private boolean updated = false;

    ChunkLight(ServerLevel level, Supplier<LevelChunk> chunk, int minSectionPosition, int sectionCount) {
        this.level = level;
        this.chunk = chunk;
        this.minSectionPosition = minSectionPosition;
        this.sectionCount = sectionCount;
        reset();
    }

    /**
     * If light was written since the chunk was wrapped.
     */
    boolean isUpdated() {
        return updated;
    }

    void reset() {
        blockLight = new DataLayer[sectionCount];
        skyLight = new DataLayer[sectionCount];
    }

    int getSky(int x, int y, int z) {
        return get(skyLight, LightLayer.SKY, x, y, z);
    }

    int getBlock(int x, int y, int z) {
        return get(blockLight, LightLayer.BLOCK, x, y, z);
    }

    private int get(DataLayer[] cache, LightLayer type, int x, int y, int z) {
        int section = y >> 4;
        int index = section - minSectionPosition;
        DataLayer dataLayer = cache[index];
        if (dataLayer == null) {
            // Safe enough to assume if it's not created, it's under the sky. Unlikely to be created before lighting is fixed anyway.
            cache[index] = dataLayer = getOrCreate(type, section, (byte) 15);
        }
        return dataLayer.get(x & 15, y & 15, z & 15);
    }

    void set(LightLayer type, char[][] light, int fromSection, int toSection) {
        updated = true;
        for (int i = 0; i <= toSection - fromSection; i++) {
            char[] values = light[i];
            if (values == null) {
                continue;
            }
            DataLayer dataLayer = getOrCreate(type, i + fromSection, type == LightLayer.SKY ? (byte) 15 : (byte) 0);
            synchronized (dataLayer) {
                for (int x = 0; x < 16; x++) {
                    for (int y = 0; y < 16; y++) {
                        for (int z = 0; z < 16; z++) {
                            char value = values[y << 8 | z << 4 | x];
                            if (value < 16) {
                                dataLayer.set(x, y, z, value);
                            }
                        }
                    }
                }
            }
        }
    }

    void remove(int section, boolean sky) {
        clear(LightLayer.BLOCK, section);
        if (sky) {
            clear(LightLayer.SKY, section);
        }
    }

    private void clear(LightLayer type, int section) {
        DataLayer dataLayer = find(type, sectionPos(section));
        if (dataLayer != null) {
            updated = true;
            synchronized (dataLayer) {
                Arrays.fill(dataLayer.getData(), (byte) 0);
            }
        }
    }

    private DataLayer getOrCreate(LightLayer type, int section, byte fill) {
        SectionPos sectionPos = sectionPos(section);
        DataLayer dataLayer = find(type, sectionPos);
        // If the server hasn't generated the section's data layer yet, it will be null
        if (dataLayer == null) {
            byte[] data = new byte[2048];
            Arrays.fill(data, fill);
            dataLayer = new DataLayer(data);
            ((LevelLightEngine) level.getChunkSource().getLightEngine()).queueSectionData(type, sectionPos, dataLayer);
        }
        return dataLayer;
    }

    private DataLayer find(LightLayer type, SectionPos sectionPos) {
        return level.getChunkSource().getLightEngine().getLayerListener(type).getDataLayerData(sectionPos);
    }

    private SectionPos sectionPos(int section) {
        return SectionPos.of(chunk.get().getPos(), section);
    }

}
