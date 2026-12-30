package com.fastasyncworldedit.bukkit.nms;

import ca.spottedleaf.moonrise.patches.chunk_system.level.entity.ChunkEntitySlices;
import com.fastasyncworldedit.core.configuration.Settings;
import com.fastasyncworldedit.core.nbt.FaweCompoundTag;
import com.fastasyncworldedit.core.queue.IChunkSet;
import com.fastasyncworldedit.core.util.NbtUtils;
import com.sk89q.worldedit.internal.Constants;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.util.SideEffect;
import com.sk89q.worldedit.world.block.BlockTypesCache;
import io.papermc.paper.event.block.BeaconDeactivatedEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.ValueInput;
import org.apache.logging.log4j.Logger;
import org.bukkit.craftbukkit.block.CraftBlock;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.enginehub.linbus.tree.LinCompoundTag;
import org.enginehub.linbus.tree.LinDoubleTag;
import org.enginehub.linbus.tree.LinFloatTag;
import org.enginehub.linbus.tree.LinListTag;
import org.enginehub.linbus.tree.LinStringTag;
import org.enginehub.linbus.tree.LinTagType;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;

/**
 * Applies the entity and block entity part of an edit. Everything here except {@link #get} runs on the main thread.
 */
final class ChunkEntities {

    private static final Logger LOGGER = LogManagerCompat.getLogger();

    private static final MethodHandle REMOVE_GAME_EVENT_LISTENER;
    private static final MethodHandle REMOVE_BLOCK_ENTITY_TICKER;
    private static final Field BLOCK_ENTITY_REMOVED;

    static {
        final MethodHandles.Lookup lookup = MethodHandles.lookup();
        try {
            Method removeGameEventListener = LevelChunk.class.getDeclaredMethod(
                    "removeGameEventListener", BlockEntity.class, ServerLevel.class
            );
            removeGameEventListener.setAccessible(true);
            REMOVE_GAME_EVENT_LISTENER = lookup.unreflect(removeGameEventListener);

            Method removeBlockEntityTicker = LevelChunk.class.getDeclaredMethod("removeBlockEntityTicker", BlockPos.class);
            removeBlockEntityTicker.setAccessible(true);
            REMOVE_BLOCK_ENTITY_TICKER = lookup.unreflect(removeBlockEntityTicker);

            BLOCK_ENTITY_REMOVED = BlockEntity.class.getDeclaredField("remove");
            BLOCK_ENTITY_REMOVED.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private ChunkEntities() {
    }

    static List<Entity> get(LevelChunk chunk) {
        return Optional.ofNullable(chunk.getLevel()
                .moonrise$getEntityLookup()
                .getChunk(chunk.locX, chunk.locZ)).map(ChunkEntitySlices::getAllEntities).orElse(Collections.emptyList());
    }

    /**
     * Remove every block entity whose block the edit overwrites.
     *
     * @param copy receives the removed block entities for history, or null
     * @return removed beacons, whose deactivation has to be announced after the blocks changed. May be null.
     */
    @Nullable
    static List<BlockEntity> removeOverwritten(LevelChunk nmsChunk, IChunkSet set, @Nullable PaperweightGetBlocks_Copy copy) {
        // Remove existing tiles. Create a copy so that we can remove blocks
        Map<BlockPos, BlockEntity> chunkTiles = new HashMap<>(nmsChunk.getBlockEntities());
        List<BlockEntity> beaconEntities = null;
        if (!chunkTiles.isEmpty()) {
            for (Map.Entry<BlockPos, BlockEntity> entry : chunkTiles.entrySet()) {
                final BlockPos pos = entry.getKey();
                final int lx = pos.getX() & 15;
                final int ly = pos.getY();
                final int lz = pos.getZ() & 15;
                final int layer = ly >> 4;
                if (!set.hasSection(layer)) {
                    continue;
                }

                int ordinal = set.getBlock(lx, ly, lz).getOrdinal();
                if (ordinal != BlockTypesCache.ReservedIDs.__RESERVED__) {
                    BlockEntity tile = entry.getValue();
                    if (copy != null) {
                        copy.storeTile(tile);
                    }
                    if (tile instanceof BeaconBlockEntity) {
                        if (beaconEntities == null) {
                            beaconEntities = new ArrayList<>();
                        }
                        beaconEntities.add(tile);
                        removeBeacon(tile, nmsChunk);
                        continue;
                    }
                    nmsChunk.removeBlockEntity(tile.getBlockPos());
                }
            }
        }
        return beaconEntities;
    }

    /**
     * Remove a beacon without the side effects of {@link LevelChunk#removeBlockEntity(BlockPos)}, as those need the block to
     * still be there.
     */
    private static void removeBeacon(BlockEntity beacon, LevelChunk levelChunk) {
        try {
            BlockEntity blockEntity = levelChunk.blockEntities.remove(beacon.getBlockPos());
            if (blockEntity != null) {
                if (!levelChunk.getLevel().isClientSide()) {
                    REMOVE_GAME_EVENT_LISTENER.invoke(levelChunk, beacon, levelChunk.getLevel());
                }
                BLOCK_ENTITY_REMOVED.set(beacon, true);
            }
            REMOVE_BLOCK_ENTITY_TICKER.invoke(levelChunk, beacon.getBlockPos());
        } catch (Throwable throwable) {
            LOGGER.error("Error removing beacon", throwable);
        }
    }

    static void announceDeactivation(List<BlockEntity> beacons) {
        for (BlockEntity beacon : beacons) {
            BeaconBlockEntity.playSound(beacon.getLevel(), beacon.getBlockPos(), SoundEvents.BEACON_DEACTIVATE);
            new BeaconDeactivatedEvent(CraftBlock.at(beacon.getLevel(), beacon.getBlockPos())).callEvent();
        }
    }

    /**
     * Remove the entities the edit removes, and reduce the set to the ones that existed so that history only records those.
     */
    static void removeEntities(ServerLevel nmsWorld, LevelChunk nmsChunk, IChunkSet set, @Nullable PaperweightGetBlocks_Copy copy) {
        Set<UUID> entityRemoves = set.getEntityRemoves();
        Set<UUID> entitiesRemoved = new HashSet<>();
        final List<Entity> entities = get(nmsChunk);

        for (Entity entity : entities) {
            UUID uuid = entity.getUUID();
            if (entityRemoves.contains(uuid)) {
                if (copy != null) {
                    copy.storeEntity(entity);
                }
                entity.discard();
                entitiesRemoved.add(uuid);
                entityRemoves.remove(uuid);
            }
        }
        if (Settings.settings().EXPERIMENTAL.REMOVE_ENTITY_FROM_WORLD_ON_CHUNK_FAIL) {
            for (UUID uuid : entityRemoves) {
                Entity entity = nmsWorld.getEntities().get(uuid);
                if (entity != null) {
                    entity.discard();
                }
            }
        }
        // Only save entities that were actually removed to history
        set.getEntityRemoves().clear();
        set.getEntityRemoves().addAll(entitiesRemoved);
    }

    /**
     * Spawn the entities of the edit. Entities that could not be spawned are dropped from the set, and thereby from history.
     */
    static void createEntities(ServerLevel nmsWorld, IChunkSet set) {
        Iterator<FaweCompoundTag> iterator = set.entities().iterator();
        while (iterator.hasNext()) {
            final FaweCompoundTag nativeTag = iterator.next();
            final LinCompoundTag linTag = nativeTag.linTag();
            final LinStringTag idTag = linTag.findTag("Id", LinTagType.stringTag());
            final LinListTag<LinDoubleTag> posTag = linTag.findListTag("Pos", LinTagType.doubleTag());
            final LinListTag<LinFloatTag> rotTag = linTag.findListTag("Rotation", LinTagType.floatTag());
            if (idTag == null || posTag == null) {
                LOGGER.error("Unknown entity tag: {}", nativeTag);
                continue;
            }
            final double x = posTag.get(0).valueAsDouble();
            final double y = posTag.get(1).valueAsDouble();
            final double z = posTag.get(2).valueAsDouble();
            final float yaw = rotTag == null ? 0 : rotTag.get(0).valueAsFloat();
            final float pitch = rotTag == null ? 0 : rotTag.get(1).valueAsFloat();
            final String id = idTag.value();

            EntityType<?> type = nmsWorld.registryAccess()
                    .lookupOrThrow(Registries.ENTITY_TYPE)
                    .getOptional(Identifier.parse(id))
                    .orElse(null);
            if (type != null) {
                Entity entity = type.create(nmsWorld, EntitySpawnReason.COMMAND);
                if (entity != null) {
                    final LinCompoundTag.Builder toLoadComponentBuilder = linTag.toBuilder();
                    for (final String name : Constants.NO_COPY_ENTITY_NBT_FIELDS) {
                        toLoadComponentBuilder.remove(name);
                    }
                    ValueInput input = NbtIo.createInput(toLoadComponentBuilder.build());
                    entity.load(input);
                    entity.absSnapTo(x, y, z, yaw, pitch);
                    entity.setUUID(NbtUtils.uuid(nativeTag));
                    Runnable onError = () -> LOGGER.warn(
                            "Error creating entity of type `{}` in world `{}` at location `{},{},{}`",
                            id,
                            nmsWorld.getWorld().getName(),
                            x,
                            y,
                            z
                    );
                    if (!set.getSideEffectSet().shouldApply(SideEffect.ENTITY_EVENTS)) {
                        entity.spawnReason = CreatureSpawnEvent.SpawnReason.CUSTOM;
                        entity.generation = false;
                        if (!nmsWorld.moonrise$getEntityLookup().addNewEntity(entity, false)) {
                            onError.run();
                        }
                        continue;
                    }
                    if (!nmsWorld.addFreshEntity(entity, CreatureSpawnEvent.SpawnReason.CUSTOM)) {
                        onError.run();
                        // Unsuccessful create should not be saved to history
                        iterator.remove();
                    }
                }
            }
        }
    }

    static void loadBlockEntities(ServerLevel nmsWorld, IChunkSet set, int bx, int bz) {
        for (final Map.Entry<BlockVector3, FaweCompoundTag> entry : set.tiles().entrySet()) {
            final FaweCompoundTag nativeTag = entry.getValue();
            final BlockVector3 blockHash = entry.getKey();
            final int x = blockHash.x() + bx;
            final int y = blockHash.y();
            final int z = blockHash.z() + bz;
            final BlockPos pos = new BlockPos(x, y, z);

            synchronized (nmsWorld) {
                BlockEntity tileEntity = nmsWorld.getBlockEntity(pos);
                if (tileEntity == null || tileEntity.isRemoved()) {
                    nmsWorld.removeBlockEntity(pos);
                    tileEntity = nmsWorld.getBlockEntity(pos);
                }
                if (tileEntity != null) {
                    ValueInput input = NbtIo.createInput(nativeTag.linTag().toBuilder()
                            .putInt("x", x).putInt("y", y).putInt("z", z)
                            .build()
                    );
                    tileEntity.loadWithComponents(input);
                }
            }
        }
    }

}
