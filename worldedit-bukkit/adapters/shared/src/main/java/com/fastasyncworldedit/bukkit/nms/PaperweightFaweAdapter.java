package com.fastasyncworldedit.bukkit.nms;

import com.fastasyncworldedit.bukkit.adapter.FaweAdapter;
import com.fastasyncworldedit.core.extent.processor.PlacementStateProcessor;
import com.fastasyncworldedit.core.extent.processor.lighting.RelighterFactory;
import com.fastasyncworldedit.core.queue.IBatchProcessor;
import com.fastasyncworldedit.core.queue.IChunkGet;
import com.fastasyncworldedit.core.queue.implementation.packet.ChunkPacket;
import com.fastasyncworldedit.core.world.biome.BiomeResolution;
import com.google.common.base.Preconditions;
import com.google.common.collect.Sets;
import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.blocks.BaseItem;
import com.sk89q.worldedit.blocks.BaseItemStack;
import com.sk89q.worldedit.blocks.TileEntityBlock;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.entity.BaseEntity;
import com.sk89q.worldedit.extension.platform.Watchdog;
import com.sk89q.worldedit.extent.Extent;
import com.sk89q.worldedit.function.mask.BlockTypeMask;
import com.sk89q.worldedit.internal.block.BlockStateIdAccess;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import com.sk89q.worldedit.internal.wna.WorldNativeAccess;
import com.sk89q.worldedit.math.BlockVector2;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.registry.state.Property;
import com.sk89q.worldedit.util.Direction;
import com.sk89q.worldedit.util.SideEffect;
import com.sk89q.worldedit.util.formatting.text.Component;
import com.sk89q.worldedit.world.DataFixer;
import com.sk89q.worldedit.world.RegenOptions;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.block.BaseBlock;
import com.sk89q.worldedit.world.block.BlockState;
import com.sk89q.worldedit.world.block.BlockStateHolder;
import com.sk89q.worldedit.world.block.BlockType;
import com.sk89q.worldedit.world.block.BlockTypesCache;
import com.sk89q.worldedit.world.generation.ConfiguredFeatureType;
import com.sk89q.worldedit.world.generation.StructureType;
import com.sk89q.worldedit.world.generation.TreeType;
import com.sk89q.worldedit.world.item.ItemType;
import com.sk89q.worldedit.world.registry.BlockMaterial;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.apache.logging.log4j.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.entity.Player;
import org.enginehub.linbus.tree.LinCompoundTag;
import org.enginehub.linbus.tree.LinTag;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import javax.annotation.Nullable;

/**
 * Implementation of FAWE's Minecraft access. The same source is compiled against every supported Minecraft version; whatever
 * differs between them is in the {@code *Compat} classes, see {@code adapters/README.md}.
 * <p>
 * This class is only the entry point: it maps blocks between FAWE and Minecraft and delegates the rest.
 */
public final class PaperweightFaweAdapter extends FaweAdapter<net.minecraft.nbt.Tag, ServerLevel> {

    private static final Logger LOGGER = LogManagerCompat.getLogger();

    private static final Set<SideEffect> SUPPORTED_SIDE_EFFECTS = Sets.immutableEnumSet(
            SideEffect.HISTORY,
            SideEffect.HEIGHTMAPS,
            SideEffect.LIGHTING,
            SideEffect.NEIGHBORS,
            SideEffect.ENTITY_EVENTS
    );

    private final DataFixer dataFixer = new PaperweightDataConverters(
            SharedConstants.getCurrentVersion().dataVersion().version()
    );
    private final Watchdog watchdog = ServerWatchdog.find();
    private final ItemUseSimulator itemUseSimulator = new ItemUseSimulator();
    private Map<String, List<Property<?>>> allBlockProperties;

    @Override
    public DataFixer getDataFixer() {
        return dataFixer;
    }

    @Override
    public BiomeResolution getBiomeResolution() {
        return BiomeCompat.RESOLUTION;
    }

    @Override
    public boolean supportsWatchdog() {
        return watchdog != null;
    }

    @Override
    public void tickWatchdog() {
        watchdog.tick();
    }

    @Override
    protected ServerLevel getServerLevel(final World world) {
        return ((CraftWorld) world).getHandle();
    }

    // ------------------------------------------------------------------------
    // Registries
    // ------------------------------------------------------------------------

    @Override
    public void initializeRegistries() {
        RegistryInitializer.registerAll();
    }

    @Override
    public void setupFeatures() {
        RegistryInitializer.registerWorldGenTypes();
    }

    @Override
    public Collection<String> getRegisteredDefaultBlockStates() {
        return RegistryInitializer.defaultBlockStates();
    }

    @Override
    public Iterable<NamespacedKey> getRegisteredBiomes() {
        return RegistryInitializer.biomeKeys();
    }

    @Override
    public int getInternalBiomeId(BiomeType biomeType) {
        return RegistryInitializer.biomeId(biomeType);
    }

    @Override
    public Map<String, ? extends Property<?>> getProperties(BlockType blockType) {
        return BlockProperties.getProperties(blockType);
    }

    @Override
    public synchronized Map<String, List<Property<?>>> getAllProperties() {
        if (allBlockProperties == null) {
            allBlockProperties = BlockProperties.all();
        }
        return allBlockProperties;
    }

    @Override
    public BlockMaterial getMaterial(BlockType blockType) {
        return new PaperweightBlockMaterial(ItemConverter.block(blockType));
    }

    @Override
    public synchronized BlockMaterial getMaterial(BlockState state) {
        net.minecraft.world.level.block.state.BlockState blockState = ((CraftBlockData) Bukkit.createBlockData(state.getAsString())).getState();
        return new PaperweightBlockMaterial(blockState.getBlock(), blockState);
    }

    // ------------------------------------------------------------------------
    // Block states
    // ------------------------------------------------------------------------

    @Override
    protected void ensureInit() {
        if (!this.initialised) {
            init();
        }
    }

    private synchronized boolean init() {
        if (ibdToOrdinal != null && ibdToOrdinal[1] != 0) {
            return false;
        }
        ibdToOrdinal = new int[BlockTypesCache.states.length]; // size
        ordinalToIbdID = new int[ibdToOrdinal.length]; // size
        for (int i = 0; i < ibdToOrdinal.length; i++) {
            BlockState blockState = BlockTypesCache.states[i];
            PaperweightBlockMaterial material = (PaperweightBlockMaterial) blockState.getMaterial();
            int id = Block.BLOCK_STATE_REGISTRY.getId(material.getState());
            char ordinal = blockState.getOrdinalChar();
            ibdToOrdinal[id] = ordinal;
            ordinalToIbdID[ordinal] = id;
        }
        initialised = true;
        return true;
    }

    @Deprecated
    @Override
    public BlockState getBlock(Location location) {
        Preconditions.checkNotNull(location);

        int x = location.getBlockX();
        int y = location.getBlockY();
        int z = location.getBlockZ();
        final ServerLevel handle = getServerLevel(location.getWorld());
        LevelChunk chunk = handle.getChunk(x >> 4, z >> 4);
        final BlockPos blockPos = new BlockPos(x, y, z);
        final net.minecraft.world.level.block.state.BlockState blockData = chunk.getBlockState(blockPos);
        BlockState state = adapt(blockData);
        if (state == null) {
            org.bukkit.block.Block bukkitBlock = location.getBlock();
            state = BukkitAdapter.adapt(bukkitBlock.getBlockData());
        }
        return state;
    }

    @Override
    public BaseBlock getFullBlock(final Location location) {
        Preconditions.checkNotNull(location);

        int x = location.getBlockX();
        int y = location.getBlockY();
        int z = location.getBlockZ();

        final ServerLevel handle = getServerLevel(location.getWorld());
        LevelChunk chunk = handle.getChunk(x >> 4, z >> 4);
        final BlockPos blockPos = new BlockPos(x, y, z);
        final net.minecraft.world.level.block.state.BlockState blockData = chunk.getBlockState(blockPos);
        BlockState state = adapt(blockData);
        if (state == null) {
            org.bukkit.block.Block bukkitBlock = location.getBlock();
            state = BukkitAdapter.adapt(bukkitBlock.getBlockData());
        }
        if (state.getBlockType().getMaterial().hasContainer()) {
            // Read the NBT data
            BlockEntity blockEntity = chunk.getBlockEntity(blockPos, LevelChunk.EntityCreationType.CHECK);
            if (blockEntity != null) {
                return state.toBaseBlock(NbtIo.save(blockEntity));
            }
        }

        return state.toBaseBlock();
    }

    @Override
    public OptionalInt getInternalBlockStateId(BlockState state) {
        PaperweightBlockMaterial material = (PaperweightBlockMaterial) state.getMaterial();
        net.minecraft.world.level.block.state.BlockState mcState = material.getState();
        return OptionalInt.of(Block.BLOCK_STATE_REGISTRY.getId(mcState));
    }

    @Override
    public BlockState adapt(BlockData blockData) {
        CraftBlockData cbd = ((CraftBlockData) blockData);
        net.minecraft.world.level.block.state.BlockState ibd = cbd.getState();
        return adapt(ibd);
    }

    public BlockState adapt(net.minecraft.world.level.block.state.BlockState blockState) {
        return BlockTypesCache.states[adaptToChar(blockState)];
    }

    public char adaptToChar(net.minecraft.world.level.block.state.BlockState blockState) {
        int id = Block.BLOCK_STATE_REGISTRY.getId(blockState);
        if (initialised) {
            return (char) ibdToOrdinal[id];
        }
        synchronized (this) {
            if (initialised) {
                return (char) ibdToOrdinal[id];
            }
            try {
                init();
                return (char) ibdToOrdinal[id];
            } catch (ArrayIndexOutOfBoundsException e1) {
                LOGGER.error("Attempted to convert {} with ID {} to char. ibdToOrdinal length: {}. Defaulting to air!",
                        blockState.getBlock(), Block.BLOCK_STATE_REGISTRY.getId(blockState), ibdToOrdinal.length, e1
                );
                return BlockTypesCache.ReservedIDs.AIR;
            }
        }
    }

    public char ibdIDToOrdinal(int id) {
        if (initialised) {
            return (char) ibdToOrdinal[id];
        }
        synchronized (this) {
            if (initialised) {
                return (char) ibdToOrdinal[id];
            }
            init();
            return (char) ibdToOrdinal[id];
        }
    }

    @Override
    public int[] getIbdToOrdinal() {
        if (initialised) {
            return ibdToOrdinal;
        }
        synchronized (this) {
            if (initialised) {
                return ibdToOrdinal;
            }
            init();
            return ibdToOrdinal;
        }
    }

    public int ordinalToIbdID(char ordinal) {
        if (initialised) {
            return ordinalToIbdID[ordinal];
        }
        synchronized (this) {
            if (initialised) {
                return ordinalToIbdID[ordinal];
            }
            init();
            return ordinalToIbdID[ordinal];
        }
    }

    @Override
    public int[] getOrdinalToIbdID() {
        if (initialised) {
            return ordinalToIbdID;
        }
        synchronized (this) {
            if (initialised) {
                return ordinalToIbdID;
            }
            init();
            return ordinalToIbdID;
        }
    }

    @Override
    public <B extends BlockStateHolder<B>> BlockData adapt(B state) {
        PaperweightBlockMaterial material = (PaperweightBlockMaterial) state.getMaterial();
        return material.getBlockData();
    }

    public net.minecraft.world.level.block.state.BlockState adapt(BlockState blockState) {
        return Block.stateById(getOrdinalToIbdID()[blockState.getOrdinal()]);
    }

    @Override
    public OptionalInt getInternalBlockStateId(BlockData data) {
        net.minecraft.world.level.block.state.BlockState state = ((CraftBlockData) data).getState();
        int combinedId = Block.getId(state);
        return combinedId == 0 && state.getBlock() != Blocks.AIR ? OptionalInt.empty() : OptionalInt.of(combinedId);
    }

    @Override
    public boolean canPlaceAt(World world, BlockVector3 blockVector3, BlockState blockState) {
        int internalId = BlockStateIdAccess.getBlockStateId(blockState);
        net.minecraft.world.level.block.state.BlockState blockState1 = Block.stateById(internalId);
        return blockState1.canSurvive(
                getServerLevel(world),
                new BlockPos(blockVector3.x(), blockVector3.y(), blockVector3.z())
        );
    }

    // ------------------------------------------------------------------------
    // Items, entities and NBT
    // ------------------------------------------------------------------------

    @Override
    public Component getRichBlockName(BlockType blockType) {
        return ItemConverter.richName(blockType);
    }

    @Override
    public Component getRichItemName(ItemType itemType) {
        return ItemConverter.richName(itemType);
    }

    @Override
    public Component getRichItemName(BaseItemStack itemStack) {
        return ItemConverter.richName(itemStack);
    }

    @Override
    public org.bukkit.inventory.ItemStack adapt(BaseItemStack baseItemStack) {
        return ItemConverter.toBukkit(baseItemStack);
    }

    @Override
    public BaseItemStack adapt(org.bukkit.inventory.ItemStack itemStack) {
        return ItemConverter.fromBukkit(itemStack);
    }

    @Override
    public boolean simulateItemUse(World world, BlockVector3 position, BaseItem item, Direction face) {
        return itemUseSimulator.use(world, position, item, face);
    }

    @Override
    public BaseEntity getEntity(org.bukkit.entity.Entity entity) {
        return EntityConverter.toWorldEdit(entity);
    }

    @Override
    @Nullable
    public org.bukkit.entity.Entity createEntity(Location location, BaseEntity state) {
        return EntityConverter.spawn(location, state);
    }

    @Override
    public LinTag<?> toNativeLin(net.minecraft.nbt.Tag foreign) {
        return NbtConverter.toNativeLin(foreign);
    }

    @Override
    public net.minecraft.nbt.Tag fromNativeLin(LinTag<?> foreign) {
        return NbtConverter.fromNative(foreign);
    }

    @Override
    public void sendFakeNBT(Player player, BlockVector3 pos, TileEntityBlock tileEntityBlock, LinCompoundTag nbtData) {
        ChunkPackets.sendFakeBlockEntity(player, pos, tileEntityBlock, nbtData);
    }

    @Override
    public void sendFakeOP(Player player) {
        ChunkPackets.sendFakeOperator(player);
    }

    @Override
    public void sendFakeChunk(World world, Player player, ChunkPacket chunkPacket) {
        // No-op: nothing in FAWE creates a ChunkPacket, and packet creation has been unsupported since at least 1.17.1.
        // Keep the override, as the default implementation throws and World#sendFakeChunk is public API.
    }

    // ------------------------------------------------------------------------
    // World access
    // ------------------------------------------------------------------------

    @Override
    public Set<SideEffect> getSupportedSideEffects() {
        return SUPPORTED_SIDE_EFFECTS;
    }

    @Override
    public WorldNativeAccess<?, ?, ?> createWorldNativeAccess(World world) {
        return new PaperweightFaweWorldNativeAccess(this, new WeakReference<>(getServerLevel(world)));
    }

    @Override
    public IChunkGet get(World world, int chunkX, int chunkZ) {
        return new PaperweightGetBlocks(world, chunkX, chunkZ);
    }

    @Override
    public boolean clearContainerBlockContents(World world, BlockVector3 pt) {
        BlockEntity blockEntity = getServerLevel(world).getBlockEntity(new BlockPos(pt.x(), pt.y(), pt.z()));
        if (blockEntity instanceof Clearable clearable) {
            clearable.clearContent();
            return true;
        }
        return false;
    }

    @Override
    public BiomeType getBiome(Location location) {
        ServerLevel level = getServerLevel(location.getWorld());
        // Like vanilla, continue the biomes of the lowest and highest blocks outside of the world
        int y = Math.clamp(location.getBlockY(), level.getMinY(), level.getMaxY());
        LevelChunk chunk = level.getChunk(location.getBlockX() >> 4, location.getBlockZ() >> 4);
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
        return SectionBiomes.get(section.getBiomes(), location.getBlockX(), y, location.getBlockZ(), level);
    }

    @Override
    public void setBiome(Location location, BiomeType biome) {
        // Does not notify players, see #sendBiomeUpdates
        location.getWorld().setBiome(location, BukkitAdapter.adapt(biome));
    }

    @Override
    public void sendBiomeUpdates(World world, Iterable<BlockVector2> chunks) {
        ServerLevel level = getServerLevel(world);
        List<ChunkAccess> nativeChunks = new ArrayList<>();
        for (BlockVector2 chunk : chunks) {
            ChunkAccess nativeChunk = level.getChunk(chunk.x(), chunk.z(), ChunkStatus.BIOMES, false);
            if (nativeChunk != null) {
                nativeChunks.add(nativeChunk);
            }
        }
        level.getChunkSource().chunkMap.resendBiomesForChunks(nativeChunks);
    }

    // ------------------------------------------------------------------------
    // World generation
    // ------------------------------------------------------------------------

    @Override
    protected void preCaptureStates(final ServerLevel serverLevel) {
        FeatureGenerator.startCapture(serverLevel);
    }

    @Override
    protected List<org.bukkit.block.BlockState> getCapturedBlockStatesCopy(final ServerLevel serverLevel) {
        return new ArrayList<>(serverLevel.capturedBlockStates.values());
    }

    @Override
    protected void postCaptureBlockStates(final ServerLevel serverLevel) {
        FeatureGenerator.stopCapture(serverLevel);
    }

    @Override
    public boolean generateTree(TreeType treeType, World world, EditSession session, BlockVector3 pt) {
        return FeatureGenerator.generateTree(getServerLevel(world), treeType, session, pt);
    }

    @Override
    public boolean generateFeature(ConfiguredFeatureType feature, World world, EditSession session, BlockVector3 pt) {
        return FeatureGenerator.generateFeature(getServerLevel(world), feature, session, pt);
    }

    @Override
    public boolean generateStructure(StructureType type, World world, EditSession session, BlockVector3 pt) {
        return FeatureGenerator.generateStructure(getServerLevel(world), type, session, pt);
    }

    @Override
    public boolean regenerate(World bukkitWorld, Region region, Extent target, RegenOptions options) throws Exception {
        return new PaperweightRegen(bukkitWorld, region, target, options).regenerate();
    }

    // ------------------------------------------------------------------------
    // Processors
    // ------------------------------------------------------------------------

    @Override
    public RelighterFactory getRelighterFactory() {
        return new PaperweightStarlightRelighterFactory();
    }

    @Override
    public IBatchProcessor getTickingPostProcessor() {
        return new PaperweightPostProcessor(this);
    }

    @Override
    public PlacementStateProcessor getPlatformPlacementProcessor(Extent extent, BlockTypeMask mask, Region region) {
        return new PaperweightPlacementStateProcessor(extent, mask, region);
    }

}
