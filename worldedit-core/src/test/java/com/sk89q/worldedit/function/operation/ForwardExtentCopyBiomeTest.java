package com.sk89q.worldedit.function.operation;

import com.fastasyncworldedit.core.world.biome.BiomeResolution;
import com.fastasyncworldedit.core.world.biome.BiomeTestSupport;
import com.sk89q.worldedit.extension.platform.Platform;
import com.sk89q.worldedit.extent.Extent;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.math.transform.AffineTransform;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.util.test.ResourceLockKeys;
import com.sk89q.worldedit.world.biome.BiomeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock(ResourceLockKeys.WORLDEDIT_PLATFORM)
class ForwardExtentCopyBiomeTest {

    private final BiomeType inside = BiomeTestSupport.biome("minecraft:plains");
    private final BiomeType outside = BiomeTestSupport.biome("minecraft:desert");
    private final Map<BlockVector3, BiomeType> written = new HashMap<>();
    private Platform platform;
    private Extent destination;

    @BeforeEach
    void setUp() {
        platform = BiomeTestSupport.registerPlatform(BiomeResolution.QUART);
        destination = mock();
        when(destination.setBlock(any(BlockVector3.class), any())).thenReturn(true);
        when(destination.setBlock(anyInt(), anyInt(), anyInt(), any())).thenReturn(true);
        when(destination.setBiome(any(BlockVector3.class), any())).thenAnswer(call -> {
            written.put(call.<BlockVector3>getArgument(0).toImmutable(), call.getArgument(1));
            return true;
        });
    }

    @AfterEach
    void tearDown() {
        BiomeTestSupport.unregisterPlatform(platform);
        BiomeTestSupport.useResolution(null);
    }

    private Extent source(CuboidRegion filled) {
        Extent source = mock();
        when(source.fullySupports3DBiomes()).thenReturn(true);
        when(source.getBiome(any(BlockVector3.class)))
                .thenAnswer(call -> filled.contains(call.<BlockVector3>getArgument(0)) ? inside : outside);
        return source;
    }

    @Test
    void offAxisCopyReadsBiomesWhereItReadsBlocks() {
        CuboidRegion region = new CuboidRegion(BlockVector3.at(20, 0, 20), BlockVector3.at(28, 0, 28));
        // Rounding might reach the neighbouring block
        CuboidRegion filled = new CuboidRegion(BlockVector3.at(19, -1, 19), BlockVector3.at(29, 1, 29));
        BlockVector3 from = BlockVector3.at(10, 0, 10);
        ForwardExtentCopy copy = new ForwardExtentCopy(source(filled), region, from, destination, BlockVector3.at(100, 0, 100));
        copy.setTransform(new AffineTransform().rotateY(45));
        copy.setCopyingBiomes(true);
        copy.setCopyingEntities(false);
        Operations.completeBlindly(copy);

        assertEquals(Set.of(inside), Set.copyOf(written.values()));
    }

    @ParameterizedTest
    @CsvSource({"QUART, 8", "BLOCK, 512"})
    void affectedBiomesAreCountedInCells(BiomeResolution resolution, int cells) {
        BiomeTestSupport.useResolution(resolution);
        CuboidRegion region = new CuboidRegion(BlockVector3.at(0, 0, 0), BlockVector3.at(7, 7, 7));
        ForwardExtentCopy copy = new ForwardExtentCopy(source(region), region, destination, BlockVector3.at(100, 0, 100));
        copy.setCopyingBiomes(true);
        copy.setCopyingEntities(false);
        Operations.completeBlindly(copy);

        assertEquals(512 + cells, copy.getAffected());
    }

}
