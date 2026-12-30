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

package com.sk89q.worldedit.bukkit.adapter;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;

/**
 * Loads the Bukkit implementation adapter for the running server.
 * <p>
 * The adapters in this build are listed in {@value #INDEX}, which is a copy of {@code gradle/minecraft-versions.json}.
 * {@code -Dworldedit.bukkit.adapter=<class name>} overrides the choice.
 */
//FAWE start - select the adapter by data version instead of scanning the jar and trying every class
public class BukkitImplLoader {

    /**
     * System property naming an adapter class to use instead of the one matching the server version.
     */
    public static final String OVERRIDE_PROPERTY = "worldedit.bukkit.adapter";

    private static final Logger LOGGER = LogManagerCompat.getLogger();
    private static final String INDEX = "/fawe-adapters.json";
    private static final String SUPPORT_HINT = """
            There will be no support for block properties, block and entity NBT, biomes or fast block placement.
            Update FastAsyncWorldEdit and your server, and check that they support the same Minecraft version.""";

    private final int dataVersion;
    private final List<AdapterTarget> targets;
    @Nullable
    private final String override;

    /**
     * Create a loader for the adapters in this build.
     *
     * @param dataVersion the data version of the running server
     * @throws AdapterLoadException if the list of adapters is missing or invalid
     */
    public BukkitImplLoader(int dataVersion) throws AdapterLoadException {
        this(dataVersion, readIndex(), System.getProperty(OVERRIDE_PROPERTY));
    }

    BukkitImplLoader(int dataVersion, List<AdapterTarget> targets, @Nullable String override) {
        this.dataVersion = dataVersion;
        this.targets = List.copyOf(targets);
        this.override = override;
    }

    /**
     * Load the adapter for the running server.
     *
     * @return an adapter
     * @throws AdapterLoadException thrown if no adapter supports the server, or if the matching adapter fails to load
     */
    public BukkitImplAdapter<?> loadAdapter() throws AdapterLoadException {
        String className = findClassName();
        try {
            // Do not use another adapter if this one fails: it would be compiled against different Minecraft code.
            return Class.forName(className, true, getClass().getClassLoader())
                    .asSubclass(BukkitImplAdapter.class)
                    .getDeclaredConstructor()
                    .newInstance();
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            throw new AdapterLoadException(
                    "Failed to load the adapter " + className + " for data version " + dataVersion + ".\n" + SUPPORT_HINT, e);
        }
    }

    private String findClassName() throws AdapterLoadException {
        if (override != null) {
            LOGGER.info("Using the adapter {} set with -D{}", override, OVERRIDE_PROPERTY);
            return override;
        }
        AdapterTarget target = select(targets, dataVersion).orElseThrow(() -> new AdapterLoadException(
                "This version of FastAsyncWorldEdit does not support your server version (data version " + dataVersion
                        + "). Supported are " + supportedVersions() + ".\n" + SUPPORT_HINT));
        if (dataVersion > target.dataVersion().max()) {
            LOGGER.warn("This version of FastAsyncWorldEdit was not tested with your server version. It uses the adapter for "
                    + "Minecraft {}. Make a backup before you edit and check for a FastAsyncWorldEdit update.", target.id());
        }
        return target.className();
    }

    private String supportedVersions() {
        return String.join(", ", targets.stream().flatMap(target -> target.minecraft().stream()).toList());
    }

    /**
     * Find the adapter for a server: the newest one that is not newer than the server. Minecraft hotfixes usually keep the
     * internals of their release, so a server between or after the known versions uses the closest older adapter.
     */
    static Optional<AdapterTarget> select(List<AdapterTarget> targets, int dataVersion) {
        return targets.stream()
                .filter(target -> target.dataVersion().min() <= dataVersion)
                .max(Comparator.comparingInt(target -> target.dataVersion().min()));
    }

    static List<AdapterTarget> readIndex() throws AdapterLoadException {
        try (InputStream stream = BukkitImplLoader.class.getResourceAsStream(INDEX)) {
            if (stream == null) {
                throw new AdapterLoadException("The list of adapters " + INDEX + " is missing from the plugin jar");
            }
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return new Gson().fromJson(reader, new TypeToken<List<AdapterTarget>>() {
                }.getType());
            }
        } catch (IOException | JsonParseException e) {
            throw new AdapterLoadException("The list of adapters " + INDEX + " is invalid", e);
        }
    }

    /**
     * One entry of the adapter list.
     *
     * @param id          release line, for example {@code 26.4}
     * @param minecraft   the Minecraft versions the adapter is made for
     * @param dataVersion the data versions of these Minecraft versions
     */
    record AdapterTarget(String id, List<String> minecraft, DataVersionRange dataVersion) {

        /**
         * The build relocates the shared adapter classes into one package per version.
         */
        String className() {
            return "com.fastasyncworldedit.bukkit.nms.v" + id.replace('.', '_') + ".PaperweightFaweAdapter";
        }

    }

    record DataVersionRange(int min, int max) {

    }

}
//FAWE end
