package com.fastasyncworldedit.core.queue.implementation.blocks;

import com.fastasyncworldedit.core.queue.IChunkSet;
import com.fastasyncworldedit.core.world.biome.BiomeResolution;
import com.fastasyncworldedit.core.world.biome.BiomeSection;
import com.fastasyncworldedit.core.world.biome.BiomeTestSupport;
import com.sk89q.worldedit.world.biome.BiomeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Execution(ExecutionMode.SAME_THREAD)
class ChunkSetBiomeTest {

    @AfterEach
    void forgetResolution() {
        BiomeTestSupport.useResolution(null);
    }

    @ParameterizedTest
    @EnumSource(BiomeResolution.class)
    void charSetBlocksReadsWhatWasWritten(BiomeResolution resolution) {
        BiomeTestSupport.useResolution(resolution);
        CharSetBlocks set = CharSetBlocks.newInstance(0, 0);
        try {
            roundTripsEveryPosition(set, resolution);
        } finally {
            set.recycle();
        }
    }

    @ParameterizedTest
    @EnumSource(BiomeResolution.class)
    void threadUnsafeCharBlocksReadsWhatWasWritten(BiomeResolution resolution) {
        BiomeTestSupport.useResolution(resolution);
        CharSetBlocks set = CharSetBlocks.newInstance(0, 0);
        try {
            roundTripsEveryPosition(set.createCopy(), resolution);
        } finally {
            set.recycle();
        }
    }

    private static void roundTripsEveryPosition(IChunkSet set, BiomeResolution resolution) {
        int cells = resolution.entriesPerSection();
        // Distinct per cell on QUART, so that any two cells sharing an index are noticed
        BiomeType[] biomes = BiomeTestSupport.biomes(67);
        for (int y = -16; y < 32; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    set.setBiome(x, y, z, biomes[((y >> 4) * cells + resolution.index(x, y, z) + 2 * cells) % 67]);
                }
            }
        }
        for (int y = -16; y < 32; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    assertSame(
                            biomes[((y >> 4) * cells + resolution.index(x, y, z) + 2 * cells) % 67],
                            set.getBiomeType(x, y, z)
                    );
                }
            }
        }
    }

    @ParameterizedTest
    @EnumSource(BiomeResolution.class)
    void onlyTouchedCellsAndSectionsAreSet(BiomeResolution resolution) {
        BiomeTestSupport.useResolution(resolution);
        BiomeType[] biomes = BiomeTestSupport.biomes(3);
        CharSetBlocks set = CharSetBlocks.newInstance(0, 0);
        try {
            set.setBiome(2, 70, 5, biomes[0]);
            // Growing in both directions must not create sections in between
            set.setBiome(1, -33, 1, biomes[1]);
            set.setBiome(3, 260, 3, biomes[2]);
            assertSets(set, resolution, biomes);
            ThreadUnsafeCharBlocks copy = set.createCopy();
            assertSets(copy, resolution, biomes);
            copy.setBiome(0, -64, 0, biomes[0]);
            assertTrue(copy.hasBiomes(-4));
            assertSets(copy, resolution, biomes);
            assertFalse(set.hasBiomes(-4), "a copy is independent");
        } finally {
            set.recycle();
        }
    }

    private static void assertSets(IChunkSet set, BiomeResolution resolution, BiomeType[] biomes) {
        BiomeSection[] sections = set.getBiomes();
        assertNotNull(sections);
        for (int layer = -3; layer <= 16; layer++) {
            boolean touched = layer == -3 || layer == 4 || layer == 16;
            assertEquals(touched, set.hasBiomes(layer), "layer " + layer);
            BiomeSection section = sections[layer - set.getMinSectionPosition()];
            if (touched) {
                assertSame(resolution, section.resolution());
                assertEquals(1, section.setCount());
            } else {
                assertNull(section);
            }
        }
        assertSame(biomes[0], set.getBiomeType(2, 70, 5));
        assertSame(biomes[1], set.getBiomeType(1, -33, 1));
        assertSame(biomes[2], set.getBiomeType(3, 260, 3));
        BiomeType neighbour = set.getBiomeType(1, 70, 5);
        assertSame(resolution == BiomeResolution.QUART ? biomes[0] : null, neighbour);
        assertNull(set.getBiomeType(2, 74, 5));
    }

    @ParameterizedTest
    @EnumSource(BiomeResolution.class)
    void setWithoutBiomes(BiomeResolution resolution) {
        BiomeTestSupport.useResolution(resolution);
        CharSetBlocks set = CharSetBlocks.newInstance(0, 0);
        try {
            ThreadUnsafeCharBlocks copy = set.createCopy();
            assertNull(copy.getBiomes());
            assertFalse(copy.hasBiomes(0));
            assertFalse(copy.hasBiomes(40));
            copy.setBiome(0, 0, 0, null);
            set.setBiome(0, 0, 0, null);
            assertTrue(copy.isEmpty());
            assertTrue(set.isEmpty());
        } finally {
            set.recycle();
        }
    }

}
