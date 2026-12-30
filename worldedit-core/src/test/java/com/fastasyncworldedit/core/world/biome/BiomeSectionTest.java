package com.fastasyncworldedit.core.world.biome;

import com.sk89q.worldedit.world.biome.BiomeType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Execution(ExecutionMode.SAME_THREAD)
class BiomeSectionTest {

    @ParameterizedTest
    @EnumSource(BiomeResolution.class)
    void newSectionIsUnset(BiomeResolution resolution) {
        BiomeSection section = new BiomeSection(resolution);
        assertSame(resolution, section.resolution());
        assertEquals(resolution.entriesPerSection(), section.size());
        assertEquals(0, section.setCount());
        assertEquals(0, section.paletteSize());
        assertTrue(section.isEmpty());
        assertFalse(section.isFull());
        for (int i = 0; i < section.size(); i++) {
            assertNull(section.get(i));
            assertEquals(0, section.paletteIndex(i));
        }
        assertThrows(IndexOutOfBoundsException.class, () -> section.palette(0));
        assertThrows(IndexOutOfBoundsException.class, () -> section.palette(1));
    }

    @ParameterizedTest
    @EnumSource(BiomeResolution.class)
    void roundTripsEveryPosition(BiomeResolution resolution) {
        BiomeType[] biomes = BiomeTestSupport.biomes(7);
        BiomeSection section = new BiomeSection(resolution);
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    section.set(x, y, z, biomes[resolution.index(x, y, z) % 7]);
                }
            }
        }
        assertTrue(section.isFull());
        assertEquals(7, section.paletteSize());
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int index = resolution.index(x, y, z);
                    assertSame(biomes[index % 7], section.get(x, y, z));
                    assertSame(biomes[index % 7], section.get(index));
                    assertSame(biomes[index % 7], section.palette(section.paletteIndex(index)));
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {8, 9, 255, 256, 257, 700})
    void paletteGrows(int biomeCount) {
        BiomeType[] biomes = BiomeTestSupport.biomes(biomeCount);
        BiomeSection section = new BiomeSection(BiomeResolution.BLOCK);
        for (int i = 0; i < section.size(); i++) {
            section.set(i, biomes[i % biomeCount]);
            // Entries written before the storage changed must survive
            assertSame(biomes[0], section.get(0));
        }
        assertEquals(biomeCount, section.paletteSize());
        assertTrue(section.isFull());
        for (int i = 0; i < section.size(); i++) {
            assertSame(biomes[i % biomeCount], section.get(i));
        }
        BiomeSection copy = section.copy();
        copy.set(0, biomes[1]);
        assertSame(biomes[0], section.get(0));
        assertSame(biomes[1], copy.get(0));
        assertEquals(biomeCount, copy.paletteSize());
    }

    @Test
    void countsSetCells() {
        BiomeType[] biomes = BiomeTestSupport.biomes(2);
        BiomeSection section = new BiomeSection(BiomeResolution.BLOCK);
        section.set(5, biomes[0]);
        section.set(5, biomes[1]);
        section.set(6, null);
        assertEquals(1, section.setCount());
        section.set(5, null);
        assertTrue(section.isEmpty());
        assertNull(section.get(5));
    }

    @Test
    void copyIsIndependent() {
        BiomeType[] biomes = BiomeTestSupport.biomes(3);
        BiomeSection section = new BiomeSection(BiomeResolution.QUART);
        section.set(1, biomes[0]);
        BiomeSection copy = section.copy();
        section.set(1, biomes[1]);
        copy.set(2, biomes[2]);
        assertSame(biomes[0], copy.get(1));
        assertSame(biomes[1], section.get(1));
        assertNull(section.get(2));
        assertEquals(1, section.setCount());
        assertEquals(2, copy.setCount());
    }

}
