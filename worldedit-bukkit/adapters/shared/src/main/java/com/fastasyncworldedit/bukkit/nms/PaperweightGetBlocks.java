package com.fastasyncworldedit.bukkit.nms;

import com.fastasyncworldedit.bukkit.adapter.AbstractBukkitGetBlocks;
import com.fastasyncworldedit.bukkit.adapter.NativeEntityFunctionSet;
import com.fastasyncworldedit.core.FaweCache;
import com.fastasyncworldedit.core.configuration.Settings;
import com.fastasyncworldedit.core.extent.processor.heightmap.HeightMapType;
import com.fastasyncworldedit.core.internal.exception.FaweException;
import com.fastasyncworldedit.core.math.BitArrayUnstretched;
import com.fastasyncworldedit.core.nbt.FaweCompoundTag;
import com.fastasyncworldedit.core.queue.IChunkSet;
import com.fastasyncworldedit.core.util.MathMan;
import com.fastasyncworldedit.core.util.NbtUtils;
import com.fastasyncworldedit.core.util.TaskManager;
import com.fastasyncworldedit.core.util.collection.AdaptedMap;
import com.fastasyncworldedit.core.world.biome.BiomeSection;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.bukkit.BukkitEntity;
import com.sk89q.worldedit.bukkit.WorldEditPlugin;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.util.SideEffect;
import com.sk89q.worldedit.util.formatting.text.TextComponent;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.block.BlockTypesCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.levelgen.Heightmap;
import org.apache.logging.log4j.Logger;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Function;
import javax.annotation.Nullable;

/**
 * Reads a chunk of a server level and applies edits to it.
 *
 * <h2>Locking</h2>
 * <ul>
 *     <li>{@code sectionLocks[i]} guards the cached blocks of a section and swapping that section.</li>
 *     <li>{@link #sectionLock} guards {@link #levelChunk} and {@link #sections}.</li>
 *     <li>A section's lock always comes before {@link #sectionLock}. {@link #reset()} and {@code super.trim(true)} take the lock
 *     of every section, so they must only be called after {@link #sectionLock} was released.</li>
 *     <li>The monitor of this object comes before both. Code that holds one of them must not take it, see {@link #getChunk()}.</li>
 * </ul>
 */
final class PaperweightGetBlocks extends AbstractBukkitGetBlocks<ServerLevel, LevelChunk> {

    private static final Logger LOGGER = LogManagerCompat.getLogger();

    private static final Function<BlockPos, BlockVector3> TO_WORLDEDIT = v -> BlockVector3.at(v.getX(), v.getY(), v.getZ());

    private final PaperweightFaweAdapter adapter = (PaperweightFaweAdapter) WorldEditPlugin
            .getInstance()
            .getBukkitImplAdapter();
    private final ReadWriteLock sectionLock = new ReentrantReadWriteLock();
    private final IdMap<Holder<Biome>> biomes;
    private final ChunkLight light;
    private final Object sendLock = new Object();
    private volatile LevelChunk levelChunk;
    private volatile LevelChunkSection[] sections;

    PaperweightGetBlocks(World world, int chunkX, int chunkZ) {
        this(((CraftWorld) world).getHandle(), chunkX, chunkZ);
    }

    PaperweightGetBlocks(ServerLevel serverLevel, int chunkX, int chunkZ) {
        super(serverLevel, chunkX, chunkZ, serverLevel.getMinY(), serverLevel.getMaxY() - 1);
        this.biomes = serverLevel.registryAccess().lookupOrThrow(Registries.BIOME).asHolderIdMap();
        this.light = new ChunkLight(serverLevel, this::getChunk, getMinSectionPosition(), getSectionCount());
    }

    @Override
    public void setLightingToGet(char[][] light, int minSectionPosition, int maxSectionPosition) {
        setLight(LightLayer.BLOCK, light, minSectionPosition, maxSectionPosition);
    }

    @Override
    public void setSkyLightingToGet(char[][] light, int minSectionPosition, int maxSectionPosition) {
        setLight(LightLayer.SKY, light, minSectionPosition, maxSectionPosition);
    }

    private void setLight(LightLayer type, char[][] values, int minSectionPosition, int maxSectionPosition) {
        if (values == null) {
            return;
        }
        try {
            light.set(type, values, minSectionPosition, maxSectionPosition);
        } catch (Throwable e) {
            LOGGER.error("Error setting {} light at chunk {},{}", type, chunkX, chunkZ, e);
        }
    }

    @Override
    public void removeSectionLighting(int layer, boolean sky) {
        light.remove(layer, sky);
    }

    @Override
    public int getSkyLight(int x, int y, int z) {
        return light.getSky(x, y, z);
    }

    @Override
    public int getEmittedLight(int x, int y, int z) {
        return light.getBlock(x, y, z);
    }

    @Override
    public void setHeightmapToGet(HeightMapType type, int[] data) {
        BitArrayUnstretched bitArray = new BitArrayUnstretched(heightmapBits(), 256);
        bitArray.fromRaw(data);
        Heightmap.Types nativeType = Heightmap.Types.valueOf(type.name());
        Heightmap heightMap = getChunk().heightmaps.get(nativeType);
        heightMap.setRawData(getChunk(), nativeType, bitArray.getData());
    }

    @Override
    public int[] getHeightMap(HeightMapType type) {
        long[] data = getChunk().heightmaps.get(Heightmap.Types.valueOf(type.name())).getRawData();
        return new BitArrayUnstretched(heightmapBits(), 256, data).toRaw(new int[256]);
    }

    private int heightmapBits() {
        // height + 1 to match server internal
        return MathMan.log2nlz(getChunk().getHeight() + 1);
    }

    @Override
    public BiomeType getBiomeType(int x, int y, int z) {
        LevelChunkSection section = getSections(false)[(y >> 4) - getMinSectionPosition()];
        return SectionBiomes.get(section.getBiomes(), x, y, z, serverLevel);
    }

    @Override
    public FaweCompoundTag tile(final int x, final int y, final int z) {
        BlockEntity blockEntity = getChunk().getBlockEntity(new BlockPos(
                (x & 15) + (chunkX << 4),
                y,
                (z & 15) + (chunkZ << 4)
        ));
        return blockEntity == null ? null : NbtIo.lazy(blockEntity);
    }

    @Override
    public Map<BlockVector3, FaweCompoundTag> tiles() {
        Map<BlockPos, BlockEntity> nmsTiles = getChunk().getBlockEntities();
        if (nmsTiles.isEmpty()) {
            return Collections.emptyMap();
        }
        return AdaptedMap.immutable(nmsTiles, TO_WORLDEDIT, NbtIo::lazy);
    }

    @Override
    public @Nullable FaweCompoundTag entity(final UUID uuid) {
        for (Entity entity : ChunkEntities.get(getChunk())) {
            if (entity.getUUID().equals(uuid)) {
                return FaweCompoundTag.of(BukkitAdapter.adapt(entity.getBukkitEntity()).getState().getNbt());
            }
        }
        for (FaweCompoundTag tag : entities()) {
            if (uuid.equals(NbtUtils.uuid(tag))) {
                return tag;
            }
        }
        return null;
    }

    @Override
    public Collection<FaweCompoundTag> entities() {
        List<Entity> entities = ChunkEntities.get(getChunk());
        if (entities.isEmpty()) {
            return Collections.emptyList();
        }
        return new NativeEntityFunctionSet<>(entities, Entity::getUUID, NbtIo::snapshot);
    }

    @Override
    public Set<com.sk89q.worldedit.entity.Entity> getFullEntities() {
        List<Entity> entities = ChunkEntities.get(getChunk());
        if (entities.isEmpty()) {
            return Collections.emptySet();
        }
        return new NativeEntityFunctionSet<>(entities, Entity::getUUID, e -> new BukkitEntity(e.getBukkitEntity()));
    }

    @Override
    public CompletableFuture<LevelChunk> ensureLoaded(ServerLevel nmsWorld) {
        return ChunkLoader.ensureLoaded(nmsWorld, chunkX, chunkZ);
    }

    @Override
    protected <T extends Future<T>> T internalCall(
            IChunkSet set,
            Runnable finalizer,
            int copyKey,
            LevelChunk nmsChunk,
            ServerLevel nmsWorld
    ) throws Exception {
        PaperweightGetBlocks_Copy copy = createCopy ? new PaperweightGetBlocks_Copy(nmsChunk) : null;
        if (copy != null && copies.putIfAbsent(copyKey, copy) != null) {
            throw new IllegalStateException("Copy key already used.");
        }
        //TODO: optimise
        List<BlockEntity> beacons = TaskManager.taskManager().sync(() -> ChunkEntities.removeOverwritten(nmsChunk, set, copy));

        synchronized (nmsChunk) {
            boolean blocksChanged = applySections(set, nmsChunk, copy);

            set.getHeightMaps().forEach(this::setHeightmapToGet);
            setLightingToGet(set.getLight(), set.getMinSectionPosition(), set.getMaxSectionPosition());
            setSkyLightingToGet(set.getSkyLight(), set.getMinSectionPosition(), set.getMaxSectionPosition());

            // The order of these tasks matters, they run one after another on the main thread
            List<Runnable> syncTasks = new ArrayList<>();
            if (beacons != null) {
                syncTasks.add(() -> ChunkEntities.announceDeactivation(beacons));
            }
            if (set.getEntityRemoves() != null && !set.getEntityRemoves().isEmpty()) {
                syncTasks.add(() -> ChunkEntities.removeEntities(nmsWorld, nmsChunk, set, copy));
            }
            if (set.entities() != null && !set.entities().isEmpty()) {
                syncTasks.add(() -> ChunkEntities.createEntities(nmsWorld, set));
            }
            if (set.tiles() != null && !set.tiles().isEmpty()) {
                syncTasks.add(() -> ChunkEntities.loadBlockEntities(nmsWorld, set, chunkX << 4, chunkZ << 4));
            }

            boolean biomesChanged = set.getBiomes() != null;
            if (!blocksChanged && !biomesChanged && !light.isUpdated()) {
                return handleCallFinalizer(syncTasks, null, finalizer);
            }
            syncTasks.add(() -> {
                // Set Modified
                nmsChunk.setLightCorrect(true);
                nmsChunk.mustNotSave = false;
            });
            // The relighter sends the chunk once it is done, but it only looks at chunks with changed blocks
            boolean relighterSends = set.getSideEffectSet().shouldApply(SideEffect.LIGHTING)
                    && Settings.settings().LIGHTING.DELAY_PACKET_SENDING
                    && (!biomesChanged || blocksChanged || light.isUpdated() && set.getBitMask() != 0);
            return handleCallFinalizer(syncTasks, () -> {
                if (!relighterSends) {
                    this.send();
                }
                if (finalizer != null) {
                    finalizer.run();
                }
            }, finalizer);
        }
    }

    /**
     * Write the blocks and biomes of an edit to the sections of the chunk.
     *
     * @return if the edit contains blocks
     */
    private boolean applySections(IChunkSet set, LevelChunk nmsChunk, @Nullable PaperweightGetBlocks_Copy copy)
            throws IllegalAccessException {
        BiomeSection[] setBiomes = set.getBiomes();
        boolean blocksChanged = false;
        for (int layer = getMinSectionPosition(); layer <= getMaxSectionPosition(); layer++) {
            BiomeSection sectionBiomes = null;
            if (setBiomes != null && layer >= set.getMinSectionPosition() && layer <= set.getMaxSectionPosition()) {
                sectionBiomes = setBiomes[layer - set.getMinSectionPosition()];
            }
            if (set.hasSection(layer)) {
                blocksChanged = true;
                applyBlocks(set, layer, sectionBiomes, nmsChunk, copy);
            } else if (sectionBiomes != null) {
                applyBiomes(layer, sectionBiomes, nmsChunk, copy);
            }
        }
        return blocksChanged;
    }

    private void applyBiomes(
            int layer,
            BiomeSection sectionBiomes,
            LevelChunk nmsChunk,
            @Nullable PaperweightGetBlocks_Copy copy
    ) {
        int index = layer - getMinSectionPosition();
        LevelChunkSection[] nmsSections = nmsChunk.getSections();
        synchronized (super.sectionLocks[index]) {
            LevelChunkSection existing = nmsSections[index];
            if (copy != null) {
                copy.storeBiomes(index, biomesOf(existing));
            }
            if (existing == null) {
                if (createSection(layer, new char[4096], sectionBiomes, nmsChunk)) {
                    return;
                }
                existing = nmsSections[index];
                if (existing == null) {
                    logNullSection(index);
                    return;
                }
            }
            ChunkSections.setBiomes(serverLevel, chunkPos, existing, SectionBiomes.withChanges(existing.getBiomes(), sectionBiomes, biomes));
        }
    }

    private void applyBlocks(
            IChunkSet set,
            int layer,
            @Nullable BiomeSection sectionBiomes,
            LevelChunk nmsChunk,
            @Nullable PaperweightGetBlocks_Copy copy
    ) throws IllegalAccessException {
        int index = layer - getMinSectionPosition();
        LevelChunkSection[] nmsSections = nmsChunk.getSections();

        // ChunkSections#create merges the current blocks into this array, which then becomes the cached state of this GET. It
        // has to be a copy, as the SET is still used for history.
        char[] merged = set.load(layer).clone();

        // synchronise on internal section to avoid circular locking with a continuing edit if the chunk was
        // submitted to keep loaded internal chunks to queue target size.
        synchronized (super.sectionLocks[index]) {
            LevelChunkSection existing = nmsSections[index];
            // Don't attempt to tick section whilst we're editing
            if (existing != null) {
                ChunkSections.clearCounts(existing);
                // History and the merge below have to use the blocks that are in the world right now
                refreshCache(layer, existing, nmsChunk);
            }
            storeHistory(copy, layer, existing, sectionBiomes != null);

            if (existing == null) {
                if (createSection(layer, merged, sectionBiomes, nmsChunk)) {
                    return;
                }
                existing = nmsSections[index];
                if (existing == null) {
                    logNullSection(index);
                    return;
                }
                refreshCache(layer, existing, nmsChunk);
                storeHistory(copy, layer, existing, sectionBiomes != null);
            }

            //ensure that the server doesn't try to tick the chunksection while we're editing it. (Again)
            ChunkSections.clearCounts(existing);

            PalettedContainerRO<Holder<Biome>> existingBiomes = existing.getBiomes();
            PalettedContainer<Holder<Biome>> newBiomes = sectionBiomes != null
                    ? SectionBiomes.withChanges(existingBiomes, sectionBiomes, biomes)
                    : (PalettedContainer<Holder<Biome>>) existingBiomes;
            LevelChunkSection created = ChunkSections.create(
                    layer,
                    this::load,
                    merged,
                    adapter,
                    serverLevel.palettedContainerFactory().blockStatesStrategy(),
                    newBiomes
            );
            if (ChunkSections.replace(serverLevel, chunkPos, nmsSections, existing, created, index)) {
                updateGet(nmsChunk, created, merged, index);
            } else {
                logNullSection(index);
            }
        }
    }

    private void storeHistory(
            @Nullable PaperweightGetBlocks_Copy copy,
            int layer,
            @Nullable LevelChunkSection existing,
            boolean withBiomes
    ) {
        if (copy == null) {
            return;
        }
        int index = layer - getMinSectionPosition();
        copy.storeSection(index, load(layer).clone());
        if (withBiomes) {
            copy.storeBiomes(index, biomesOf(existing));
        }
    }

    private PalettedContainerRO<Holder<Biome>> biomesOf(@Nullable LevelChunkSection section) {
        return section != null ? section.getBiomes() : serverLevel.palettedContainerFactory().createForBiomes();
    }

    /**
     * Fill a section the chunk does not have yet. The caller has to hold the section's lock.
     *
     * @return false if the server created the section in the meantime
     */
    private boolean createSection(int layer, char[] blocks, @Nullable BiomeSection sectionBiomes, LevelChunk nmsChunk) {
        int index = layer - getMinSectionPosition();
        PalettedContainerFactory factory = serverLevel.palettedContainerFactory();
        // If this fails, callers have to go on with the original.
        char[] filled = blocks.clone();
        for (int i = 0; i < filled.length; i++) {
            if (filled[i] == BlockTypesCache.ReservedIDs.__RESERVED__) {
                filled[i] = BlockTypesCache.ReservedIDs.AIR;
            }
        }
        LevelChunkSection created = ChunkSections.create(
                layer,
                null,
                filled,
                adapter,
                factory.blockStatesStrategy(),
                SectionBiomes.create(sectionBiomes, factory, biomes)
        );
        if (!ChunkSections.replace(serverLevel, chunkPos, nmsChunk.getSections(), null, created, index)) {
            return false;
        }
        updateGet(nmsChunk, created, filled, index);
        return true;
    }

    private void logNullSection(int index) {
        LOGGER.error("Skipping invalid null section. chunk: {}, {} layer: {}", chunkX, chunkZ, index);
    }

    /**
     * Drop cached blocks that no longer match the server, so that merging an edit with them does not revert changes. The caller
     * has to hold the section's lock.
     */
    private void refreshCache(int layer, LevelChunkSection existing, LevelChunk nmsChunk) {
        int index = layer - getMinSectionPosition();
        boolean resetAll = false;
        sectionLock.writeLock().lock();
        try {
            if (this.getChunk() != nmsChunk) {
                this.levelChunk = nmsChunk;
                this.sections = null;
                resetAll = true;
            } else if (existing != getSections(false)[index]) {
                this.sections[index] = existing;
                resetAll = true;
            } else if (!Arrays.equals(update(index, new char[4096], true), load(layer))) {
                // Safe under sectionLock: it only takes this section's lock, which we already hold.
                this.reset(layer);
            }
        } finally {
            sectionLock.writeLock().unlock();
        }
        // reset() takes every section's lock. See the locking notes of this class.
        if (resetAll) {
            this.reset();
        }
    }

    private void updateGet(LevelChunk nmsChunk, LevelChunkSection section, char[] arr, int layer) {
        boolean resetAll = false;
        sectionLock.writeLock().lock();
        try {
            if (this.getChunk() != nmsChunk) {
                this.levelChunk = nmsChunk;
                this.sections = null;
                resetAll = true;
            }
            if (this.sections == null) {
                this.sections = nmsChunk.getSections().clone();
            }
            this.sections[layer] = section;
        } finally {
            sectionLock.writeLock().unlock();
        }
        // reset() takes every section's lock. See the locking notes of this class. Must run before blocks[layer] is set, or it
        // would clear the new array.
        if (resetAll) {
            this.reset();
        }
        this.blocks[layer] = arr;
    }

    @Override
    public void send() {
        synchronized (sendLock) {
            ChunkPackets.sendChunk(serverLevel, chunkX, chunkZ);
        }
    }

    /**
     * Update a given (nullable) data array to the current data stored in the server's chunk. Not synchronised, as that should
     * be handled by this method's caller.
     *
     * @param layer      layer index (0 may denote a negative layer in the world, e.g. at y=-32)
     * @param data       array to be updated/filled with data or null
     * @param aggressive if the cached section array should be re-acquired.
     * @return the given array to be filled with data, or a new array if null is given.
     */
    @Override
    public char[] update(int layer, char[] data, boolean aggressive) {
        LevelChunkSection section = getSections(aggressive)[layer];
        if (section == null) {
            data = new char[4096];
            Arrays.fill(data, (char) BlockTypesCache.ReservedIDs.AIR);
            return data;
        }
        if (data == null || data == FaweCache.INSTANCE.EMPTY_CHAR_4096 || data.length != 4096) {
            data = new char[4096];
        }
        ChunkSections.read(section, data, adapter);
        return data;
    }

    private LevelChunkSection[] getSections(boolean force) {
        force &= forceLoadSections;
        LevelChunkSection[] tmp = sections;
        if (tmp == null || force) {
            sectionLock.writeLock().lock();
            try {
                tmp = sections;
                if (tmp == null || force) {
                    sections = tmp = getChunk().getSections().clone();
                }
            } finally {
                sectionLock.writeLock().unlock();
            }
        }
        return tmp;
    }

    /**
     * Get the chunk, and load it if needed.
     * <p>
     * Readers call this while they hold the lock of a section, so it takes no lock. Threads that load the chunk at the same time
     * get the same one.
     */
    public LevelChunk getChunk() {
        LevelChunk levelChunk = this.levelChunk;
        if (levelChunk == null) {
            try {
                this.levelChunk = levelChunk = ensureLoaded(this.serverLevel).get();
            } catch (InterruptedException | ExecutionException e) {
                LOGGER.error("Could not get chunk at {},{}", chunkX, chunkZ, e);
                throw new FaweException(
                        TextComponent.of("Could not get chunk at " + chunkX + "," + chunkZ + ": " + e.getMessage()),
                        FaweException.Type.OTHER,
                        false
                );
            }
        }
        return levelChunk;
    }

    @Override
    public boolean hasSection(int layer) {
        return getSections(false)[layer - getMinSectionPosition()] != null;
    }

    @Override
    public boolean hasNonEmptySection(int layer) {
        LevelChunkSection section = getSections(false)[layer - getMinSectionPosition()];
        return section != null && !section.hasOnlyAir();
    }

    @Override
    public boolean trim(boolean aggressive) {
        synchronized (this) {
            if (sections == null && (!aggressive || levelChunk == null)) {
                light.reset();
                return !aggressive || super.trim(true);
            }
        }
        if (aggressive) {
            sectionLock.writeLock().lock();
            try {
                light.reset();
                sections = null;
                levelChunk = null;
            } finally {
                sectionLock.writeLock().unlock();
            }
            // Takes every section's lock. See the locking notes of this class.
            return super.trim(true);
        }
        synchronized (this) {
            for (int layer = getMinSectionPosition(); layer <= getMaxSectionPosition(); layer++) {
                int index = layer - getMinSectionPosition();
                if (!hasSection(layer) || super.blocks[index] == null) {
                    continue;
                }
                // If there is only one block, then nothing can have changed, i.e. the cached blocks are still correct.
                if (!ChunkSections.isSingleValued(getSections(true)[index])) {
                    super.trim(false, layer);
                }
            }
            return true;
        }
    }

}
