package com.fastasyncworldedit.core.extent.clipboard;

import com.fastasyncworldedit.core.nbt.FaweCompoundTag;
import com.fastasyncworldedit.core.world.biome.BiomeResolution;
import com.fastasyncworldedit.core.world.biome.BiomeTestSupport;
import com.sk89q.worldedit.extension.platform.Platform;
import com.sk89q.worldedit.math.BlockVector3;
import org.enginehub.linbus.tree.LinCompoundTag;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DiskOptimizedClipboardHeaderTest {

    @TempDir
    private File folder;
    private Platform platform;

    @BeforeEach
    void setUp() {
        platform = BiomeTestSupport.registerPlatform(BiomeResolution.QUART);
    }

    @AfterEach
    void tearDown() {
        BiomeTestSupport.unregisterPlatform(platform);
        BiomeTestSupport.useResolution(null);
    }

    @Test
    void positionsFarFromTheCenterSurviveAReload() {
        BlockVector3 offset = BlockVector3.at(40_000, -64, -29_999_984);
        BlockVector3 origin = offset.add(70_000, 5, -3);
        DiskOptimizedClipboard clipboard = new DiskOptimizedClipboard(BlockVector3.at(2, 2, 2), new File(folder, "far.bd"));
        clipboard.setOffset(offset);
        clipboard.setOrigin(origin);
        clipboard.close();

        DiskOptimizedClipboard loaded = DiskOptimizedClipboard.loadFromFile(clipboard.getFile());
        try {
            // Files store the origin relative to the offset
            assertEquals(origin.subtract(offset), loaded.getOrigin());
            assertEquals(offset, loaded.offset);
        } finally {
            loaded.close();
        }
    }

    @Test
    void moreTilesThanACharCanCountSurviveAReload() {
        int tiles = 70_000;
        DiskOptimizedClipboard clipboard = new DiskOptimizedClipboard(BlockVector3.at(100, 7, 100), new File(folder, "tiles.bd"));
        FaweCompoundTag tag = FaweCompoundTag.of(LinCompoundTag.builder().putString("id", "minecraft:chest").build());
        for (int i = 0; i < tiles; i++) {
            clipboard.tile(i % 100, i / 10_000, i / 100 % 100, tag);
        }
        clipboard.close();

        DiskOptimizedClipboard loaded = DiskOptimizedClipboard.loadFromFile(clipboard.getFile());
        try {
            assertEquals(tiles, loaded.getTileEntities().size());
        } finally {
            loaded.close();
        }
    }

}
