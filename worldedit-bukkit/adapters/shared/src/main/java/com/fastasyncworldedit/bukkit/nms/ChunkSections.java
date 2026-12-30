package com.fastasyncworldedit.bukkit.nms;

import com.fastasyncworldedit.bukkit.adapter.CachedBukkitAdapter;
import com.fastasyncworldedit.bukkit.adapter.NMSAdapter;
import com.fastasyncworldedit.core.FaweCache;
import com.fastasyncworldedit.core.math.BitArrayUnstretched;
import com.fastasyncworldedit.core.math.IntPair;
import com.fastasyncworldedit.core.util.MathMan;
import com.mojang.serialization.DataResult;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import com.sk89q.worldedit.world.block.BlockTypesCache;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.BitStorage;
import net.minecraft.util.Mth;
import net.minecraft.util.ZeroBitStorage;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.GlobalPalette;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.chunk.Strategy;
import org.apache.logging.log4j.Logger;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.IntFunction;
import java.util.stream.LongStream;
import javax.annotation.Nullable;

/**
 * Creates, reads and swaps chunk sections.
 * <p>
 * None of these methods takes a section lock. Callers that work on a section of a live chunk hold that section's lock, see
 * {@link PaperweightGetBlocks}.
 */
final class ChunkSections extends NMSAdapter {

    private static final Logger LOGGER = LogManagerCompat.getLogger();

    private static final Field PALETTED_CONTAINER_DATA;
    private static final Field DATA_STORAGE;
    private static final Field DATA_PALETTE;
    private static final Field TICKING_FLUID_COUNT;
    private static final Field TICKING_BLOCK_COUNT;
    private static final Field BIOMES;

    static {
        try {
            PALETTED_CONTAINER_DATA = accessible(PalettedContainer.class, "data");
            DATA_STORAGE = accessible(PALETTED_CONTAINER_DATA.getType(), "storage");
            DATA_PALETTE = accessible(PALETTED_CONTAINER_DATA.getType(), "palette");
            TICKING_FLUID_COUNT = accessible(LevelChunkSection.class, "tickingFluidCount");
            TICKING_BLOCK_COUNT = accessible(LevelChunkSection.class, "tickingBlockCount");
            BIOMES = accessible(LevelChunkSection.class, "biomes");
        } catch (NoSuchFieldException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private ChunkSections() {
    }

    private static Field accessible(Class<?> owner, String name) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    /**
     * Replace a section if it still is the expected one, waiting for chunk packets that are being created.
     */
    static boolean replace(ServerLevel level, IntPair chunk, LevelChunkSection[] sections, LevelChunkSection expected,
            LevelChunkSection value, int layer) {
        return setSectionAtomic(level.getWorld().getName(), chunk, sections, expected, value, layer);
    }

    /**
     * Replace the biomes of a section, waiting for chunk packets that are being created.
     */
    static void setBiomes(ServerLevel level, IntPair chunk, LevelChunkSection section, PalettedContainer<Holder<Biome>> biomes) {
        writeSection(level.getWorld().getName(), chunk, () -> {
            try {
                BIOMES.set(section, biomes);
                return true;
            } catch (IllegalAccessException e) {
                LOGGER.error("Could not set biomes to chunk section", e);
                return false;
            }
        });
    }

    /**
     * Keep the server from ticking a section while it is being edited.
     */
    static void clearCounts(LevelChunkSection section) throws IllegalAccessException {
        TICKING_FLUID_COUNT.setShort(section, (short) 0);
        TICKING_BLOCK_COUNT.setShort(section, (short) 0);
    }

    /**
     * If every block of the section is known to be the same without reading its data.
     */
    static boolean isSingleValued(LevelChunkSection section) {
        try {
            Palette<?> palette = (Palette<?>) DATA_PALETTE.get(PALETTED_CONTAINER_DATA.get(section.getStates()));
            return !(palette instanceof GlobalPalette) && palette.getSize() == 1;
        } catch (IllegalAccessException ignored) {
            return false;
        }
    }

    /**
     * Read the blocks of a section as FAWE ordinals.
     *
     * @param data array of 4096 entries to fill
     */
    @SuppressWarnings("unchecked")
    static void read(LevelChunkSection section, char[] data, PaperweightFaweAdapter adapter) {
        try {
            final PalettedContainer<BlockState> blocks = section.getStates();
            final Object dataObject = PALETTED_CONTAINER_DATA.get(blocks);
            final BitStorage bits = (BitStorage) DATA_STORAGE.get(dataObject);

            if (bits instanceof ZeroBitStorage) {
                Arrays.fill(data, adapter.adaptToChar(blocks.get(0, 0, 0)));
                return;
            }

            final Palette<BlockState> palette = (Palette<BlockState>) DATA_PALETTE.get(dataObject);

            new BitArrayUnstretched(bits.getBits(), 4096, bits.getRaw()).toRaw(data);

            if (palette instanceof GlobalPalette) {
                adapter.mapFromGlobalPalette(data);
                return;
            }
            int paletteSize = palette.getSize();
            if (paletteSize == 1) {
                Arrays.fill(data, ordinal(palette.valueFor(0), adapter));
                return;
            }

            char[] paletteToOrdinal = FaweCache.INSTANCE.PALETTE_TO_BLOCK_CHAR.get();
            try {
                for (int i = 0; i < paletteSize; i++) {
                    paletteToOrdinal[i] = ordinal(palette.valueFor(i), adapter);
                }
                adapter.mapWithPalette(data, paletteToOrdinal);
            } finally {
                Arrays.fill(paletteToOrdinal, 0, paletteSize, Character.MAX_VALUE);
            }
        } catch (IllegalAccessException e) {
            LOGGER.error("Could not read block data from palette", e);
            throw new RuntimeException(e);
        }
    }

    private static char ordinal(BlockState state, PaperweightFaweAdapter adapter) {
        return state == null ? BlockTypesCache.ReservedIDs.AIR : adapter.adaptToChar(state);
    }

    /**
     * Create a section.
     *
     * @param layer  section position
     * @param get    provides the current blocks for every {@code __RESERVED__} entry, or null to treat them as air
     * @param set    blocks to write. This array is modified: afterwards it holds the merged content of the section, which the
     *               caller stores as its new cached state.
     * @param biomes biomes of the section
     */
    static LevelChunkSection create(
            final int layer,
            @Nullable final IntFunction<char[]> get,
            char[] set,
            CachedBukkitAdapter adapter,
            Strategy<BlockState> strategy,
            PalettedContainer<Holder<Biome>> biomes
    ) {
        final int[] blockToPalette = FaweCache.INSTANCE.BLOCK_TO_PALETTE.get();
        final int[] paletteToBlock = FaweCache.INSTANCE.PALETTE_TO_BLOCK.get();
        final long[] blockStates = FaweCache.INSTANCE.BLOCK_STATES.get();
        final int[] blocksCopy = FaweCache.INSTANCE.SECTION_BLOCKS.get();
        try {
            int paletteSize;
            if (get == null) {
                paletteSize = createPalette(blockToPalette, paletteToBlock, blocksCopy, set, adapter, true);
            } else {
                paletteSize = createPalette(layer, blockToPalette, paletteToBlock, blocksCopy, get, set, adapter, true);
            }

            boolean singleValue = paletteSize == 1;
            LongStream bits;
            if (singleValue) {
                bits = null;
            } else {
                int bitsPerEntry = Mth.ceillog2(paletteSize);
                if (bitsPerEntry < 4) {
                    bitsPerEntry = 4;
                }
                final int blockBitArrayEnd = MathMan.longArrayLength(bitsPerEntry, 4096);
                final BitArrayUnstretched bitArray = new BitArrayUnstretched(bitsPerEntry, 4096, blockStates);

                bitArray.fromRaw(blocksCopy);
                bits = Arrays.stream(blockStates, 0, blockBitArrayEnd);
            }

            List<BlockState> palette = new ArrayList<>();
            for (int i = 0; i < paletteSize; i++) {
                int ordinal = paletteToBlock[i];
                PaperweightBlockMaterial material = (PaperweightBlockMaterial) BlockTypesCache.states[ordinal].getMaterial();
                palette.add(material.getState());
            }

            // Create palette with data
            var packedData = new PalettedContainerRO.PackedData<>(palette, Optional.ofNullable(bits));
            DataResult<PalettedContainer<BlockState>> result =
                    PalettedContainer.unpack(strategy, packedData, Blocks.AIR.defaultBlockState(), null);
            return new LevelChunkSection(result.getOrThrow(), biomes);
        } catch (Throwable e) {
            throw new RuntimeException("Failed to create block palette", e);
        } finally {
            Arrays.fill(blockToPalette, Integer.MAX_VALUE);
            Arrays.fill(paletteToBlock, Integer.MAX_VALUE);
            Arrays.fill(blockStates, 0);
            Arrays.fill(blocksCopy, 0);
        }
    }

}
