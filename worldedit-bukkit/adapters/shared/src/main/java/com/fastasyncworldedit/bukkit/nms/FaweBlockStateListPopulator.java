package com.fastasyncworldedit.bukkit.nms;

import com.fastasyncworldedit.core.util.MathMan;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import org.jetbrains.annotations.NotNull;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;

final class FaweBlockStateListPopulator extends PopulatorCompat {

    private final Long2ObjectOpenHashMap<PaperweightChunkAccessProxy> chunkProxies = new Long2ObjectOpenHashMap<>();

    FaweBlockStateListPopulator(ServerLevel world) {
        super(world);
    }

    @Override
    public long getSeed() {
        return world.getSeed();
    }

    @Override
    @Nonnull
    public ServerLevel getLevel() {
        return world.getLevel();
    }

    @Override
    @Nonnull
    public DifficultyInstance getCurrentDifficultyAt(final BlockPos pos) {
        return world.getCurrentDifficultyAt(pos);
    }

    @Override
    public MinecraftServer getServer() {
        return world.getServer();
    }

    @Override
    @Nonnull
    public ChunkSource getChunkSource() {
        return world.getChunkSource();
    }

    @Override
    @Nonnull
    public RandomSource getRandom() {
        return world.getRandom();
    }

    @Override
    public void playSound(
            final Entity source,
            final BlockPos pos,
            final SoundEvent sound,
            final SoundSource category,
            final float volume,
            final float pitch
    ) {
        // don't for now
    }

    @Override
    public void addParticle(
            final ParticleOptions parameters,
            final double x,
            final double y,
            final double z,
            final double velocityX,
            final double velocityY,
            final double velocityZ
    ) {
        // definitely don't
    }

    @Override
    public @NotNull List<? extends Player> players() {
        return world.players();
    }

    @Override
    public ChunkAccess getChunk(final int chunkX, final int chunkZ, final ChunkStatus leastStatus, final boolean create) {
        ChunkAccess worldChunk = world.getChunk(chunkX, chunkZ, leastStatus, create);
        return proxy(worldChunk, chunkX, chunkZ);
    }

    @Override
    public int getSeaLevel() {
        return world.getSeaLevel();
    }

    @Override
    public @Nonnull ChunkAccess getChunk(final @Nonnull BlockPos pos) {
        ChunkAccess worldChunk = world.getChunk(pos);
        return proxy(worldChunk, SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
    }

    @Override
    public @Nonnull ChunkAccess getChunk(final int chunkX, final int chunkZ) {
        ChunkAccess worldChunk = world.getChunk(chunkX, chunkZ);
        return proxy(worldChunk, chunkX, chunkZ);
    }

    @Override
    public @Nonnull ChunkAccess getChunk(final int chunkX, final int chunkZ, final @Nonnull ChunkStatus chunkStatus) {
        ChunkAccess worldChunk = world.getChunk(chunkX, chunkZ, chunkStatus);
        return proxy(worldChunk, chunkX, chunkZ);
    }

    @Override
    @Nonnull
    public FeatureFlagSet enabledFeatures() {
        return world.enabledFeatures();
    }

    @Override
    @Nonnull
    public LevelLightEngine getLightEngine() {
        return world.getLightEngine();
    }

    @Nullable
    @Override
    public ChunkAccess getChunkIfLoadedImmediately(final int x, final int z) {
        return world.getChunkIfLoadedImmediately(x, z);
    }

    @Override
    public BlockState getBlockStateIfLoaded(final BlockPos blockposition) {
        return world.getBlockStateIfLoaded(blockposition);
    }

    @Override
    public FluidState getFluidIfLoaded(final BlockPos blockposition) {
        return world.getFluidIfLoaded(blockposition);
    }

    @Override
    @Nonnull
    public WorldBorder getWorldBorder() {
        return world.getWorldBorder();
    }

    @Override
    public boolean setBlock(final BlockPos pos, final BlockState state, final int flags, final int maxUpdateDepth) {
        return world.setBlock(pos, state, flags, maxUpdateDepth);
    }

    @Override
    public boolean removeBlock(final BlockPos pos, final boolean move) {
        return world.removeBlock(pos, move);
    }

    @Override
    public boolean destroyBlock(final BlockPos pos, final boolean drop, final Entity breakingEntity, final int maxUpdateDepth) {
        return world.destroyBlock(pos, drop, breakingEntity, maxUpdateDepth);
    }

    @Override
    @Nonnull
    public BlockState getBlockState(final BlockPos pos) {
        return world.getBlockState(pos);
    }

    @SuppressWarnings("MagicConstant")
    @Override
    public boolean setBlock(final BlockPos pos, final BlockState state, final int flags) {
        return world.setBlock(pos, state, flags);
    }

    private ChunkAccess proxy(ChunkAccess chunk, int chunkX, int chunkZ) {
        PaperweightChunkAccessProxy proxy = chunkProxies.computeIfAbsent(
                MathMan.pairInt(chunkX, chunkZ),
                k -> PaperweightChunkAccessProxy.getInstance()
        );
        proxy.parent = chunk;
        return proxy;
    }

}
