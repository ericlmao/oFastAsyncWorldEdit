package com.fastasyncworldedit.bukkit.nms;

import com.fastasyncworldedit.bukkit.adapter.NMSAdapter;
import com.fastasyncworldedit.core.math.IntPair;
import com.sk89q.worldedit.blocks.TileEntityBlock;
import com.sk89q.worldedit.math.BlockVector3;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.chunk.LevelChunk;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.enginehub.linbus.tree.LinCompoundTag;

/**
 * Sends chunks and client-only block data to players.
 */
final class ChunkPackets extends NMSAdapter {

    private ChunkPackets() {
    }

    /**
     * Send a chunk to every player tracking it. The packet is created on the main thread, holding the read side of the chunk's
     * send lock so that sections cannot be swapped while they are serialised.
     */
    static void sendChunk(ServerLevel level, int chunkX, int chunkZ) {
        // Only chunks that completed at least one generation step can be tracked by a player
        if (level.getChunkSource().chunkMap.getLatestStatus(ChunkPos.pack(chunkX, chunkZ)) == null) {
            return;
        }
        LevelChunk levelChunk = level.getChunkSource().getChunkAtIfLoadedImmediately(chunkX, chunkZ);
        if (levelChunk == null) {
            return;
        }
        IntPair pair = new IntPair(chunkX, chunkZ);
        String worldName = level.getWorld().getName();
        StampLockHolder lockHolder = new StampLockHolder();
        beginChunkPacketSend(worldName, pair, lockHolder);
        if (lockHolder.chunkLock == null) {
            return;
        }
        MinecraftServer.getServer().execute(() -> {
            try {
                ClientboundLevelChunkWithLightPacket obfuscated = null;
                ClientboundLevelChunkWithLightPacket plain = null;
                for (ServerPlayer player : level.getChunkSource().chunkMap.getPlayers(levelChunk.getPos(), false)) {
                    // Players can have the permission to bypass anti-xray
                    if (level.chunkPacketBlockController.shouldModify(player, levelChunk)) {
                        if (obfuscated == null) {
                            obfuscated = createPacket(level, levelChunk, true);
                        }
                        player.connection.send(obfuscated);
                    } else {
                        if (plain == null) {
                            plain = createPacket(level, levelChunk, false);
                        }
                        player.connection.send(plain);
                    }
                }
            } finally {
                endChunkPacketSend(worldName, pair, lockHolder);
            }
        });
    }

    private static ClientboundLevelChunkWithLightPacket createPacket(ServerLevel level, LevelChunk chunk, boolean antiXray) {
        return new ClientboundLevelChunkWithLightPacket(chunk, level.getLightEngine(), null, null, antiXray);
    }

    static void sendFakeBlockEntity(Player player, BlockVector3 pos, TileEntityBlock tileEntityBlock, LinCompoundTag nbtData) {
        BlockEntityType<?> nativeBlockEntityType = BuiltInRegistries.BLOCK_ENTITY_TYPE
                .getValue(Identifier.parse(tileEntityBlock.getNbtId()));
        if (nativeBlockEntityType == null) {
            return;
        }

        ((CraftPlayer) player).getHandle().connection.send(new ClientboundBlockEntityDataPacket(
                new BlockPos(pos.x(), pos.y(), pos.z()),
                nativeBlockEntityType,
                (CompoundTag) NbtConverter.fromNative(nbtData)
        ));
    }

    static void sendFakeOperator(Player player) {
        ((CraftPlayer) player).getHandle().connection.send(new ClientboundEntityEventPacket(
                ((CraftPlayer) player).getHandle(), (byte) 28
        ));
    }

}
