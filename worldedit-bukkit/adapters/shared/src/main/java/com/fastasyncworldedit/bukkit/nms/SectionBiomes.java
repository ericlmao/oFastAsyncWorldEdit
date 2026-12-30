package com.fastasyncworldedit.bukkit.nms;

import com.fastasyncworldedit.core.world.biome.BiomeSection;
import com.sk89q.worldedit.bukkit.WorldEditPlugin;
import com.sk89q.worldedit.bukkit.adapter.BukkitImplAdapter;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.biome.BiomeTypes;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMap;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.PalettedContainerRO;

import javax.annotation.Nullable;

/**
 * Converts between FAWE's {@link BiomeSection} and the biome containers of chunk sections.
 * <p>
 * The coordinates of a biome container are cells of the server's
 * {@link com.fastasyncworldedit.core.world.biome.BiomeResolution}, so this works for every resolution without a version check.
 */
final class SectionBiomes {

    private SectionBiomes() {
    }

    static BiomeType adapt(Holder<Biome> biome, LevelAccessor levelAccessor) {
        final Registry<Biome> biomeRegistry = levelAccessor.registryAccess().lookupOrThrow(Registries.BIOME);
        final int id = biomeRegistry.getId(biome.value());
        if (id < 0) {
            // this shouldn't be the case, but other plugins can be weird
            return BiomeTypes.OCEAN;
        }
        return BiomeTypes.getLegacy(id);
    }

    /**
     * @param x block position, may be absolute. Same for the others.
     */
    static BiomeType get(PalettedContainerRO<Holder<Biome>> container, int x, int y, int z, LevelAccessor level) {
        int shift = BiomeCompat.RESOLUTION.shift();
        return adapt(container.get((x & 15) >> shift, (y & 15) >> shift, (z & 15) >> shift), level);
    }

    /**
     * Create a container for a section that does not exist yet. Cells without a biome keep the default biome of the server.
     */
    static PalettedContainer<Holder<Biome>> create(
            @Nullable BiomeSection biomes,
            PalettedContainerFactory factory,
            IdMap<Holder<Biome>> biomeRegistry
    ) {
        PalettedContainer<Holder<Biome>> container = factory.createForBiomes();
        if (biomes != null) {
            write(container, biomes, biomeRegistry);
        }
        return container;
    }

    /**
     * Copy a container and apply the given biomes to the copy. Cells FAWE does not set keep their biome.
     */
    static PalettedContainer<Holder<Biome>> withChanges(
            PalettedContainerRO<Holder<Biome>> current,
            BiomeSection biomes,
            IdMap<Holder<Biome>> biomeRegistry
    ) {
        PalettedContainer<Holder<Biome>> container = current.copy();
        write(container, biomes, biomeRegistry);
        return container;
    }

    /**
     * @param container container to write to. Must not be visible to other threads, as this skips its threading checks.
     */
    private static void write(
            PalettedContainer<Holder<Biome>> container,
            BiomeSection biomes,
            IdMap<Holder<Biome>> biomeRegistry
    ) {
        BukkitImplAdapter<?> adapter = WorldEditPlugin.getInstance().getBukkitImplAdapter();
        // Resolve each distinct biome once, not once per cell. Index 0 stands for "not set".
        @SuppressWarnings("unchecked")
        Holder<Biome>[] palette = new Holder[biomes.paletteSize() + 1];
        for (int i = 1; i < palette.length; i++) {
            palette[i] = biomeRegistry.byId(adapter.getInternalBiomeId(biomes.palette(i)));
        }
        int size = biomes.resolution().size();
        for (int y = 0, index = 0; y < size; y++) {
            for (int z = 0; z < size; z++) {
                for (int x = 0; x < size; x++, index++) {
                    Holder<Biome> biome = palette[biomes.paletteIndex(index)];
                    if (biome != null) {
                        container.getAndSetUnchecked(x, y, z, biome);
                    }
                }
            }
        }
    }

}
