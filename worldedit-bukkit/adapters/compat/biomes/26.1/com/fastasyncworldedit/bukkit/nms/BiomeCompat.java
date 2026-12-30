package com.fastasyncworldedit.bukkit.nms;

import com.fastasyncworldedit.core.world.biome.BiomeResolution;

/**
 * Storage of biomes in chunk sections: one biome per 4x4x4 blocks.
 */
final class BiomeCompat {

    static final BiomeResolution RESOLUTION = BiomeResolution.QUART;

    private BiomeCompat() {
    }

}
