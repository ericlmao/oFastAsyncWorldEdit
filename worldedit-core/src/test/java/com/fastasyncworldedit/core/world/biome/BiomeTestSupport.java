package com.fastasyncworldedit.core.world.biome;

import com.fastasyncworldedit.util.StubPlatform;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.event.platform.PlatformsRegisteredEvent;
import com.sk89q.worldedit.extension.platform.Platform;
import com.sk89q.worldedit.world.biome.BiomeType;
import org.jetbrains.annotations.Nullable;

/**
 * Registers biomes and switches the biome resolution for unit tests. As both are global, tests using this must not run
 * concurrently.
 */
public final class BiomeTestSupport {

    private BiomeTestSupport() {
    }

    /**
     * Get a biome, registering it if needed.
     */
    public static synchronized BiomeType biome(String id) {
        BiomeType existing = BiomeType.REGISTRY.getMap().get(id);
        return existing != null ? existing : BiomeType.REGISTRY.register(id, new BiomeType(id));
    }

    /**
     * Get the given number of distinct biomes.
     */
    public static BiomeType[] biomes(int count) {
        BiomeType[] biomes = new BiomeType[count];
        for (int i = 0; i < count; i++) {
            biomes[i] = biome("fawe_test:biome_" + i);
        }
        return biomes;
    }

    /**
     * Act as a server with the given resolution. Null asks the platform again on next use.
     */
    public static void useResolution(@Nullable BiomeResolution resolution) {
        BiomeResolution.setCurrent(resolution);
    }

    /**
     * Register a platform. Callers have to unregister it.
     */
    public static Platform registerPlatform(BiomeResolution resolution) {
        Platform platform = new StubPlatform() {
            @Override
            public BiomeResolution getBiomeResolution() {
                return resolution;
            }
        };
        WorldEdit.getInstance().getPlatformManager().register(platform);
        WorldEdit.getInstance().getEventBus().post(new PlatformsRegisteredEvent());
        return platform;
    }

    public static void unregisterPlatform(Platform platform) {
        WorldEdit.getInstance().getPlatformManager().unregister(platform);
    }

}
