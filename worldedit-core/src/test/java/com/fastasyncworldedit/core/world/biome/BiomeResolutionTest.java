package com.fastasyncworldedit.core.world.biome;

import com.sk89q.worldedit.extension.platform.Platform;
import com.sk89q.worldedit.util.test.ResourceLockKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.BitSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock(ResourceLockKeys.WORLDEDIT_PLATFORM)
class BiomeResolutionTest {

    @BeforeEach
    @AfterEach
    void forgetResolution() {
        BiomeTestSupport.useResolution(null);
    }

    @Test
    void dimensions() {
        assertEquals(2, BiomeResolution.QUART.shift());
        assertEquals(4, BiomeResolution.QUART.size());
        assertEquals(4, BiomeResolution.QUART.step());
        assertEquals(64, BiomeResolution.QUART.entriesPerSection());
        assertEquals(0, BiomeResolution.BLOCK.shift());
        assertEquals(16, BiomeResolution.BLOCK.size());
        assertEquals(1, BiomeResolution.BLOCK.step());
        assertEquals(4096, BiomeResolution.BLOCK.entriesPerSection());
    }

    @ParameterizedTest
    @EnumSource(BiomeResolution.class)
    void indexIsBijectiveAndOrdered(BiomeResolution resolution) {
        BitSet origins = new BitSet();
        int expected = 0;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int index = resolution.index(x, y, z);
                    int step = resolution.step();
                    assertEquals(
                            resolution.index(x - x % step, y - y % step, z - z % step),
                            index,
                            "all blocks of a cell share its index"
                    );
                    // absolute coordinates, including negative ones
                    assertEquals(index, resolution.index(x - 48, y - 64, z + 160));
                    if (resolution.isCellOrigin(x, y, z)) {
                        assertEquals(expected++, index, "y, z, x order with x fastest");
                        assertEquals(x, resolution.localX(index));
                        assertEquals(y, resolution.localY(index));
                        assertEquals(z, resolution.localZ(index));
                        origins.set(index);
                    }
                }
            }
        }
        assertEquals(resolution.entriesPerSection(), origins.cardinality());
        assertEquals(resolution.entriesPerSection(), origins.length());
    }

    @Test
    void cellOriginOfNegativeCoordinates() {
        assertEquals(true, BiomeResolution.QUART.isCellOrigin(-4, -64, -8));
        assertEquals(false, BiomeResolution.QUART.isCellOrigin(-4, -63, -8));
        assertEquals(true, BiomeResolution.BLOCK.isCellOrigin(-3, -63, 7));
    }

    @Test
    void cellCounts() {
        assertEquals(0, BiomeResolution.QUART.cellsForBlocks(0));
        assertEquals(1, BiomeResolution.QUART.cellsForBlocks(1));
        assertEquals(1, BiomeResolution.QUART.cellsForBlocks(64));
        assertEquals(2, BiomeResolution.QUART.cellsForBlocks(65));
        assertEquals(1L << 34, BiomeResolution.QUART.cellsForBlocks(1L << 40));
        assertEquals(65, BiomeResolution.BLOCK.cellsForBlocks(65));
        for (int length = 1; length <= 9; length++) {
            assertEquals((length + 3) / 4, BiomeResolution.QUART.clipCells(length));
            assertEquals(length, BiomeResolution.BLOCK.clipCells(length));
        }
    }

    @Test
    void fromShift() {
        assertSame(BiomeResolution.QUART, BiomeResolution.fromShift(2));
        assertSame(BiomeResolution.BLOCK, BiomeResolution.fromShift(0));
        assertNull(BiomeResolution.fromShift(1));
    }

    @Test
    void currentIsNeverGuessed() {
        assertThrows(IllegalStateException.class, BiomeResolution::current);
        // The failure must not be remembered
        Platform platform = BiomeTestSupport.registerPlatform(BiomeResolution.BLOCK);
        try {
            assertSame(BiomeResolution.BLOCK, BiomeResolution.current());
        } finally {
            BiomeTestSupport.unregisterPlatform(platform);
        }
        assertSame(BiomeResolution.BLOCK, BiomeResolution.current(), "a successful answer is remembered");
    }

}
