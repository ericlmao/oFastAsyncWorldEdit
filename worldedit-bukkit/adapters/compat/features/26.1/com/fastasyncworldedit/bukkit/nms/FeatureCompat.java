package com.fastasyncworldedit.bukkit.nms;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.util.Set;
import javax.annotation.Nullable;

/**
 * Registry of features with their configuration, which is separate from the features themselves.
 */
final class FeatureCompat {

    private FeatureCompat() {
    }

    private static Registry<ConfiguredFeature<?, ?>> registry(RegistryAccess registryAccess) {
        return registryAccess.lookupOrThrow(Registries.CONFIGURED_FEATURE);
    }

    static Set<Identifier> ids(RegistryAccess registryAccess) {
        return registry(registryAccess).keySet();
    }

    /**
     * @return null if there is no such feature
     */
    @Nullable
    static Placer find(RegistryAccess registryAccess, @Nullable Identifier id) {
        ConfiguredFeature<?, ?> feature = registry(registryAccess).getValue(id);
        return feature == null ? null : feature::place;
    }

    static Feature<?> typeOf(PlacedFeature placedFeature) {
        return placedFeature.feature().value().feature();
    }

    interface Placer {

        boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos pos);

    }

}
