package com.fastasyncworldedit.core.extent.clipboard;

import com.fastasyncworldedit.core.util.MainUtil;

import java.util.function.IntPredicate;

/**
 * A large array of chars, stored as compressed blocks of which the last used one is kept uncompressed.
 */
final class CompressedCharStorage {

    private static final int BLOCK_SHIFT = 20;
    private static final int BLOCK_MASK = (1 << BLOCK_SHIFT) - 1;
    private static final int BLOCK_SIZE = 2 << BLOCK_SHIFT;

    private final byte[][] blocks;
    private final byte[] buffer;
    private final int compressionLevel;
    private final IntPredicate isDefault;

    private int loadedBlock = -1;
    private byte[] loaded;
    private boolean modified;

    /**
     * @param length           number of values
     * @param buffer           buffer to compress to, see {@link #createBuffer()}. Can be shared by several instances
     * @param compressionLevel compression level
     * @param isDefault        tests if a value does not have to be stored in a block that has not been written to yet. Reading it
     *                         gives 0
     */
    CompressedCharStorage(int length, byte[] buffer, int compressionLevel, IntPredicate isDefault) {
        this.blocks = new byte[1 + (length >> BLOCK_SHIFT)][];
        this.buffer = buffer;
        this.compressionLevel = compressionLevel;
        this.isDefault = isDefault;
    }

    static byte[] createBuffer() {
        return new byte[MainUtil.getMaxCompressedLength(BLOCK_SIZE)];
    }

    int get(int index) {
        load(index >> BLOCK_SHIFT);
        if (loaded == null) {
            return 0;
        }
        int position = (index & BLOCK_MASK) << 1;
        return (loaded[position] & 0xFF) << 8 | loaded[position + 1] & 0xFF;
    }

    void set(int index, int value) {
        load(index >> BLOCK_SHIFT);
        if (loaded == null) {
            if (isDefault.test(value)) {
                return;
            }
            loaded = new byte[BLOCK_SIZE];
        }
        int position = (index & BLOCK_MASK) << 1;
        loaded[position] = (byte) (value >>> 8);
        loaded[position + 1] = (byte) value;
        modified = true;
    }

    private void load(int block) {
        if (block == loadedBlock) {
            return;
        }
        save();
        byte[] compressed = blocks[block];
        loaded = compressed == null ? null : MainUtil.decompress(compressed, loaded, BLOCK_SIZE, compressionLevel);
        loadedBlock = block;
    }

    private void save() {
        if (modified) {
            blocks[loadedBlock] = MainUtil.compress(loaded, buffer, compressionLevel);
            modified = false;
        }
    }

    /**
     * Get the number of bytes used by compressed blocks.
     */
    int compressedSize() {
        save();
        int total = 0;
        for (byte[] block : blocks) {
            if (block != null) {
                total += block.length;
            }
        }
        return total;
    }

}
