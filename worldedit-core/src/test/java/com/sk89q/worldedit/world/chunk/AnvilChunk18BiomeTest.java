package com.sk89q.worldedit.world.chunk;

import com.fastasyncworldedit.core.world.biome.BiomeResolution;
import com.fastasyncworldedit.core.world.biome.BiomeTestSupport;
import com.sk89q.jnbt.CompoundTag;
import com.sk89q.worldedit.extension.platform.Platform;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.util.test.ResourceLockKeys;
import com.sk89q.worldedit.world.DataException;
import com.sk89q.worldedit.world.biome.BiomeType;
import org.enginehub.linbus.tree.LinCompoundTag;
import org.enginehub.linbus.tree.LinListTag;
import org.enginehub.linbus.tree.LinStringTag;
import org.enginehub.linbus.tree.LinTagType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock(ResourceLockKeys.WORLDEDIT_PLATFORM)
class AnvilChunk18BiomeTest {

    private final BiomeType[] biomes = BiomeTestSupport.biomes(300);
    private Platform platform;

    @BeforeEach
    void setUp() {
        platform = BiomeTestSupport.registerPlatform(BiomeResolution.QUART);
    }

    @AfterEach
    void tearDown() {
        BiomeTestSupport.unregisterPlatform(platform);
        BiomeTestSupport.useResolution(null);
    }

    private static LinCompoundTag container(String[] palette, long[] data) {
        LinListTag.Builder<LinStringTag> list = LinListTag.builder(LinTagType.stringTag());
        for (String id : palette) {
            list.add(LinStringTag.of(id));
        }
        LinCompoundTag.Builder tag = LinCompoundTag.builder().put("palette", list.build());
        if (data != null) {
            tag.putLongArray("data", data);
        }
        return tag.build();
    }

    private String[] ids(int count) {
        return Arrays.stream(biomes, 0, count).map(BiomeType::id).toArray(String[]::new);
    }

    private static LinCompoundTag.Builder section(int y) {
        return LinCompoundTag.builder().putByte("Y", (byte) y);
    }

    private static AnvilChunk18 chunk(LinCompoundTag... sections) throws DataException {
        LinListTag.Builder<LinCompoundTag> list = LinListTag.builder(LinTagType.compoundTag());
        for (LinCompoundTag section : sections) {
            list.add(section);
        }
        return new AnvilChunk18(
                new CompoundTag(LinCompoundTag.builder().putInt("xPos", 0).putInt("zPos", 0).put("sections", list.build()).build()),
                () -> null
        );
    }

    private static int value(BiomeResolution resolution, int paletteSize, int x, int y, int z) {
        int shift = resolution.shift();
        return ((x >> shift) + (z >> shift) * 5 + (y >> shift) * 7) % paletteSize;
    }

    private static long[] pack(BiomeResolution resolution, int paletteSize, int bits) {
        int perLong = 64 / bits;
        int cells = 16 >> resolution.shift();
        int entries = cells * cells * cells;
        long[] data = new long[(entries + perLong - 1) / perLong];
        for (int i = 0; i < entries; i++) {
            int x = i % cells << resolution.shift();
            int z = i / cells % cells << resolution.shift();
            int y = i / cells / cells << resolution.shift();
            data[i / perLong] |= (long) value(resolution, paletteSize, x, y, z) << i % perLong * bits;
        }
        return data;
    }

    @ParameterizedTest
    @CsvSource({
            "QUART, 2, 1, biomes", "QUART, 3, 2, biomes", "QUART, 7, 3, biomes", "QUART, 20, 5, biomes", "QUART, 64, 6, biomes",
            "BLOCK, 2, 1, biomes", "BLOCK, 3, 2, biomes", "BLOCK, 7, 3, biomes", "BLOCK, 3, 4, biomes", "BLOCK, 300, 9, biomes",
            "QUART, 7, 3, noise_biomes", "BLOCK, 7, 3, noise_biomes"
    })
    void biomesOfBothResolutionsAreRead(BiomeResolution stored, int paletteSize, int bits, String name) throws DataException {
        AnvilChunk18 chunk = chunk(
                section(-4).put("biomes", container(ids(1), null)).build(),
                section(-1).put(name, container(ids(paletteSize), pack(stored, paletteSize, bits))).build()
        );
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    assertSame(
                            biomes[value(stored, paletteSize, x, y, z)],
                            chunk.getBiome(BlockVector3.at(x - 32, y - 16, z + 48))
                    );
                }
            }
        }
        assertSame(biomes[0], chunk.getBiome(BlockVector3.at(3, -64, 9)));
        assertSame(biomes[0], chunk.getBiome(BlockVector3.at(15, -49, 15)));
    }

    @Test
    void biomesArePreferredOverNoiseBiomes() throws DataException {
        AnvilChunk18 chunk = chunk(section(0)
                .put("noise_biomes", container(new String[]{biomes[1].id()}, null))
                .put("biomes", container(new String[]{biomes[2].id()}, null))
                .build());
        assertSame(biomes[2], chunk.getBiome(BlockVector3.ZERO));
    }

    @Test
    void missingAndUnknownBiomesAreNull() throws DataException {
        AnvilChunk18 chunk = chunk(
                section(0).build(),
                section(1).put("biomes", container(new String[]{"fawe_test:not_registered"}, null)).build()
        );
        assertNull(chunk.getBiome(BlockVector3.at(0, 0, 0)));
        assertNull(chunk.getBiome(BlockVector3.at(0, 16, 0)));
        assertNull(chunk.getBiome(BlockVector3.at(0, 32, 0)));
    }

    @Test
    void invalidDataIsReported() throws DataException {
        long[] outsidePalette = new long[4];
        outsidePalette[0] = 7;
        AnvilChunk18 chunk = chunk(
                section(0).put("biomes", container(ids(5), new long[5])).build(),
                section(1).put("biomes", container(ids(5), outsidePalette)).build(),
                section(2).put("biomes", container(ids(5), null)).build(),
                section(3).put("biomes", container(new String[0], null)).build()
        );
        for (int y = 0; y < 64; y += 16) {
            BlockVector3 position = BlockVector3.at(0, y, 0);
            assertThrows(DataException.class, () -> chunk.getBiome(position));
        }
    }

}
