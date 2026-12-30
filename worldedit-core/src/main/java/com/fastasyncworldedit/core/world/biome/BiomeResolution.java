package com.fastasyncworldedit.core.world.biome;

import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.extension.platform.Capability;
import com.sk89q.worldedit.extension.platform.NoCapablePlatformException;
import com.sk89q.worldedit.extension.platform.Platform;
import org.jetbrains.annotations.Nullable;

/**
 * The granularity at which the server stores biomes inside a chunk section. A biome <em>cell</em> is the smallest volume that can
 * have its own biome.
 * <p>
 * All coordinates accepted by this class are block coordinates. They may be absolute or local to a chunk section.
 *
 * @since TODO
 */
public enum BiomeResolution {

    /**
     * One biome per 4x4x4 blocks, i.e. 64 per chunk section. Used by Minecraft 26.3 and older.
     *
     * @since TODO
     */
    QUART(2),
    /**
     * One biome per block, i.e. 4096 per chunk section. Used by Minecraft 26.4 and newer.
     *
     * @since TODO
     */
    BLOCK(0);

    private static final int SECTION_BITS = 4;
    private static final int SECTION_MASK = (1 << SECTION_BITS) - 1;

    // Not resolved in a static initialiser on purpose: this class can be loaded before a platform is registered.
    private static volatile BiomeResolution current;

    private final int shift;
    private final int bits;

    BiomeResolution(int shift) {
        this.shift = shift;
        this.bits = SECTION_BITS - shift;
    }

    /**
     * Get the biome resolution of the platform that performs world edits.
     * <p>
     * The answer is remembered once it is known. It is never guessed.
     *
     * @return the resolution used by the server
     * @throws IllegalStateException if no platform capable of world editing is registered yet
     * @since TODO
     */
    public static BiomeResolution current() {
        BiomeResolution resolution = current;
        if (resolution != null) {
            return resolution;
        }
        Platform platform;
        try {
            platform = WorldEdit.getInstance().getPlatformManager().queryCapability(Capability.WORLD_EDITING);
        } catch (NoCapablePlatformException e) {
            throw new IllegalStateException("The biome resolution was requested before a platform was registered", e);
        }
        resolution = platform.getBiomeResolution();
        if (resolution == null) {
            throw new IllegalStateException("Platform " + platform.getPlatformName() + " did not provide a biome resolution");
        }
        current = resolution;
        return resolution;
    }

    /**
     * Replaces the remembered resolution. {@code null} makes the next call to {@link #current()} ask the platform again.
     */
    static void setCurrent(@Nullable BiomeResolution resolution) {
        current = resolution;
    }

    /**
     * Get the resolution with the given {@link #shift()}.
     *
     * @param shift the shift
     * @return the resolution, or null if there is none with that shift
     * @since TODO
     */
    @Nullable
    public static BiomeResolution fromShift(int shift) {
        for (BiomeResolution resolution : values()) {
            if (resolution.shift == shift) {
                return resolution;
            }
        }
        return null;
    }

    /**
     * Get the number of bits a block coordinate is shifted by to get its cell coordinate.
     *
     * @return the shift
     * @since TODO
     */
    public int shift() {
        return shift;
    }

    /**
     * Get the number of cells along one axis of a chunk section.
     *
     * @return cells per section axis
     * @since TODO
     */
    public int size() {
        return 1 << bits;
    }

    /**
     * Get the number of cells in a chunk section.
     *
     * @return cells per section
     * @since TODO
     */
    public int entriesPerSection() {
        return 1 << (3 * bits);
    }

    /**
     * Get the number of blocks along one axis of a cell.
     *
     * @return blocks per cell axis
     * @since TODO
     */
    public int step() {
        return 1 << shift;
    }

    /**
     * Get the index within its chunk section of the cell containing a block. Cells are ordered by y, then z, then x, with x changing
     * fastest.
     *
     * @param x block x
     * @param y block y
     * @param z block z
     * @return the index, from 0 (inclusive) to {@link #entriesPerSection()} (exclusive)
     * @since TODO
     */
    public int index(int x, int y, int z) {
        return ((y & SECTION_MASK) >> shift) << (2 * bits)
                | ((z & SECTION_MASK) >> shift) << bits
                | (x & SECTION_MASK) >> shift;
    }

    /**
     * Get the section-local block x of the origin of the cell with the given index.
     *
     * @param index cell index, see {@link #index(int, int, int)}
     * @return block x, from 0 to 15
     * @since TODO
     */
    public int localX(int index) {
        return (index & size() - 1) << shift;
    }

    /**
     * Get the section-local block y of the origin of the cell with the given index.
     *
     * @param index cell index, see {@link #index(int, int, int)}
     * @return block y, from 0 to 15
     * @since TODO
     */
    public int localY(int index) {
        return index >> (2 * bits) << shift;
    }

    /**
     * Get the section-local block z of the origin of the cell with the given index.
     *
     * @param index cell index, see {@link #index(int, int, int)}
     * @return block z, from 0 to 15
     * @since TODO
     */
    public int localZ(int index) {
        return (index >> bits & size() - 1) << shift;
    }

    /**
     * Test if a block is the minimum corner of its cell. Exactly one block per cell is.
     *
     * @param x block x
     * @param y block y
     * @param z block z
     * @return true if the block is the origin of its cell
     * @since TODO
     */
    public boolean isCellOrigin(int x, int y, int z) {
        return ((x | y | z) & (step() - 1)) == 0;
    }

    /**
     * Get the number of cells needed to hold the given number of blocks, rounded up.
     *
     * @param blocks number of blocks
     * @return number of cells
     * @since TODO
     */
    public long cellsForBlocks(long blocks) {
        int volumeShift = 3 * shift;
        return (blocks + (1L << volumeShift) - 1) >> volumeShift;
    }

    /**
     * Get the number of cells needed to cover a length of blocks starting at a cell origin, as is the case along the axes of a
     * clipboard.
     *
     * @param length length in blocks, at least 1
     * @return number of cells
     * @since TODO
     */
    public int clipCells(int length) {
        return ((length - 1) >> shift) + 1;
    }

}
