/*
 * WorldEdit, a Minecraft world manipulation toolkit
 * Copyright (C) sk89q <http://www.sk89q.com>
 * Copyright (C) WorldEdit team and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.fastasyncworldedit.bukkit.nms;

import com.sk89q.worldedit.internal.util.LogManagerCompat;
import com.sk89q.worldedit.world.biome.BiomeCategory;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.generation.ConfiguredFeatureType;
import com.sk89q.worldedit.world.generation.StructureType;
import com.sk89q.worldedit.world.generation.TreeType;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.WritableRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.AquaticFeatures;
import net.minecraft.data.worldgen.features.CaveFeatures;
import net.minecraft.data.worldgen.features.EndFeatures;
import net.minecraft.data.worldgen.features.NetherFeatures;
import net.minecraft.data.worldgen.features.PileFeatures;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.data.worldgen.features.VegetationFeatures;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.feature.CoralTreeFeature;
import net.minecraft.world.level.levelgen.feature.FallenTreeFeature;
import net.minecraft.world.level.levelgen.feature.TreeFeature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.apache.logging.log4j.Logger;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.util.CraftNamespacedKey;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Fills the WorldEdit registries from the registries of the running server.
 */
final class RegistryInitializer {

    private static final Logger LOGGER = LogManagerCompat.getLogger();

    private RegistryInitializer() {
    }

    static void registerAll() {
        DedicatedServer server = ((CraftServer) Bukkit.getServer()).getServer();
        // Biomes
        for (Identifier name : server.registryAccess().lookupOrThrow(Registries.BIOME).keySet()) {
            if (BiomeType.REGISTRY.get(name.toString()) == null) {
                BiomeType.REGISTRY.register(name.toString(), new BiomeType(name.toString()));
            }
        }

        registerWorldGenTypes();

        // Trees
        Registry<PlacedFeature> placedFeatureRegistry = server.registryAccess().lookupOrThrow(Registries.PLACED_FEATURE);
        for (Identifier name : placedFeatureRegistry.keySet()) {
            // Do some hackery to make sure this is a tree
            var underlyingFeature = FeatureCompat.typeOf(placedFeatureRegistry.getValue(name));
            if (underlyingFeature instanceof TreeFeature || underlyingFeature instanceof FallenTreeFeature || underlyingFeature instanceof CoralTreeFeature) {
                String key = name.toString();
                if (TreeType.REGISTRY.get(key) == null) {
                    TreeType.REGISTRY.register(key, new TreeType(key));
                }
            }
        }

        // BiomeCategories
        Registry<Biome> biomeRegistry = server.registryAccess().lookupOrThrow(Registries.BIOME);
        biomeRegistry.getTags().forEach(tag -> {
            String key = tag.key().location().toString();
            if (BiomeCategory.REGISTRY.get(key) == null) {
                BiomeCategory.REGISTRY.register(key, new BiomeCategory(
                        key,
                        () -> biomeRegistry.get(tag.key())
                                .stream()
                                .flatMap(HolderSet.Named::stream)
                                .map(Holder::value)
                                .map(RegistryInitializer::adapt)
                                .collect(Collectors.toSet()))
                );
            }
        });
    }

    /**
     * Register features and structures. Data packs are loaded late, so this is called again once they are.
     */
    static void registerWorldGenTypes() {
        RegistryAccess registryAccess = MinecraftServer.getServer().registryAccess();

        Set<String> faceFeatures = featuresPlacedOnFace();
        for (Identifier name : FeatureCompat.ids(registryAccess)) {
            String id = name.toString();
            if (ConfiguredFeatureType.REGISTRY.get(id) == null) {
                ConfiguredFeatureType.REGISTRY.register(id, new ConfiguredFeatureType(id, faceFeatures.contains(id)));
            }
        }

        // Structures
        for (Identifier name : registryAccess.lookupOrThrow(Registries.STRUCTURE).keySet()) {
            if (StructureType.REGISTRY.get(name.toString()) == null) {
                StructureType.REGISTRY.register(name.toString(), new StructureType(name.toString()));
            }
        }
    }

    /**
     * Features that generate next to the block they are placed on, not inside of it.
     */
    private static Set<String> featuresPlacedOnFace() {
        Set<String> ids = Stream.of(AquaticFeatures.class, PileFeatures.class, TreeFeatures.class, VegetationFeatures.class)
                .flatMap(c -> Arrays.stream(c.getFields()))
                .filter(f -> Modifier.isStatic(f.getModifiers()) && f.getType() == ResourceKey.class)
                .map(f -> {
                    try {
                        return ((ResourceKey<?>) f.get(null)).identifier().toString();
                    } catch (IllegalAccessException e) {
                        throw new IllegalStateException("Public field " + f + " is not accessible", e);
                    }
                })
                .collect(Collectors.toSet());
        Stream.of(
                CaveFeatures.DRIPSTONE_CLUSTER,
                CaveFeatures.LARGE_DRIPSTONE,
                CaveFeatures.POINTED_DRIPSTONE,
                CaveFeatures.GLOW_LICHEN,
                CaveFeatures.CAVE_VINE,
                CaveFeatures.CAVE_VINE_IN_MOSS,
                CaveFeatures.MOSS_VEGETATION,
                CaveFeatures.DRIPLEAF,
                EndFeatures.CHORUS_PLANT,
                EndFeatures.END_PLATFORM,
                NetherFeatures.SMALL_BASALT_COLUMNS,
                NetherFeatures.LARGE_BASALT_COLUMNS,
                NetherFeatures.GLOWSTONE_EXTRA
        ).map(key -> key.identifier().toString()).forEach(ids::add);
        return ids;
    }

    private static BiomeType adapt(Biome biome) {
        var mcBiome = ((CraftServer) Bukkit.getServer()).getServer().registryAccess().lookupOrThrow(Registries.BIOME).getKey(biome);
        if (mcBiome == null) {
            return null;
        }
        return BiomeType.REGISTRY.get(mcBiome.toString());
    }

    static Iterable<NamespacedKey> biomeKeys() {
        WritableRegistry<Biome> biomeRegistry = (WritableRegistry<Biome>) ((CraftServer) Bukkit.getServer())
                .getServer()
                .registryAccess()
                .lookupOrThrow(Registries.BIOME);
        List<Identifier> keys = biomeRegistry.stream()
                .map(biomeRegistry::getKey).filter(Objects::nonNull).toList();
        List<NamespacedKey> namespacedKeys = new ArrayList<>();
        for (Identifier key : keys) {
            try {
                namespacedKeys.add(CraftNamespacedKey.fromMinecraft(key));
            } catch (IllegalArgumentException e) {
                LOGGER.error("Error converting biome key {}", key.toString(), e);
            }
        }
        return namespacedKeys;
    }

    static int biomeId(BiomeType biomeType) {
        final Registry<Biome> registry = MinecraftServer
                .getServer()
                .registryAccess()
                .lookupOrThrow(Registries.BIOME);
        Identifier resourceLocation = Identifier.tryParse(biomeType.id());
        Biome biome = registry.getValue(resourceLocation);
        return registry.getId(biome);
    }

    static Collection<String> defaultBlockStates() {
        ArrayList<String> states = new ArrayList<>();
        for (final Block block : BuiltInRegistries.BLOCK) {
            states.add(block.defaultBlockState().asBlockData().getAsString());
        }
        return states;
    }

}
