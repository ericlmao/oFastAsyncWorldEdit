/*
 * WorldEdit, a Minecraft world manipulation toolkit
 * Copyright (C) sk89q <http://www.sk89q.com>
 * Copyright (C) WorldEdit team and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

// $Id$

package com.sk89q.worldedit.world.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ZippedMcRegionChunkStoreTest {

    private static final String FILE = "r.0.0.mca";

    @TempDir
    private Path folder;

    /** Every entry contains its own path. */
    private ZippedMcRegionChunkStore storeOf(String... entries) throws IOException {
        Path file = folder.resolve("snapshot.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(file))) {
            for (String entry : entries) {
                out.putNextEntry(new ZipEntry(entry));
                out.write(entry.getBytes(StandardCharsets.UTF_8));
            }
        }
        return new ZippedMcRegionChunkStore(file.toFile());
    }

    private static String read(ZippedMcRegionChunkStore store, String folderOverride) throws Exception {
        try (InputStream in = store.getInputStream(FILE, "world", folderOverride)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void readsTheOverworldOfTheLayoutWithAllDimensions() throws Exception {
        String overworld = "world/dimensions/minecraft/overworld/";
        try (ZippedMcRegionChunkStore store = storeOf(
                "world/dimensions/minecraft/the_nether/entities/" + FILE,
                "world/dimensions/minecraft/the_nether/region/" + FILE,
                "world/dimensions/minecraft/overworld_2/region/" + FILE,
                overworld + "entities/" + FILE,
                overworld + "poi/" + FILE,
                overworld + "region/" + FILE
        )) {
            assertEquals(overworld + "region/" + FILE, read(store, null));
            assertEquals(overworld + "entities/" + FILE, read(store, "entities"));
            assertEquals(overworld + "region/" + FILE, read(store, null));
        }
    }

    @Test
    void readsTheOldLayout() throws Exception {
        try (ZippedMcRegionChunkStore store = storeOf("world/poi/" + FILE, "world/region/" + FILE, "world/entities/" + FILE)) {
            assertEquals("world/region/" + FILE, read(store, null));
            assertEquals("world/entities/" + FILE, read(store, "entities"));
        }
    }

    @Test
    void doesNotUseAnotherDimensionInstead() throws Exception {
        try (ZippedMcRegionChunkStore store = storeOf("world/dimensions/minecraft/the_end/region/" + FILE)) {
            assertThrows(MissingWorldException.class, () -> read(store, null));
        }
    }

}
