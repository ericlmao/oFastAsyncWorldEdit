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

package com.fastasyncworldedit.bukkit.nms;

import com.sk89q.worldedit.extension.platform.Watchdog;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import org.apache.logging.log4j.Logger;
import org.spigotmc.WatchdogThread;

import java.lang.reflect.Field;
import javax.annotation.Nullable;

/**
 * Keeps the server watchdog quiet during long running operations on the main thread.
 */
final class ServerWatchdog implements Watchdog {

    private static final Logger LOGGER = LogManagerCompat.getLogger();

    private final Field instanceField;
    private final Field lastTickField;

    private ServerWatchdog() throws NoSuchFieldException {
        instanceField = WatchdogThread.class.getDeclaredField("instance");
        instanceField.setAccessible(true);
        lastTickField = WatchdogThread.class.getDeclaredField("lastTick");
        lastTickField.setAccessible(true);
    }

    /**
     * Find the watchdog of the running server.
     *
     * @return the watchdog, or null if its internals are not accessible
     */
    @Nullable
    static Watchdog find() {
        try {
            return new ServerWatchdog();
        } catch (NoSuchFieldException | LinkageError e) {
            LOGGER.warn("Unknown watchdog implementation, the server may stop during long operations", e);
            return null;
        }
    }

    @Override
    public void tick() {
        try {
            WatchdogThread instance = (WatchdogThread) this.instanceField.get(null);
            // The watchdog only starts to measure once the first tick finished
            if ((long) lastTickField.get(instance) != 0) {
                WatchdogThread.tick();
            }
        } catch (IllegalAccessException e) {
            LOGGER.warn("Failed to tick watchdog", e);
        }
    }

}
