package com.fastasyncworldedit.core.extent.clipboard;

import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.biome.BiomeTypes;
import org.jetbrains.annotations.ApiStatus;

/**
 * Helper for clipboards in which not every position has a biome, e.g. as a mask was used to copy.
 *
 * @since TODO
 */
@ApiStatus.Internal
public final class ClipboardBiomes {

    private ClipboardBiomes() {
    }

    /**
     * Get the biome at a position for formats that require one everywhere.
     *
     * @param clipboard the clipboard
     * @param position  the position
     * @return the biome, or ocean if the position has none
     * @since TODO
     */
    public static BiomeType getOrDefault(Clipboard clipboard, BlockVector3 position) {
        BiomeType biome = clipboard.getBiome(position);
        return biome == null ? BiomeTypes.OCEAN : biome;
    }

}
