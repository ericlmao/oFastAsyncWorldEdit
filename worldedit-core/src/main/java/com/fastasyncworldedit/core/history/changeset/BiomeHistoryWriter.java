package com.fastasyncworldedit.core.history.changeset;

import com.fastasyncworldedit.core.internal.io.FaweOutputStream;
import com.fastasyncworldedit.core.world.biome.BiomeResolution;
import com.sk89q.worldedit.world.biome.BiomeType;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.Objects;

/**
 * Writes biome changes as a self-describing stream, readable by {@link BiomeHistoryReader}.
 * <pre>
 * int   {@link #MAGIC}
 * ubyte {@link #VERSION}
 * ubyte cell shift, see {@link BiomeResolution#shift()}
 * int   Minecraft data version the biome ids belong to
 * then until the end of the stream, one record per {@link BiomeHistoryRun}:
 *   int    cell x of the first cell (block x &gt;&gt; cell shift)
 *   int    cell z of the first cell
 *   short  cell y of the first cell
 *   varint number of cells
 *   biome  previous biome
 *   biome  new biome
 * </pre>
 * A biome is a varint index into a dictionary built while reading. An index equal to the size of the dictionary adds the UTF string
 * that follows it. An empty string stands for an unknown biome. Numeric biome ids are not stored as they depend on the order in
 * which biomes were registered.
 * <p>
 * A run is held back until it can no longer grow, so {@link #flushRun()} must be called before the stream is flushed or closed.
 */
final class BiomeHistoryWriter {

    /**
     * Streams without a header start with {@code block x >> 2}, which is always smaller than this.
     */
    static final int MAGIC = 0x46424932;
    static final int VERSION = 1;
    static final String UNKNOWN_BIOME = "";

    private final FaweOutputStream stream;
    private final BiomeResolution resolution;
    private final Object2IntOpenHashMap<String> dictionary = new Object2IntOpenHashMap<>();

    // The run that has not been written yet, if runLength > 0
    private int runX;
    private int runY;
    private int runZ;
    private int runLastIndex;
    private int runLength;
    @Nullable
    private BiomeType runFrom;
    @Nullable
    private BiomeType runTo;

    /**
     * Starts a new stream by writing the header.
     */
    BiomeHistoryWriter(FaweOutputStream stream, BiomeResolution resolution, int dataVersion) throws IOException {
        this.stream = stream;
        this.resolution = resolution;
        this.dictionary.defaultReturnValue(-1);
        stream.writeInt(MAGIC);
        stream.writeByte(VERSION);
        stream.writeByte(resolution.shift());
        stream.writeInt(dataVersion);
    }

    /**
     * Add all changes of a run, which may be stored at a different resolution.
     */
    void add(BiomeHistoryRun run) throws IOException {
        BiomeResolution runResolution = run.resolution();
        int firstIndex = runResolution.index(run.x(), run.y(), run.z());
        for (int i = 0; i < run.length(); i++) {
            int index = firstIndex + i;
            add(
                    runResolution,
                    (run.x() & ~15) + runResolution.localX(index),
                    (run.y() & ~15) + runResolution.localY(index),
                    (run.z() & ~15) + runResolution.localZ(index),
                    run.from(),
                    run.to()
            );
        }
    }

    /**
     * Add a change of the cell containing the given block.
     *
     * @param changeResolution size of the changed cell
     */
    void add(
            BiomeResolution changeResolution,
            int x,
            int y,
            int z,
            @Nullable BiomeType from,
            @Nullable BiomeType to
    ) throws IOException {
        if (changeResolution.step() <= resolution.step()) {
            addCell(x, y, z, from, to);
            return;
        }
        int size = changeResolution.step();
        int minX = x & -size;
        int minY = y & -size;
        int minZ = z & -size;
        for (int yy = 0; yy < size; yy += resolution.step()) {
            for (int zz = 0; zz < size; zz += resolution.step()) {
                for (int xx = 0; xx < size; xx += resolution.step()) {
                    addCell(minX + xx, minY + yy, minZ + zz, from, to);
                }
            }
        }
    }

    private void addCell(int x, int y, int z, @Nullable BiomeType from, @Nullable BiomeType to) throws IOException {
        int index = resolution.index(x, y, z);
        if (runLength > 0) {
            boolean sameRun = x >> 4 == runX >> 4 && y >> 4 == runY >> 4 && z >> 4 == runZ >> 4
                    && Objects.equals(from, runFrom) && Objects.equals(to, runTo);
            if (sameRun && index == runLastIndex) {
                return; // several blocks of the same cell were changed
            }
            if (sameRun && index == runLastIndex + 1) {
                runLastIndex = index;
                runLength++;
                return;
            }
            flushRun();
        }
        runX = x;
        runY = y;
        runZ = z;
        runLastIndex = index;
        runLength = 1;
        runFrom = from;
        runTo = to;
    }

    /**
     * Write the run that is being collected, if any. The stream itself is not flushed.
     */
    void flushRun() throws IOException {
        if (runLength == 0) {
            return;
        }
        int length = runLength;
        // Not retried if writing fails
        runLength = 0;
        stream.writeInt(runX >> resolution.shift());
        stream.writeInt(runZ >> resolution.shift());
        stream.writeShort((short) (runY >> resolution.shift()));
        stream.writeVarInt(length);
        writeBiome(runFrom);
        writeBiome(runTo);
    }

    private void writeBiome(@Nullable BiomeType biome) throws IOException {
        String id = biome == null ? UNKNOWN_BIOME : biome.id();
        int reference = dictionary.getInt(id);
        if (reference != -1) {
            stream.writeVarInt(reference);
            return;
        }
        reference = dictionary.size();
        dictionary.put(id, reference);
        stream.writeVarInt(reference);
        stream.writeUTF(id);
    }

}
