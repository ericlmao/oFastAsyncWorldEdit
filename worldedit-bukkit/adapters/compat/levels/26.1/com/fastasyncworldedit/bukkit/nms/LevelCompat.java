package com.fastasyncworldedit.bukkit.nms;

import io.papermc.paper.world.PaperWorldLoader;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Util;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.DebugLevelSource;
import net.minecraft.world.level.levelgen.WorldGenSettings;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.SavedDataStorage;
import org.bukkit.World;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;

import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Base of the levels FAWE creates itself.
 */
abstract class LevelCompat extends ServerLevel {

    /**
     * For levels that are allocated without running a constructor.
     */
    @SuppressWarnings("DataFlowIssue")
    LevelCompat() {
        super(null, null, null, null, null, null, true, 0L, null, true, null, null, null, null, null, null);
        throw new IllegalStateException("Cannot be instantiated");
    }

    LevelCompat(
            MinecraftServer server,
            LevelStorageSource.LevelStorageAccess session,
            WorldGenSettings worldGenSettings,
            ResourceKey<Level> dimension,
            LevelStem stem,
            ResourceKey<LevelStem> stemKey,
            World.Environment environment,
            ChunkGenerator generator,
            BiomeProvider biomeProvider,
            SavedDataStorage dataStorage,
            PaperWorldLoader.LoadedWorldData loadedWorldData
    ) {
        super(
                server,
                Util.backgroundExecutor(),
                session,
                worldGenSettings,
                dimension,
                stem,
                stem.generator() instanceof DebugLevelSource,
                worldGenSettings.options().seed(),
                List.of(),
                false,
                stemKey,
                environment,
                generator,
                biomeProvider,
                dataStorage,
                loadedWorldData
        );
    }

    /**
     * @return biome to generate everywhere, or null to generate the biomes of the level's generator
     */
    @Nullable
    protected Holder<Biome> singleBiome() {
        return null;
    }

    @Override
    @Nonnull
    public Holder<Biome> getUncachedNoiseBiome(int x, int y, int z) {
        Holder<Biome> biome = singleBiome();
        return biome != null ? biome : super.getUncachedNoiseBiome(x, y, z);
    }

}
