package com.fastasyncworldedit.core.history;

import com.fastasyncworldedit.core.history.changeset.ChangeExchangeCoordinator;
import com.fastasyncworldedit.core.history.changeset.FaweStreamChangeSet;
import com.fastasyncworldedit.core.internal.io.FaweInputStream;
import com.fastasyncworldedit.core.internal.io.FaweOutputStream;
import com.fastasyncworldedit.core.queue.IChunk;
import com.fastasyncworldedit.core.queue.IChunkGet;
import com.fastasyncworldedit.core.queue.implementation.blocks.CharSetBlocks;
import com.fastasyncworldedit.core.util.MainUtil;
import com.fastasyncworldedit.core.world.biome.BiomeResolution;
import com.fastasyncworldedit.core.world.biome.BiomeTestSupport;
import com.sk89q.jnbt.NBTInputStream;
import com.sk89q.jnbt.NBTOutputStream;
import com.sk89q.worldedit.extension.platform.Platform;
import com.sk89q.worldedit.extent.Extent;
import com.sk89q.worldedit.history.UndoContext;
import com.sk89q.worldedit.history.change.Change;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.util.test.ResourceLockKeys;
import com.sk89q.worldedit.world.World;
import com.sk89q.worldedit.world.biome.BiomeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock(ResourceLockKeys.WORLDEDIT_PLATFORM)
class BiomeHistoryTest {

    private static final int HEADER_LENGTH = 10;
    private static final UUID PLAYER = new UUID(1, 2);

    private final BiomeType plains = BiomeTestSupport.biome("minecraft:plains");
    private final BiomeType desert = BiomeTestSupport.biome("minecraft:desert");
    private final BiomeType jungle = BiomeTestSupport.biome("minecraft:jungle");

    @TempDir
    private File folder;
    private byte[] rawBiomes;
    private World world;
    private Platform platform;

    @BeforeEach
    void setUp() {
        platform = BiomeTestSupport.registerPlatform(BiomeResolution.QUART);
        world = mock();
        when(world.getMinY()).thenReturn(-64);
        when(world.getName()).thenReturn("world");
    }

    @AfterEach
    void tearDown() {
        BiomeTestSupport.unregisterPlatform(platform);
        BiomeTestSupport.useResolution(null);
    }

    enum Storage {
        /**
         * Uncompressed, the content is kept in {@link #rawBiomes}.
         */
        RAW,
        MEMORY,
        DISK
    }

    private FaweStreamChangeSet newHistory(Storage storage) {
        if (storage != Storage.RAW) {
            // LZ4 is provided by the platform, so it is not necessarily available to unit tests
            assumeTrue(isLz4Available(), "LZ4 is not on the test classpath");
        }
        return switch (storage) {
            case RAW -> new RawHistory(world);
            case MEMORY -> new MemoryOptimizedHistory(world);
            case DISK -> new DiskStorageHistory(folder, world, PLAYER, 1);
        };
    }

    private static boolean isLz4Available() {
        try {
            Class.forName("net.jpountz.lz4.LZ4Factory", false, BiomeHistoryTest.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static Stream<Arguments> storagesAndResolutions() {
        return combine(Storage.values());
    }

    // Storages that can be opened again by another instance
    private static Stream<Arguments> persistentStoragesAndResolutions() {
        return combine(Storage.RAW, Storage.DISK);
    }

    private static Stream<Arguments> combine(Storage... storages) {
        return Stream.of(storages).flatMap(storage -> Stream.of(BiomeResolution.values())
                .map(resolution -> Arguments.of(storage, resolution)));
    }

    /**
     * Stores biomes uncompressed. Nothing else is stored.
     */
    @SuppressWarnings("removal")
    private final class RawHistory extends FaweStreamChangeSet {

        private ByteArrayOutputStream content;
        private FaweOutputStream stream;

        private RawHistory(World world) {
            super(world, 0, true, false);
        }

        @Override
        public void flush() {
            super.flush();
            if (content != null) {
                rawBiomes = content.toByteArray();
            }
        }

        @Override
        public void close() throws IOException {
            super.close();
            finishBiomeStream();
            if (content != null) {
                rawBiomes = content.toByteArray();
                content = null;
                stream = null;
            }
        }

        @Override
        public FaweOutputStream getBiomeOS() {
            if (stream == null) {
                content = new ByteArrayOutputStream();
                stream = new FaweOutputStream(content);
            }
            return stream;
        }

        @Override
        public FaweInputStream getBiomeIS() {
            return rawBiomes == null ? null : new FaweInputStream(new ByteArrayInputStream(rawBiomes));
        }

        @Override
        public int getCompressedSize() {
            return 0;
        }

        @Override
        public long getSizeInMemory() {
            return 0;
        }

        @Override
        public FaweOutputStream getBlockOS(int x, int y, int z) {
            throw new UnsupportedOperationException();
        }

        @Override
        public NBTOutputStream getEntityCreateOS() {
            throw new UnsupportedOperationException();
        }

        @Override
        public NBTOutputStream getEntityRemoveOS() {
            throw new UnsupportedOperationException();
        }

        @Override
        public NBTOutputStream getTileCreateOS() {
            throw new UnsupportedOperationException();
        }

        @Override
        public NBTOutputStream getTileRemoveOS() {
            throw new UnsupportedOperationException();
        }

        @Override
        public FaweInputStream getBlockIS() {
            return null;
        }

        @Override
        public NBTInputStream getEntityCreateIS() {
            return null;
        }

        @Override
        public NBTInputStream getEntityRemoveIS() {
            return null;
        }

        @Override
        public NBTInputStream getTileCreateIS() {
            return null;
        }

        @Override
        public NBTInputStream getTileRemoveIS() {
            return null;
        }

        @Override
        public boolean isRecordingChanges() {
            return true;
        }

        @Override
        public void setRecordChanges(boolean recordChanges) {
        }

    }

    /**
     * Biomes of a server that stores them at some resolution.
     */
    private static final class Biomes {

        private final BiomeResolution resolution;
        private final Map<BlockVector3, BiomeType> cells = new HashMap<>();
        private final UndoContext context = new UndoContext();
        private int changes;

        private Biomes(BiomeResolution resolution) {
            this.resolution = resolution;
            Extent extent = mock(Extent.class, withSettings().stubOnly());
            doAnswer(call -> {
                BlockVector3 position = call.getArgument(0);
                changes++;
                set(position.x(), position.y(), position.z(), call.getArgument(1));
                return true;
            }).when(extent).setBiome(any(BlockVector3.class), any(BiomeType.class));
            context.setExtent(extent);
        }

        private BlockVector3 cell(int x, int y, int z) {
            int shift = resolution.shift();
            return BlockVector3.at(x >> shift, y >> shift, z >> shift);
        }

        private void set(int x, int y, int z, BiomeType biome) {
            cells.put(cell(x, y, z), biome);
        }

        private BiomeType get(int x, int y, int z) {
            return cells.get(cell(x, y, z));
        }

        private void undo(FaweStreamChangeSet history) {
            for (Iterator<Change> iterator = history.getIterator(false); iterator.hasNext(); ) {
                iterator.next().undo(context);
            }
        }

        private void redo(FaweStreamChangeSet history) {
            for (Iterator<Change> iterator = history.getIterator(true); iterator.hasNext(); ) {
                iterator.next().redo(context);
            }
        }

        private void coordinated(FaweStreamChangeSet history, boolean redo) {
            try (ChangeExchangeCoordinator coordinator = history.getCoordinatedChanges(null, 0, redo)) {
                Change[] batch = new Change[7];
                while ((batch = coordinator.take(batch)) != null) {
                    for (Change change : batch) {
                        if (change == null) {
                            return;
                        }
                        if (redo) {
                            change.redo(context);
                        } else {
                            change.undo(context);
                        }
                    }
                }
            }
        }

    }

    @ParameterizedTest
    @MethodSource("storagesAndResolutions")
    void restoresMixedCellsOfAChunk(Storage storage, BiomeResolution resolution) throws IOException {
        BiomeTestSupport.useResolution(resolution);
        int chunkX = -3;
        int chunkZ = 5;
        int bx = chunkX << 4;
        int bz = chunkZ << 4;

        Biomes biomes = new Biomes(resolution);
        for (int y = -64; y < -32; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    // On BLOCK every cell of 4x4x4 blocks is mixed, and its minimum corner already has the new biome
                    biomes.set(bx + x, y, bz + z, x % 4 == 0 && y % 4 == 0 && z % 8 == 0 ? jungle : (x + y + z) % 3 == 0 ? desert : plains);
                }
            }
        }
        Map<BlockVector3, BiomeType> before = new HashMap<>(biomes.cells);

        IChunk chunk = mock();
        when(chunk.getX()).thenReturn(chunkX);
        when(chunk.getZ()).thenReturn(chunkZ);
        IChunkGet get = mock(IChunkGet.class, withSettings().stubOnly());
        when(get.getMinSectionPosition()).thenReturn(-4);
        when(get.getMaxSectionPosition()).thenReturn(19);
        when(get.getBiomeType(anyInt(), anyInt(), anyInt())).thenAnswer(call -> biomes.get(
                bx + call.<Integer>getArgument(0),
                call.getArgument(1),
                bz + call.<Integer>getArgument(2)
        ));

        FaweStreamChangeSet history = newHistory(storage);
        CharSetBlocks set = CharSetBlocks.newInstance(chunkX, chunkZ);
        try {
            for (int y = -64; y < -32; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        set.setBiome(x, y, z, jungle);
                    }
                }
            }
            history.processSet(chunk, get, set);
        } finally {
            set.recycle();
        }
        long expectedChanges = before.values().stream().filter(biome -> biome != jungle).count();
        assertEquals(expectedChanges, history.longSize());
        history.close();

        biomes.redo(history);
        assertEquals(expectedChanges, biomes.changes, "no change may be made up, dropped or repeated");
        assertTrue(biomes.cells.values().stream().allMatch(biome -> biome == jungle));
        biomes.undo(history);
        assertEquals(before, biomes.cells);

        biomes.coordinated(history, true);
        assertTrue(biomes.cells.values().stream().allMatch(biome -> biome == jungle));
        biomes.changes = 0;
        biomes.coordinated(history, false);
        assertEquals(before, biomes.cells);
        assertEquals(expectedChanges, biomes.changes);
    }

    @ParameterizedTest
    @EnumSource(BiomeResolution.class)
    void extremePositionsSurvive(BiomeResolution resolution) throws IOException {
        BiomeTestSupport.useResolution(resolution);
        int[][] positions = {{-29_999_984, -2032, 29_999_980}, {-4, -4, -4}, {0, 0, 0}, {-16, 0, -16}, {12, 508, -20}, {29_999_980, 2028, -29_999_984}};
        FaweStreamChangeSet history = newHistory(Storage.RAW);
        Biomes biomes = new Biomes(resolution);
        Map<BlockVector3, BiomeType> expected = new HashMap<>();
        for (int[] position : positions) {
            history.addBiomeChange(position[0], position[1], position[2], desert, plains);
            expected.put(biomes.cell(position[0], position[1], position[2]), desert);
        }
        history.close();
        biomes.undo(history);
        assertEquals(expected, biomes.cells);
    }

    @ParameterizedTest
    @EnumSource(BiomeResolution.class)
    void uniformSectionIsASingleRecord(BiomeResolution resolution) throws IOException {
        BiomeTestSupport.useResolution(resolution);
        FaweStreamChangeSet history = newHistory(Storage.RAW);
        int length = HEADER_LENGTH;
        addSection(history, resolution, -1);
        // position, varint length, and two dictionary entries
        length += 10 + (resolution == BiomeResolution.QUART ? 1 : 2) + 2 * (1 + 2) + plains.id().length() + desert.id().length();
        // Same biomes in the next section: the run must end, but the biomes are known
        addSection(history, resolution, 0);
        length += 10 + (resolution == BiomeResolution.QUART ? 1 : 2) + 2;
        history.close();
        assertEquals(length, storedBiomes(history).length);

        Biomes biomes = new Biomes(resolution);
        biomes.undo(history);
        assertEquals(2 * resolution.entriesPerSection(), biomes.changes);
        assertEquals(2 * resolution.entriesPerSection(), biomes.cells.size());
    }

    private void addSection(FaweStreamChangeSet history, BiomeResolution resolution, int layer) {
        int step = resolution.step();
        for (int y = 0; y < 16; y += step) {
            for (int z = 0; z < 16; z += step) {
                for (int x = 0; x < 16; x += step) {
                    history.addBiomeChange(x - 16, (layer << 4) + y, z - 32, plains, desert);
                }
            }
        }
    }

    private static byte[] storedBiomes(FaweStreamChangeSet history) throws IOException {
        try (FaweInputStream is = history.getBiomeIS()) {
            return is.readAllBytes();
        }
    }

    @ParameterizedTest
    @MethodSource("persistentStoragesAndResolutions")
    void flushWritesPendingRun(Storage storage, BiomeResolution resolution) throws IOException {
        BiomeTestSupport.useResolution(resolution);
        int step = resolution.step();
        FaweStreamChangeSet history = newHistory(storage);
        history.addBiomeChange(0, 0, 0, plains, desert);
        history.addBiomeChange(step, 0, 0, plains, desert);
        history.flush();
        // Reading without closing, as after a crash
        Biomes biomes = new Biomes(resolution);
        biomes.undo(newHistory(storage));
        assertEquals(2, biomes.changes);

        // Continue after the flush
        history.addBiomeChange(2 * step, 0, 0, plains, desert);
        history.close();
        biomes.changes = 0;
        biomes.undo(history);
        assertEquals(3, biomes.changes);
        assertEquals(3, biomes.cells.size());
    }

    @ParameterizedTest
    @MethodSource("storagesAndResolutions")
    void reopeningKeepsExistingChanges(Storage storage, BiomeResolution resolution) throws IOException {
        BiomeTestSupport.useResolution(resolution);
        FaweStreamChangeSet history = newHistory(storage);
        history.addBiomeChange(0, 0, 0, plains, desert);
        history.close();
        history.addBiomeChange(-16, 64, 32, jungle, desert);
        history.close();
        if (storage != Storage.MEMORY) {
            history = newHistory(storage);
            history.addBiomeChange(100, -64, 100, desert, plains);
            history.close();
        }
        Biomes biomes = new Biomes(resolution);
        biomes.undo(history);
        assertEquals(plains, biomes.get(0, 0, 0));
        assertEquals(jungle, biomes.get(-16, 64, 32));
        if (storage != Storage.MEMORY) {
            assertEquals(desert, biomes.get(100, -64, 100));
        }
        assertEquals(storage != Storage.MEMORY ? 3 : 2, biomes.changes);
    }

    @ParameterizedTest
    @MethodSource("storagesAndResolutions")
    void repeatedChangesOfACell(Storage storage, BiomeResolution resolution) throws IOException {
        BiomeTestSupport.useResolution(resolution);
        FaweStreamChangeSet history = newHistory(storage);
        history.addBiomeChange(4, 4, 4, plains, desert);
        history.addBiomeChange(8, 4, 4, plains, desert);
        history.addBiomeChange(4, 4, 4, desert, jungle);
        history.close();
        Biomes biomes = new Biomes(resolution);
        biomes.undo(history);
        assertEquals(plains, biomes.get(4, 4, 4));
        assertEquals(plains, biomes.get(8, 4, 4));
        biomes.redo(history);
        assertEquals(jungle, biomes.get(4, 4, 4));
        assertEquals(desert, biomes.get(8, 4, 4));
    }

    @Test
    void unknownPreviousBiomeCanOnlyBeRedone() throws IOException {
        BiomeTestSupport.useResolution(BiomeResolution.BLOCK);
        FaweStreamChangeSet history = newHistory(Storage.RAW);
        history.addBiomeChange(1, 2, 3, null, desert);
        history.addBiomeChange(2, 2, 3, plains, desert);
        history.close();
        Biomes biomes = new Biomes(BiomeResolution.BLOCK);
        biomes.redo(history);
        assertEquals(desert, biomes.get(1, 2, 3));
        biomes.undo(history);
        assertEquals(desert, biomes.get(1, 2, 3));
        assertEquals(plains, biomes.get(2, 2, 3));
    }

    @ParameterizedTest
    @CsvSource({"QUART,1", "BLOCK,64"})
    void legacyRecordCoversItsWholeCell(BiomeResolution resolution, int expectedChanges) throws IOException {
        BiomeTestSupport.useResolution(resolution);
        writeRawBiomes(this::writeLegacyRecord);
        FaweStreamChangeSet history = newHistory(Storage.RAW);
        Biomes biomes = new Biomes(resolution);
        biomes.undo(history);
        assertLegacyCell(biomes, desert, expectedChanges);
        biomes.redo(history);
        assertLegacyCell(biomes, jungle, 2 * expectedChanges);
    }

    // Blocks -16..-13, 68..71, 24..27
    private void writeLegacyRecord(FaweOutputStream os) throws IOException {
        os.writeInt(-16 >> 2);
        os.writeInt(24 >> 2);
        os.writeByte((68 >> 2) + 128);
        os.writeVarInt(desert.getInternalId());
        os.writeVarInt(jungle.getInternalId());
    }

    private static void assertLegacyCell(Biomes biomes, BiomeType expected, int expectedChanges) {
        assertEquals(expectedChanges, biomes.changes);
        for (int y = 67; y <= 72; y++) {
            for (int z = 23; z <= 28; z++) {
                for (int x = -17; x <= -12; x++) {
                    boolean inside = x >= -16 && x < -12 && y >= 68 && y < 72 && z >= 24 && z < 28;
                    assertEquals(inside ? expected : null, biomes.get(x, y, z));
                }
            }
        }
    }

    @Test
    void quartHistoryExpandsOnBlockServer() throws IOException {
        BiomeTestSupport.useResolution(BiomeResolution.QUART);
        FaweStreamChangeSet history = newHistory(Storage.RAW);
        history.addBiomeChange(-13, 69, 27, desert, jungle);
        history.close();
        BiomeTestSupport.useResolution(BiomeResolution.BLOCK);
        Biomes biomes = new Biomes(BiomeResolution.BLOCK);
        biomes.undo(newHistory(Storage.RAW));
        assertLegacyCell(biomes, desert, 64);
    }

    @Test
    void appendingToLegacyHistoryOnBlockServer() throws IOException {
        BiomeTestSupport.useResolution(BiomeResolution.BLOCK);
        writeRawBiomes(this::writeLegacyRecord);
        FaweStreamChangeSet history = newHistory(Storage.RAW);
        history.addBiomeChange(1, 2, 3, plains, desert);
        history.close();
        Biomes biomes = new Biomes(BiomeResolution.BLOCK);
        biomes.undo(newHistory(Storage.RAW));
        assertLegacyCell(biomes, desert, 65);
        assertEquals(plains, biomes.get(1, 2, 3));
        assertEquals(65, biomes.cells.size());
    }

    @ParameterizedTest
    @EnumSource(BiomeResolution.class)
    void readsPerBlockFormatOfPullRequest3777(BiomeResolution resolution) throws IOException {
        BiomeTestSupport.useResolution(resolution);
        writeRawBiomes(os -> {
            os.writeInt(Integer.MIN_VALUE);
            os.writeByte(1);
            int[][] positions = {{2, 70, 5}, {-13, -64, -7}, {100001, 319, -99999}};
            for (int[] position : positions) {
                os.writeInt(position[0]);
                os.writeInt(position[2]);
                os.writeShort((short) position[1]);
                os.writeVarInt(plains.getInternalId());
                os.writeVarInt(jungle.getInternalId());
            }
        });
        Biomes biomes = new Biomes(resolution);
        biomes.undo(newHistory(Storage.RAW));
        assertEquals(3, biomes.changes);
        assertEquals(plains, biomes.get(2, 70, 5));
        assertEquals(plains, biomes.get(-13, -64, -7));
        assertEquals(plains, biomes.get(100001, 319, -99999));
    }

    @Test
    void biomesAreStoredByName() throws IOException {
        BiomeTestSupport.useResolution(BiomeResolution.BLOCK);
        FaweStreamChangeSet history = newHistory(Storage.RAW);
        history.addBiomeChange(1, 2, 3, plains, desert);
        history.close();
        FaweInputStream is = new FaweInputStream(new ByteArrayInputStream(storedBiomes(history)));
        is.skipFully(HEADER_LENGTH);
        assertEquals(1, is.readInt());
        assertEquals(3, is.readInt());
        assertEquals(2, is.readShort());
        assertEquals(1, is.readVarInt());
        assertEquals(0, is.readVarInt());
        assertEquals(plains.id(), is.readUTF());
        assertEquals(1, is.readVarInt());
        assertEquals(desert.id(), is.readUTF());
        assertEquals(-1, is.read());
    }

    @Test
    void newerVersionIsNeitherReadNorOverwritten() throws IOException {
        BiomeTestSupport.useResolution(BiomeResolution.BLOCK);
        writeRawBiomes(os -> {
            os.writeInt(0x46424932);
            os.writeByte(2);
            os.writeInt(1234);
        });
        byte[] content = rawBiomes;
        FaweStreamChangeSet history = newHistory(Storage.RAW);
        Biomes biomes = new Biomes(BiomeResolution.BLOCK);
        biomes.undo(history);
        assertEquals(0, biomes.changes);
        history.addBiomeChange(1, 2, 3, plains, desert);
        history.close();
        assertArrayEquals(content, rawBiomes);
    }

    @Test
    void readsLegacyFileFromDisk() throws IOException {
        BiomeTestSupport.useResolution(BiomeResolution.BLOCK);
        DiskStorageHistory history = (DiskStorageHistory) newHistory(Storage.DISK);
        try (FaweOutputStream os = MainUtil.getCompressedOS(new FileOutputStream(history.getBioFile()), 1)) {
            writeLegacyRecord(os);
        }
        Biomes biomes = new Biomes(BiomeResolution.BLOCK);
        biomes.undo(history);
        assertLegacyCell(biomes, desert, 64);
    }

    @Test
    void biomesCountTowardsMemoryUse() throws IOException {
        BiomeTestSupport.useResolution(BiomeResolution.BLOCK);
        FaweStreamChangeSet history = newHistory(Storage.MEMORY);
        history.addBiomeChange(1, 2, 3, plains, desert);
        history.close();
        assertTrue(history.getCompressedSize() > 0);
    }

    private interface BiomeStream {

        void write(FaweOutputStream os) throws IOException;

    }

    private void writeRawBiomes(BiomeStream content) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (FaweOutputStream os = new FaweOutputStream(bytes)) {
            content.write(os);
        }
        rawBiomes = bytes.toByteArray();
    }

}
