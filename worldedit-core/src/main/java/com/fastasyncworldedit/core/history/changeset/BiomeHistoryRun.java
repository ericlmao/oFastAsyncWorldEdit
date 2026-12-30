package com.fastasyncworldedit.core.history.changeset;

import com.fastasyncworldedit.core.world.biome.BiomeResolution;
import com.sk89q.worldedit.world.biome.BiomeType;
import org.jetbrains.annotations.Nullable;

/**
 * The same biome change applied to consecutive cells of one chunk section, in the order defined by
 * {@link BiomeResolution#index(int, int, int)}.
 *
 * @param resolution size of the cells
 * @param x          block x of the origin of the first cell
 * @param y          block y of the origin of the first cell
 * @param z          block z of the origin of the first cell
 * @param length     number of cells
 * @param from       previous biome, null if it is not known
 * @param to         new biome, null if it is not known
 */
record BiomeHistoryRun(
        BiomeResolution resolution,
        int x,
        int y,
        int z,
        int length,
        @Nullable BiomeType from,
        @Nullable BiomeType to
) {

}
