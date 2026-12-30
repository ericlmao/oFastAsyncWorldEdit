package com.fastasyncworldedit.bukkit.nms;

import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import org.bukkit.craftbukkit.util.BlockStateListPopulator;

import javax.annotation.Nonnull;

/**
 * Biome lookup of {@link FaweBlockStateListPopulator}.
 */
abstract class PopulatorCompat extends BlockStateListPopulator {

    final ServerLevel world;

    PopulatorCompat(ServerLevel world) {
        super(world);
        this.world = world;
    }

    @Override
    @Nonnull
    public Holder<Biome> getUncachedBiome(final int x, final int y, final int z) {
        return world.getUncachedBiome(x, y, z);
    }

}
