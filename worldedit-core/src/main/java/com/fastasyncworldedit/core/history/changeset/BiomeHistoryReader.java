package com.fastasyncworldedit.core.history.changeset;

import com.fastasyncworldedit.core.history.change.MutableBiomeChange;
import com.fastasyncworldedit.core.internal.io.FaweInputStream;
import com.fastasyncworldedit.core.world.biome.BiomeResolution;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.extension.platform.Capability;
import com.sk89q.worldedit.extension.platform.Platform;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import com.sk89q.worldedit.world.DataFixer;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.biome.BiomeTypes;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;

import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads biome changes. Supports
 * <ul>
 *     <li>the stream written by {@link BiomeHistoryWriter}</li>
 *     <li>the per-block stream of upstream pull request 3777, starting with {@link Integer#MIN_VALUE}</li>
 *     <li>the original stream without a header, which has one record per 4x4x4 blocks</li>
 * </ul>
 */
final class BiomeHistoryReader implements Closeable {

    private static final Logger LOGGER = LogManagerCompat.getLogger();

    private static final int PER_BLOCK_MAGIC = Integer.MIN_VALUE;
    private static final int PER_BLOCK_VERSION = 1;

    private enum Format {
        RUNS,
        PER_BLOCK,
        LEGACY
    }

    private final FaweInputStream stream;
    private final List<BiomeType> dictionary = new ArrayList<>();
    @Nullable
    private Format format;
    // Resolution the changes are stored at
    private BiomeResolution resolution;
    private int dataVersion;
    // The first field of a legacy stream is only known not to be a header once it has been read
    private int legacyFirstX;
    private boolean hasLegacyFirstX;
    private boolean warnedUnknownBiome;

    BiomeHistoryReader(FaweInputStream stream) {
        this.stream = stream;
    }

    /**
     * Read the next run.
     *
     * @return the run, or null at the end of the stream
     * @throws IOException if the stream can't be read, e.g. as it was written by a newer version
     */
    @Nullable
    BiomeHistoryRun readRun() throws IOException {
        try {
            if (format == null) {
                format = readFormat();
            }
            return switch (format) {
                case RUNS -> readRunRecord();
                case PER_BLOCK -> {
                    int x = stream.readInt();
                    int z = stream.readInt();
                    int y = stream.readShort();
                    yield single(x, y, z);
                }
                case LEGACY -> {
                    int x = hasLegacyFirstX ? legacyFirstX : stream.readInt();
                    hasLegacyFirstX = false;
                    int z = stream.readInt();
                    int y = stream.readUnsignedByte() - 128;
                    yield single(x << 2, y << 2, z << 2);
                }
            };
        } catch (EOFException ignored) {
            return null;
        }
    }

    private Format readFormat() throws IOException {
        int first = stream.readInt();
        if (first == BiomeHistoryWriter.MAGIC) {
            int version = stream.readUnsignedByte();
            if (version != BiomeHistoryWriter.VERSION) {
                throw new IOException("Biome history version " + version + " is not supported");
            }
            int shift = stream.readUnsignedByte();
            resolution = BiomeResolution.fromShift(shift);
            if (resolution == null) {
                throw new IOException("Biome history has an unknown cell size: " + shift);
            }
            dataVersion = stream.readInt();
            return Format.RUNS;
        }
        if (first == PER_BLOCK_MAGIC) {
            int version = stream.readUnsignedByte();
            if (version != PER_BLOCK_VERSION) {
                throw new IOException("Per-block biome history version " + version + " is not supported");
            }
            resolution = BiomeResolution.BLOCK;
            return Format.PER_BLOCK;
        }
        resolution = BiomeResolution.QUART;
        legacyFirstX = first;
        hasLegacyFirstX = true;
        return Format.LEGACY;
    }

    private BiomeHistoryRun readRunRecord() throws IOException {
        int x = stream.readInt() << resolution.shift();
        int z = stream.readInt() << resolution.shift();
        int y = stream.readShort() << resolution.shift();
        int length = stream.readVarInt();
        if (length < 1 || resolution.index(x, y, z) + length > resolution.entriesPerSection()) {
            throw new IOException("Biome history is corrupt: a run has " + length + " cells");
        }
        BiomeType from = readBiome();
        BiomeType to = readBiome();
        return new BiomeHistoryRun(resolution, x, y, z, length, from, to);
    }

    private BiomeHistoryRun single(int x, int y, int z) throws IOException {
        int from = stream.readVarInt();
        int to = stream.readVarInt();
        return new BiomeHistoryRun(resolution, x, y, z, 1, numericBiome(from), numericBiome(to));
    }

    @Nullable
    private BiomeType numericBiome(int id) {
        BiomeType biome = BiomeTypes.get(id);
        if (biome == null) {
            warnUnknownBiome(String.valueOf(id));
        }
        return biome;
    }

    @Nullable
    private BiomeType readBiome() throws IOException {
        int reference = stream.readVarInt();
        if (reference < 0 || reference > dictionary.size()) {
            throw new IOException("Biome history is corrupt: unknown biome reference " + reference);
        }
        if (reference == dictionary.size()) {
            dictionary.add(resolveBiome(stream.readUTF()));
        }
        return dictionary.get(reference);
    }

    @Nullable
    private BiomeType resolveBiome(String id) {
        if (id.equals(BiomeHistoryWriter.UNKNOWN_BIOME)) {
            return null;
        }
        Platform platform = WorldEdit.getInstance().getPlatformManager().queryCapability(Capability.WORLD_EDITING);
        DataFixer fixer = platform.getDataFixer();
        String fixedId = id;
        if (fixer != null && dataVersion > 0 && dataVersion < platform.getDataVersion()) {
            fixedId = fixer.fixUp(DataFixer.FixTypes.BIOME, id, dataVersion);
        }
        BiomeType biome = BiomeTypes.get(fixedId);
        if (biome == null) {
            warnUnknownBiome(id);
        }
        return biome;
    }

    private void warnUnknownBiome(String id) {
        if (!warnedUnknownBiome) {
            warnedUnknownBiome = true;
            LOGGER.warn("Biome history contains the unknown biome {}. Changes from or to unknown biomes are skipped.", id);
        }
    }

    @Override
    public void close() throws IOException {
        stream.close();
    }

    /**
     * Turns the runs of a reader into changes that can be applied to a server.
     * <p>
     * A cell larger than a cell of the server is expanded to every cell it covers.
     * <p>
     * The stream is always read in the order it was written. If a cell was changed several times, redoing ends with the last
     * change. When undoing only the first change of a cell is returned, as that is the one holding the original biome.
     */
    static final class Changes {

        private final BiomeHistoryReader reader;
        private final BiomeResolution serverResolution;
        private final boolean redo;
        // Cells that have been returned, by section. Only used for undoing.
        private final Long2ObjectOpenHashMap<long[]> seen = new Long2ObjectOpenHashMap<>();
        private boolean finished;

        @Nullable
        private BiomeHistoryRun run;
        private int nextCell;
        // Origin of the cell being expanded, and the position within
        private int cellX;
        private int cellY;
        private int cellZ;
        private int expanded;
        private int expansions;

        Changes(BiomeHistoryReader reader, BiomeResolution serverResolution, boolean redo) {
            this.reader = reader;
            this.serverResolution = serverResolution;
            this.redo = redo;
        }

        /**
         * Update the given change to the next one. The reader is closed at the end of the stream.
         *
         * @return the given change, or null at the end of the stream
         */
        @Nullable
        MutableBiomeChange next(MutableBiomeChange change) {
            if (finished) {
                return null;
            }
            try {
                if (expanded < expansions || nextCell()) {
                    int step = serverResolution.step();
                    int perAxis = Math.max(1, run.resolution().step() / step);
                    int position = expanded++;
                    change.setBiome(
                            cellX + position % perAxis * step,
                            cellY + position / (perAxis * perAxis) * step,
                            cellZ + position / perAxis % perAxis * step,
                            run.from(),
                            run.to()
                    );
                    return change;
                }
            } catch (Exception e) {
                LOGGER.error("Could not read biome history", e);
            }
            finished = true;
            try {
                reader.close();
            } catch (IOException e) {
                LOGGER.error("Could not close biome history", e);
            }
            return null;
        }

        private boolean nextCell() throws IOException {
            while (true) {
                if (run == null || nextCell == run.length()) {
                    run = reader.readRun();
                    nextCell = 0;
                    if (run == null) {
                        return false;
                    }
                }
                BiomeResolution resolution = run.resolution();
                int index = resolution.index(run.x(), run.y(), run.z()) + nextCell++;
                boolean firstChange = redo || markSeen(run, index);
                if (!firstChange || (redo ? run.to() : run.from()) == null) {
                    continue;
                }
                cellX = (run.x() & ~15) + resolution.localX(index);
                cellY = (run.y() & ~15) + resolution.localY(index);
                cellZ = (run.z() & ~15) + resolution.localZ(index);
                int perAxis = Math.max(1, resolution.step() / serverResolution.step());
                expanded = 0;
                expansions = perAxis * perAxis * perAxis;
                return true;
            }
        }

        private boolean markSeen(BiomeHistoryRun run, int index) {
            long section = (run.x() >> 4 & 0x3FFFFFFL) << 38 | (run.z() >> 4 & 0x3FFFFFFL) << 12 | run.y() >> 4 & 0xFFFL;
            long[] cells = seen.computeIfAbsent(section, key -> new long[run.resolution().entriesPerSection() >> 6]);
            long bit = 1L << index;
            if ((cells[index >> 6] & bit) != 0) {
                return false;
            }
            cells[index >> 6] |= bit;
            return true;
        }

    }

}
