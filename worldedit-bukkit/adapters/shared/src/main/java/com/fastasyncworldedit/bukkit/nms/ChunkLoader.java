package com.fastasyncworldedit.bukkit.nms;

import ca.spottedleaf.moonrise.patches.chunk_system.scheduling.ChunkHolderManager;
import com.fastasyncworldedit.core.Fawe;
import com.fastasyncworldedit.core.util.TaskManager;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import io.papermc.paper.util.MCUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.apache.logging.log4j.Logger;
import org.bukkit.Chunk;
import org.bukkit.craftbukkit.CraftChunk;

import javax.annotation.Nullable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

/**
 * Loads chunks from any thread and keeps them loaded while FAWE works on them.
 */
final class ChunkLoader {

    private static final Logger LOGGER = LogManagerCompat.getLogger();

    private ChunkLoader() {
    }

    static CompletableFuture<LevelChunk> ensureLoaded(ServerLevel serverLevel, int chunkX, int chunkZ) {
        LevelChunk levelChunk = getImmediately(serverLevel, chunkX, chunkZ);
        if (levelChunk != null) {
            return CompletableFuture.completedFuture(levelChunk);
        }
        CompletableFuture<LevelChunk> future = serverLevel
                .getWorld()
                .getChunkAtAsync(chunkX, chunkZ, true, true)
                .thenApply(chunk -> {
                    addTicket(serverLevel, chunkX, chunkZ);
                    try {
                        return toLevelChunk(chunk);
                    } catch (Throwable e) {
                        LOGGER.error("Could not asynchronously load chunk at {},{}", chunkX, chunkZ, e);
                        return null;
                    }
                });
        try {
            if (!future.isCompletedExceptionally() || (future.isDone() && future.get() != null)) {
                return future;
            }
            Throwable t = future.exceptionNow();
            LOGGER.error("Asynchronous chunk load at {},{} exceptionally completed immediately", chunkX, chunkZ, t);
        } catch (InterruptedException | ExecutionException e) {
            LOGGER.error(
                    "Unexpected error when getting completed future at chunk {},{}. Returning to default.",
                    chunkX,
                    chunkZ,
                    e
            );
        }
        return CompletableFuture.supplyAsync(() -> TaskManager.taskManager().sync(() -> serverLevel.getChunk(chunkX, chunkZ)));
    }

    private static LevelChunk toLevelChunk(Chunk chunk) {
        return (LevelChunk) ((CraftChunk) chunk).getHandle(ChunkStatus.FULL);
    }

    @Nullable
    private static LevelChunk getImmediately(ServerLevel serverLevel, int chunkX, int chunkZ) {
        LevelChunk nmsChunk = serverLevel.getChunkSource().getChunkAtIfCachedImmediately(chunkX, chunkZ);
        if (nmsChunk != null) {
            addTicket(serverLevel, chunkX, chunkZ);
            return nmsChunk;
        }
        nmsChunk = serverLevel.getChunkSource().getChunkAtIfLoadedImmediately(chunkX, chunkZ);
        if (nmsChunk != null) {
            addTicket(serverLevel, chunkX, chunkZ);
            return nmsChunk;
        }
        // Avoid "async" methods from the main thread.
        if (Fawe.isMainThread()) {
            return serverLevel.getChunk(chunkX, chunkZ);
        }
        return null;
    }

    private static void addTicket(ServerLevel serverLevel, int chunkX, int chunkZ) {
        // Ensure chunk is definitely loaded before applying a ticket
        MCUtil.MAIN_EXECUTOR.execute(() -> serverLevel
                .getChunkSource()
                .addTicketWithRadius(ChunkHolderManager.UNLOAD_COOLDOWN, new ChunkPos(chunkX, chunkZ), 0));
    }

}
