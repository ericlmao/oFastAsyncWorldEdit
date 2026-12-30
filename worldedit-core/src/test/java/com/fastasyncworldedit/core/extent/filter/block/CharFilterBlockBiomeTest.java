package com.fastasyncworldedit.core.extent.filter.block;

import com.fastasyncworldedit.core.queue.Filter;
import com.fastasyncworldedit.core.queue.implementation.blocks.CharGetBlocks;
import com.fastasyncworldedit.core.queue.implementation.blocks.CharSetBlocks;
import com.fastasyncworldedit.core.world.biome.BiomeResolution;
import com.fastasyncworldedit.core.world.biome.BiomeTestSupport;
import com.sk89q.worldedit.extent.Extent;
import com.sk89q.worldedit.function.mask.BiomeMask;
import com.sk89q.worldedit.world.biome.BiomeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Execution(ExecutionMode.SAME_THREAD)
class CharFilterBlockBiomeTest {

    private static final int[] LAYERS = {-4, -1, 0, 1, 4};

    @AfterEach
    void forgetResolution() {
        BiomeTestSupport.useResolution(null);
    }

    @ParameterizedTest
    @EnumSource(BiomeResolution.class)
    void biomeMaskAndSetBiomeUseAbsoluteHeight(BiomeResolution resolution) {
        BiomeTestSupport.useResolution(resolution);
        BiomeType deep = BiomeTestSupport.biome("fawe_test:deep");
        BiomeType high = BiomeTestSupport.biome("fawe_test:high");
        BiomeType target = BiomeTestSupport.biome("fawe_test:target");

        // The biome changes in the middle of a section above y=15
        CharGetBlocks get = mock();
        when(get.getBiomeType(anyInt(), anyInt(), anyInt())).thenAnswer(call -> call.<Integer>getArgument(1) < 72 ? deep : high);
        when(get.getMinSectionPosition()).thenReturn(-4);
        when(get.getMaxSectionPosition()).thenReturn(19);

        BiomeMask mask = new BiomeMask(mock(Extent.class), high);
        CharFilterBlock block = new CharFilterBlock(mock(Extent.class));
        block.initChunk(3, -2);
        CharSetBlocks set = CharSetBlocks.newInstance(3, -2);
        try {
            int[] matched = {0};
            Filter filter = new Filter() {
                @Override
                public void applyBlock(FilterBlock filterBlock) {
                    assertSame(filterBlock.y() < 72 ? deep : high, filterBlock.getBiome());
                    if (mask.test(filterBlock)) {
                        matched[0]++;
                        filterBlock.setBiome(target);
                    }
                }
            };
            for (int layer : LAYERS) {
                block.initLayer(get, set, layer);
                block.filter(filter);
            }
            assertEquals(8 * 256, matched[0]);
            for (int y = -64; y < 80; y++) {
                if (y < 72) {
                    assertNull(set.getBiomeType(5, y, 9), "y=" + y);
                } else {
                    assertSame(target, set.getBiomeType(5, y, 9), "y=" + y);
                }
            }
        } finally {
            set.recycle();
        }
    }

}
