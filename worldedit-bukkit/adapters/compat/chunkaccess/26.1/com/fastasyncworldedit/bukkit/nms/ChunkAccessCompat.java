package com.fastasyncworldedit.bukkit.nms;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.BelowZeroRetrogen;
import net.minecraft.world.level.levelgen.NoiseChunk;

import java.util.function.Function;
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
    public void markPosForPostprocessing(final @Nonnull BlockPos pos) {
        // Do nothing
    }

    @Override
    public void incrementInhabitedTime(final long amount) {
        parent.incrementInhabitedTime(amount);
    }

    @Override
    public @Nonnull NoiseChunk getOrCreateNoiseChunk(
            final @Nonnull Function<ChunkAccess, NoiseChunk> noiseChunkCreator
    ) {
        return parent.getOrCreateNoiseChunk(noiseChunkCreator);
    }

    @Override
    public @Nonnull Holder<Biome> getNoiseBiome(final int x, final int y, final int z) {
        return parent.getNoiseBiome(x, y, z);
    }

    @Override
    public void fillBiomesFromNoise(final @Nonnull BiomeResolver resolver, final @Nonnull Climate.Sampler sampler) {
        parent.fillBiomesFromNoise(resolver, sampler);
    }

    @Override
    public boolean hasAnyStructureReferences() {
        return parent.hasAnyStructureReferences();
    }

    @Override
    public @Nullable BelowZeroRetrogen getBelowZeroRetrogen() {
        return parent.getBelowZeroRetrogen();
    }

}
