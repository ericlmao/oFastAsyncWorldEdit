package com.fastasyncworldedit.core.extent.clipboard;

import com.fastasyncworldedit.core.internal.exception.FaweClipboardVersionMismatchException;
import com.fastasyncworldedit.core.jnbt.streamer.IntValueReader;
import com.fastasyncworldedit.core.nbt.FaweCompoundTag;
import com.fastasyncworldedit.core.world.biome.BiomeResolution;
import com.fastasyncworldedit.core.world.biome.BiomeTestSupport;
import com.sk89q.worldedit.extension.platform.Platform;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.util.test.ResourceLockKeys;
import com.sk89q.worldedit.world.biome.BiomeType;
import org.enginehub.linbus.tree.LinCompoundTag;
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
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock(ResourceLockKeys.WORLDEDIT_PLATFORM)
class ClipboardBiomeTest {

    private static final int V2_HEADER = 27;
    private static final int V3_HEADER = 36;

    // More than fit in a byte
    private final BiomeType[] biomes = BiomeTestSupport.biomes(400);

    @TempDir
    private File folder;
    private Platform platform;
    private int files;

    @BeforeEach
    void setUp() {
        platform = BiomeTestSupport.registerPlatform(BiomeResolution.QUART);
    }

    @AfterEach
    void tearDown() {
        BiomeTestSupport.unregisterPlatform(platform);
        BiomeTestSupport.useResolution(null);
    }

    enum Kind {
        CPU,
        MEMORY,
        DISK
    }

    private LinearClipboard newClipboard(Kind kind, int width, int height, int length) {
        if (kind == Kind.MEMORY) {
            assumeLz4();
        }
        BlockVector3 size = BlockVector3.at(width, height, length);
        CuboidRegion region = new CuboidRegion(BlockVector3.ZERO, size.subtract(1, 1, 1));
        return switch (kind) {
            case CPU -> new CPUOptimizedClipboard(region);
            case MEMORY -> new MemoryOptimizedClipboard(region, 1);
            case DISK -> new DiskOptimizedClipboard(size, newFile());
        };
    }

    private File newFile() {
        return new File(folder, files++ + ".bd");
    }

    private static void assumeLz4() {
        boolean available;
        try {
            Class.forName("net.jpountz.lz4.LZ4Factory", false, ClipboardBiomeTest.class.getClassLoader());
            available = true;
        } catch (ClassNotFoundException e) {
            available = false;
        }
        // LZ4 is provided by the platform, so it is not necessarily available to unit tests
        assumeTrue(available, "LZ4 is not on the test classpath");
    }

    private static Stream<Arguments> kindsAndResolutions() {
        return Stream.of(Kind.values()).flatMap(kind -> Stream.of(BiomeResolution.values())
                .map(resolution -> Arguments.of(kind, resolution)));
    }

    /**
     * A biome that differs for every cell of a small clipboard.
     */
    private BiomeType expected(BiomeResolution resolution, int x, int y, int z) {
        int shift = resolution.shift();
        return biomes[((x >> shift) + (z >> shift) * 9 + (y >> shift) * 81) % biomes.length];
    }

    private void fill(LinearClipboard clipboard, BiomeResolution resolution) {
        for (int y = 0; y < clipboard.getHeight(); y++) {
            for (int z = 0; z < clipboard.getLength(); z++) {
                for (int x = 0; x < clipboard.getWidth(); x++) {
                    clipboard.setBiome(x, y, z, expected(resolution, x, y, z));
                }
            }
        }
    }

    private void assertFilled(LinearClipboard clipboard, BiomeResolution resolution) {
        for (int y = 0; y < clipboard.getHeight(); y++) {
            for (int z = 0; z < clipboard.getLength(); z++) {
                for (int x = 0; x < clipboard.getWidth(); x++) {
                    int fx = x;
                    int fy = y;
                    int fz = z;
                    assertSame(
                            expected(resolution, x, y, z),
                            clipboard.getBiomeType(x, y, z),
                            () -> fx + "," + fy + "," + fz + " of " + clipboard.getDimensions()
                    );
                }
            }
        }
    }

    @ParameterizedTest
    @MethodSource("kindsAndResolutions")
    void cellsDoNotShareAnIndex(Kind kind, BiomeResolution resolution) {
        BiomeTestSupport.useResolution(resolution);
        for (int width = 1; width <= 9; width++) {
            for (int length = 1; length <= 9; length++) {
                LinearClipboard clipboard = newClipboard(kind, width, 5, length);
                fill(clipboard, resolution);
                assertFilled(clipboard, resolution);
                clipboard.close();
            }
        }
    }

    @ParameterizedTest
    @MethodSource("kindsAndResolutions")
    void positionsWithoutBiomeAreNullAndSkipped(Kind kind, BiomeResolution resolution) {
        BiomeTestSupport.useResolution(resolution);
        LinearClipboard clipboard = newClipboard(kind, 5, 5, 5);
        assertFalse(clipboard.hasBiomes());
        assertNull(clipboard.getBiomeType(0, 0, 0));
        clipboard.setBiome(4, 4, 4, biomes[300]);
        clipboard.setBiome(0, 0, 0, biomes[1]);
        clipboard.setBiome(0, 0, 0, null);
        assertTrue(clipboard.hasBiomes());
        assertNull(clipboard.getBiomeType(0, 0, 0));
        assertSame(biomes[300], clipboard.getBiomeType(4, 4, 4));

        Map<Integer, Integer> streamed = new HashMap<>();
        clipboard.streamBiomes(new IntValueReader() {
            @Override
            public void applyInt(int index, int value) {
                streamed.put(index, value);
            }
        });
        // The last block is alone in its cell for both resolutions
        assertEquals(Map.of(5 * 5 * 5 - 1, biomes[300].getInternalId()), streamed);
        clipboard.close();
    }

    @Test
    void memoryClipboardKeepsBlocksOfSeveralStorageBlocks() {
        assumeLz4();
        CompressedCharStorage storage = new CompressedCharStorage(
                3 << 20, CompressedCharStorage.createBuffer(), 1, value -> value == 0);
        int[] indices = {0, (1 << 20) - 1, 1 << 20, (2 << 20) + 5, (3 << 20) - 1};
        for (int index : indices) {
            storage.set(index, 0xFFFF - index % 1000);
        }
        for (int index : indices) {
            assertEquals(0xFFFF - index % 1000, storage.get(index));
        }
        assertEquals(0, storage.get(1));
        // Mostly zeros, 6 MiB if uncompressed
        assertTrue(storage.compressedSize() < 100_000);
    }

    @ParameterizedTest
    @EnumSource(BiomeResolution.class)
    void diskClipboardKeepsItsLayoutWhenLoadedAgain(BiomeResolution resolution) {
        BiomeTestSupport.useResolution(resolution);
        DiskOptimizedClipboard clipboard = (DiskOptimizedClipboard) newClipboard(Kind.DISK, 7, 6, 9);
        fill(clipboard, resolution);
        clipboard.close();

        for (BiomeResolution server : BiomeResolution.values()) {
            BiomeTestSupport.useResolution(server);
            DiskOptimizedClipboard loaded = DiskOptimizedClipboard.loadFromFile(clipboard.getFile());
            assertTrue(loaded.hasBiomes());
            assertFilled(loaded, resolution);
            loaded.close();
        }
    }

    private static int legacyIndex(int width, int length, int x, int y, int z) {
        return (x >> 2) + (y >> 2) * (width >> 2) * (length >> 2) + (z >> 2) * (width >> 2);
    }

    private File writeLegacy(int version, int width, int height, int length, boolean withBiomes) throws IOException {
        int header = version == 1 ? 22 : V2_HEADER;
        int volume = width * height * length;
        int biomeSize = withBiomes ? ((height >> 2) + 1) * ((length >> 2) + 1) * ((width >> 2) + 1) : 0;
        ByteBuffer data = ByteBuffer.allocate(header + volume * 2 + biomeSize);
        data.putChar(2, (char) version).putChar(4, (char) width).putChar(6, (char) height).putChar(8, (char) length);
        if (version == 2 && withBiomes) {
            data.put(22, (byte) 1);
        }
        for (int i = 0; i < volume; i++) {
            data.putChar(header + i * 2, (char) (i + 1));
        }
        for (int i = 0; i < biomeSize; i++) {
            data.put(header + volume * 2 + i, (byte) (200 + i));
        }
        File file = newFile();
        Files.write(file.toPath(), data.array());
        return file;
    }

    @ParameterizedTest
    @CsvSource({"1, 8, 8", "2, 8, 8", "1, 5, 7", "2, 5, 7", "2, 3, 3"})
    void legacyDiskClipboardIsReadWithItsOwnFormula(int version, int width, int length) throws IOException {
        for (BiomeResolution resolution : BiomeResolution.values()) {
            BiomeTestSupport.useResolution(resolution);
            File file = writeLegacy(version, width, 9, length, true);
            DiskOptimizedClipboard clipboard = DiskOptimizedClipboard.loadFromFile(file);
            assertTrue(clipboard.hasBiomes());
            for (int y = 0; y < 9; y++) {
                for (int z = 0; z < length; z++) {
                    for (int x = 0; x < width; x++) {
                        int id = 200 + legacyIndex(width, length, x, y, z);
                        assertEquals(id, clipboard.getBiomeType(x, y, z).getInternalId());
                    }
                }
            }
            clipboard.close();
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void biomesCanBeAddedToLegacyDiskClipboard(int version) throws IOException {
        BiomeTestSupport.useResolution(BiomeResolution.BLOCK);
        File file = writeLegacy(version, 8, 8, 8, false);
        byte[] before = Files.readAllBytes(file.toPath());
        BiomeType small = Arrays.stream(biomes).filter(b -> b.getInternalId() > 127 && b.getInternalId() < 256)
                .findFirst().orElseThrow();
        BiomeType large = Arrays.stream(biomes).filter(b -> b.getInternalId() > 255).findFirst().orElseThrow();

        DiskOptimizedClipboard clipboard = DiskOptimizedClipboard.loadFromFile(file);
        assertFalse(clipboard.hasBiomes());
        clipboard.setBiome(7, 7, 7, small);
        // Must not turn into another biome
        clipboard.setBiome(7, 7, 7, large);
        clipboard.close();

        byte[] after = Files.readAllBytes(file.toPath());
        assertEquals(version, ByteBuffer.wrap(after).getChar(2));
        int header = version == 1 ? 22 : V2_HEADER;
        assertArrayEquals(
                Arrays.copyOfRange(before, header, before.length),
                Arrays.copyOfRange(after, header, before.length)
        );
        DiskOptimizedClipboard loaded = DiskOptimizedClipboard.loadFromFile(file);
        assertTrue(loaded.hasBiomes());
        assertSame(small, loaded.getBiomeType(7, 7, 7));
        loaded.close();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, DiskOptimizedClipboard.VERSION + 1, 100})
    void unknownVersionsAreRefusedAndKept(int version) throws IOException {
        DiskOptimizedClipboard clipboard = (DiskOptimizedClipboard) newClipboard(Kind.DISK, 4, 4, 4);
        clipboard.close();
        byte[] data = Files.readAllBytes(clipboard.getFile().toPath());
        ByteBuffer.wrap(data).putChar(2, (char) version);
        Files.write(clipboard.getFile().toPath(), data);

        assertThrows(
                FaweClipboardVersionMismatchException.class,
                () -> DiskOptimizedClipboard.loadFromFile(clipboard.getFile())
        );
        assertThrows(
                FaweClipboardVersionMismatchException.class,
                () -> new DiskOptimizedClipboard(clipboard.getFile(), version)
        );
        assertArrayEquals(data, Files.readAllBytes(clipboard.getFile().toPath()));
    }

    @ParameterizedTest
    @CsvSource({"27, 1", "28, 4"})
    void unknownBiomeStorageIsRefusedAndKept(int position, byte value) throws IOException {
        DiskOptimizedClipboard clipboard = (DiskOptimizedClipboard) newClipboard(Kind.DISK, 4, 4, 4);
        clipboard.setBiome(0, 0, 0, biomes[0]);
        clipboard.close();
        byte[] data = Files.readAllBytes(clipboard.getFile().toPath());
        data[position] = value;
        data[24] = 3; // Pretend there are tile entities
        Files.write(clipboard.getFile().toPath(), data);

        assertThrows(RuntimeException.class, () -> DiskOptimizedClipboard.loadFromFile(clipboard.getFile()));
        assertArrayEquals(data, Files.readAllBytes(clipboard.getFile().toPath()));
    }

    @Test
    void newDiskClipboardUsesTwoBytesPerCell() {
        for (BiomeResolution resolution : BiomeResolution.values()) {
            BiomeTestSupport.useResolution(resolution);
            DiskOptimizedClipboard clipboard = (DiskOptimizedClipboard) newClipboard(Kind.DISK, 5, 5, 5);
            assertEquals(V3_HEADER + 250, clipboard.getFile().length());
            clipboard.setBiome(0, 0, 0, biomes[0]);
            clipboard.close();
            int cells = resolution == BiomeResolution.QUART ? 8 : 125;
            assertEquals(V3_HEADER + 250 + 2 * cells, clipboard.getFile().length());
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 3})
    void biomesAndTilesShareAFile(int version) throws IOException {
        assumeLz4();
        BiomeTestSupport.useResolution(BiomeResolution.BLOCK);
        DiskOptimizedClipboard clipboard = version == 2
                ? DiskOptimizedClipboard.loadFromFile(writeLegacy(2, 8, 8, 8, false))
                : (DiskOptimizedClipboard) newClipboard(Kind.DISK, 8, 8, 8);
        BiomeType biome = Arrays.stream(biomes).filter(b -> b.getInternalId() > 127 && b.getInternalId() < 256)
                .findFirst().orElseThrow();
        for (int x = 0; x < 8; x++) {
            clipboard.tile(x, 2, 3, FaweCompoundTag.of(LinCompoundTag.builder().putString("id", "test:" + x).build()));
        }
        clipboard.close();
        File file = clipboard.getFile();

        // Biomes take the place of the tile entities
        clipboard = DiskOptimizedClipboard.loadFromFile(file);
        assertEquals(8, clipboard.getTileEntities().size());
        clipboard.setBiome(7, 7, 7, biome);
        clipboard.close();

        long length = file.length();
        for (int i = 0; i < 3; i++) {
            clipboard = DiskOptimizedClipboard.loadFromFile(file);
            assertEquals(8, clipboard.getTileEntities().size());
            assertSame(biome, clipboard.getBiomeType(7, 7, 7));
            clipboard.close();
            assertEquals(length, file.length(), "File grows each time it is saved");
        }
    }

}
