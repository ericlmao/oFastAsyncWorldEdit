package com.fastasyncworldedit.bukkit.nms;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.RetroGen;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Methods of {@link PaperweightChunkAccessProxy} whose signature depends on the Minecraft version.
 */
abstract class ChunkAccessCompat extends ChunkAccess {

    ChunkAccess parent;

    /**
     * For proxies that are allocated without running a constructor.
     */
    @SuppressWarnings("DataFlowIssue")
    ChunkAccessCompat() {
        super(null, null, null, null, -1, null, null);
        throw new IllegalStateException("Cannot be instantiated");
    }

    /**
     * This override is the reason for the proxy to exist.
     */
    @Override
    public void markPosForPostProcessing(final @Nonnull BlockPos pos) {
        // Do nothing
    }

    @Override
    public void incrementInhabitedTime() {
        parent.incrementInhabitedTime();
    }

    @Override
    public @Nonnull Holder<Biome> getBiome(final int x, final int y, final int z) {
        return parent.getBiome(x, y, z);
    }

    @Override
    public void fillBiomes(final @Nonnull BiomeResolver resolver) {
        parent.fillBiomes(resolver);
    }

    @Override
    public @Nullable RetroGen getRetroGen() {
        return parent.getRetroGen();
    }

}
