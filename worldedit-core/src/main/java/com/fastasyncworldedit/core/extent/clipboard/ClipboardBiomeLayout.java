package com.fastasyncworldedit.core.extent.clipboard;

import com.fastasyncworldedit.core.world.biome.BiomeResolution;

/**
 * Maps block positions relative to the minimum of a clipboard to the index of the biome cell containing them.
 *
 * @param shift   shift to get from block to cell coordinates
 * @param strideZ distance between cells neighbouring along the z axis
 * @param strideY distance between cells neighbouring along the y axis
 * @param size    number of cells to allocate
 */
record ClipboardBiomeLayout(int shift, int strideZ, int strideY, int size) {

    /**
     * Create a layout in which every cell has its own index.
     */
    static ClipboardBiomeLayout of(BiomeResolution resolution, int width, int height, int length) {
        int strideZ = resolution.clipCells(width);
        int strideY = strideZ * resolution.clipCells(length);
        return new ClipboardBiomeLayout(resolution.shift(), strideZ, strideY, strideY * resolution.clipCells(height));
    }

    /**
     * Create the layout used by disk clipboards up to version 2. Different cells share an index unless width and length are
     * multiples of 4. This has to be kept to read biomes from where they were written.
     */
    static ClipboardBiomeLayout legacy(int width, int height, int length) {
        return new ClipboardBiomeLayout(
                BiomeResolution.QUART.shift(),
                width >> 2,
                (width >> 2) * (length >> 2),
                ((height >> 2) + 1) * ((length >> 2) + 1) * ((width >> 2) + 1)
        );
    }

    int index(int x, int y, int z) {
        return (x >> shift) + (y >> shift) * strideY + (z >> shift) * strideZ;
    }

}
