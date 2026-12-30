package com.fastasyncworldedit.core.world.biome;

import com.sk89q.worldedit.world.biome.BiomeType;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Objects;

/**
 * The biomes set in one chunk section. Cells that have not been set are {@code null}.
 * <p>
 * Each cell stores an index into a palette local to the section, so a section needs one byte per cell unless it holds more than 255
 * distinct biomes. Consumers can translate every palette entry once rather than every cell.
 * <p>
 * This class is not thread-safe.
 *
 * @since TODO
 */
public final class BiomeSection {

    private static final int MAX_BYTE_PALETTE_SIZE = 0xFF;
    // Scanning a few references is faster than hashing
    private static final int MAX_SCANNED_PALETTE_SIZE = 8;

    private final BiomeResolution resolution;
    // Exactly one of these is non-null
    private byte @Nullable [] smallIndices;
    private char @Nullable [] largeIndices;
    // Position 0 is never used as index 0 means unset
    private BiomeType[] palette;
    private int paletteSize;
    @Nullable
    private Object2IntOpenHashMap<BiomeType> paletteLookup;
    private int setCount;

    /**
     * Create a section without any biome set.
     *
     * @param resolution the resolution to store biomes at
     * @since TODO
     */
    public BiomeSection(BiomeResolution resolution) {
        this.resolution = Objects.requireNonNull(resolution, "resolution");
        this.smallIndices = new byte[resolution.entriesPerSection()];
        this.palette = new BiomeType[4];
    }

    private BiomeSection(BiomeSection other) {
        this.resolution = other.resolution;
        this.smallIndices = other.smallIndices == null ? null : other.smallIndices.clone();
        this.largeIndices = other.largeIndices == null ? null : other.largeIndices.clone();
        this.palette = other.palette.clone();
        this.paletteSize = other.paletteSize;
        this.paletteLookup = other.paletteLookup == null ? null : other.paletteLookup.clone();
        this.setCount = other.setCount;
    }

    /**
     * Get the resolution biomes are stored at.
     *
     * @return the resolution
     * @since TODO
     */
    public BiomeResolution resolution() {
        return resolution;
    }

    /**
     * Get the biome of a cell.
     *
     * @param index cell index, see {@link BiomeResolution#index(int, int, int)}
     * @return the biome, or null if it is not set
     * @since TODO
     */
    @Nullable
    public BiomeType get(int index) {
        // The palette never has an entry at 0
        return palette[paletteIndex(index)];
    }

    /**
     * Get the biome of the cell containing a block.
     *
     * @param x block x, absolute or section-local
     * @param y block y, absolute or section-local
     * @param z block z, absolute or section-local
     * @return the biome, or null if it is not set
     * @since TODO
     */
    @Nullable
    public BiomeType get(int x, int y, int z) {
        return get(resolution.index(x, y, z));
    }

    /**
     * Set the biome of a cell.
     *
     * @param index cell index, see {@link BiomeResolution#index(int, int, int)}
     * @param biome the biome, or null to unset it
     * @since TODO
     */
    public void set(int index, @Nullable BiomeType biome) {
        int oldValue = paletteIndex(index);
        int newValue = biome == null ? 0 : paletteIndexFor(biome);
        // Read the field again as adding to the palette may have replaced it
        if (smallIndices != null) {
            smallIndices[index] = (byte) newValue;
        } else {
            largeIndices[index] = (char) newValue;
        }
        if (oldValue == 0 && newValue != 0) {
            setCount++;
        } else if (oldValue != 0 && newValue == 0) {
            setCount--;
        }
    }

    /**
     * Set the biome of the cell containing a block.
     *
     * @param x     block x, absolute or section-local
     * @param y     block y, absolute or section-local
     * @param z     block z, absolute or section-local
     * @param biome the biome, or null to unset it
     * @since TODO
     */
    public void set(int x, int y, int z, @Nullable BiomeType biome) {
        set(resolution.index(x, y, z), biome);
    }

    /**
     * Get the number of cells in this section, whether they are set or not.
     *
     * @return number of cells
     * @since TODO
     */
    public int size() {
        return resolution.entriesPerSection();
    }

    /**
     * Get the number of cells that have a biome set.
     *
     * @return number of set cells
     * @since TODO
     */
    public int setCount() {
        return setCount;
    }

    /**
     * Test if no cell has a biome set.
     *
     * @return true if nothing is set
     * @since TODO
     */
    public boolean isEmpty() {
        return setCount == 0;
    }

    /**
     * Test if every cell has a biome set.
     *
     * @return true if everything is set
     * @since TODO
     */
    public boolean isFull() {
        return setCount == size();
    }

    /**
     * Get the number of biomes in the palette. The palette keeps biomes that have been overwritten, so not every entry is
     * necessarily used by a cell.
     *
     * @return number of palette entries
     * @since TODO
     */
    public int paletteSize() {
        return paletteSize;
    }

    /**
     * Get a biome of the palette.
     *
     * @param paletteIndex index from 1 (inclusive) to {@link #paletteSize()} (inclusive)
     * @return the biome
     * @throws IndexOutOfBoundsException if there is no such entry. This includes 0, which means unset
     * @since TODO
     */
    public BiomeType palette(int paletteIndex) {
        if (paletteIndex < 1 || paletteIndex > paletteSize) {
            throw new IndexOutOfBoundsException("Palette index " + paletteIndex + " is not between 1 and " + paletteSize);
        }
        return palette[paletteIndex];
    }

    /**
     * Get the palette index of a cell.
     *
     * @param index cell index, see {@link BiomeResolution#index(int, int, int)}
     * @return index usable with {@link #palette(int)}, or 0 if the cell is not set
     * @since TODO
     */
    public int paletteIndex(int index) {
        return smallIndices != null ? smallIndices[index] & 0xFF : largeIndices[index];
    }

    /**
     * Create an independent copy.
     *
     * @return the copy
     * @since TODO
     */
    public BiomeSection copy() {
        return new BiomeSection(this);
    }

    private int paletteIndexFor(BiomeType biome) {
        if (paletteLookup != null) {
            int existing = paletteLookup.getInt(biome);
            if (existing != 0) {
                return existing;
            }
        } else {
            for (int i = 1; i <= paletteSize; i++) {
                if (palette[i] == biome) {
                    return i;
                }
            }
        }
        return addToPalette(biome);
    }

    private int addToPalette(BiomeType biome) {
        int added = ++paletteSize;
        if (added == palette.length) {
            palette = Arrays.copyOf(palette, palette.length * 2);
        }
        palette[added] = biome;
        if (paletteLookup != null) {
            paletteLookup.put(biome, added);
        } else if (added > MAX_SCANNED_PALETTE_SIZE) {
            paletteLookup = new Object2IntOpenHashMap<>();
            for (int i = 1; i <= added; i++) {
                paletteLookup.put(palette[i], i);
            }
        }
        if (added > MAX_BYTE_PALETTE_SIZE && smallIndices != null) {
            char[] upgraded = new char[smallIndices.length];
            for (int i = 0; i < upgraded.length; i++) {
                upgraded[i] = (char) (smallIndices[i] & 0xFF);
            }
            largeIndices = upgraded;
            smallIndices = null;
        }
        return added;
    }

}
