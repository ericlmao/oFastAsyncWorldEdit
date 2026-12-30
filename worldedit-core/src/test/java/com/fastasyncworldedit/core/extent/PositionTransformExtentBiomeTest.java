package com.fastasyncworldedit.core.extent;

import com.fastasyncworldedit.core.world.biome.BiomeTestSupport;
import com.sk89q.worldedit.extent.Extent;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.math.transform.AffineTransform;
import com.sk89q.worldedit.world.biome.BiomeType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PositionTransformExtentBiomeTest {

    private final BiomeType biome = BiomeTestSupport.biome("minecraft:plains");
    private final Extent parent = mock();

    @Test
    void positionTransformAppliesToAllBiomeMethods() {
        PositionTransformExtent extent = new PositionTransformExtent(parent, new AffineTransform().scale(2));
        extent.setOrigin(BlockVector3.at(10, 10, 10));
        when(parent.getBiome(BlockVector3.at(12, 14, 16))).thenReturn(biome);
        when(parent.getBiomeType(12, 14, 16)).thenReturn(biome);

        assertSame(biome, extent.getBiome(BlockVector3.at(11, 12, 13)));
        assertSame(biome, extent.getBiomeType(11, 12, 13));
        extent.setBiome(BlockVector3.at(11, 12, 13), biome);
        verify(parent).setBiome(BlockVector3.at(12, 14, 16), biome);
        extent.setBiome(11, 12, 13, biome);
        verify(parent).setBiome(12, 14, 16, biome);
    }

}
