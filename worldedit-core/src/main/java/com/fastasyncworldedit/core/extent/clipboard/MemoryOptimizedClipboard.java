package com.fastasyncworldedit.core.extent.clipboard;

import com.fastasyncworldedit.core.configuration.Settings;
import com.fastasyncworldedit.core.jnbt.streamer.IntValueReader;
import com.fastasyncworldedit.core.math.IntTriple;
import com.fastasyncworldedit.core.nbt.FaweCompoundTag;
import com.fastasyncworldedit.core.world.biome.BiomeResolution;
import com.sk89q.jnbt.CompoundTag;
import com.sk89q.jnbt.IntTag;
import com.sk89q.jnbt.Tag;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.biome.BiomeTypes;
import com.sk89q.worldedit.world.block.BaseBlock;
import com.sk89q.worldedit.world.block.BlockState;
import com.sk89q.worldedit.world.block.BlockStateHolder;
import com.sk89q.worldedit.world.block.BlockTypes;
import com.sk89q.worldedit.world.block.BlockTypesCache;

import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

public class MemoryOptimizedClipboard extends LinearClipboard {

    private final byte[] buffer = CompressedCharStorage.createBuffer();
    private final CompressedCharStorage states;
    // Internal ids + 1. 0 means that no biome has been set
    private CompressedCharStorage biomes = null;
    // Only known once biomes are used
    private ClipboardBiomeLayout biomeLayout = null;

    private final HashMap<IntTriple, CompoundTag> nbtMap;

    private final int compressionLevel;

    public MemoryOptimizedClipboard(Region region) {
        this(region, Settings.settings().CLIPBOARD.COMPRESSION_LEVEL);
    }

    public MemoryOptimizedClipboard(Region region, int compressionLevel) {
        super(region.getDimensions(), region.getMinimumPoint());
        states = new CompressedCharStorage(
                getVolume(),
                buffer,
                compressionLevel,
                ordinal -> BlockTypes.getFromStateOrdinal(ordinal).getMaterial().isAir()
        );
        nbtMap = new HashMap<>();
        this.compressionLevel = compressionLevel;
    }


    @Override
    public boolean hasBiomes() {
        return biomes != null;
    }

    @Override
    public boolean setBiome(BlockVector3 position, BiomeType biome) {
        return setBiome(position.x(), position.y(), position.z(), biome);
    }

    @Override
    public boolean setBiome(int x, int y, int z, BiomeType biome) {
        setBiome(getBiomeIndex(x, y, z), biome);
        return true;
    }

    @Override
    public void setBiome(int index, BiomeType biome) {
        if (biomes == null) {
            biomes = new CompressedCharStorage(biomeLayout().size(), buffer, compressionLevel, id -> id == 0);
        }
        biomes.set(index, biome == null ? 0 : biome.getInternalId() + 1);
    }

    @Override
    public void streamBiomes(IntValueReader task) {
        if (!hasBiomes()) {
            return;
        }
        try {
            for (int y = 0; y < getHeight(); y++) {
                for (int z = 0; z < getLength(); z++) {
                    for (int x = 0; x < getWidth(); x++) {
                        int biome = biomes.get(getBiomeIndex(x, y, z));
                        if (biome != 0) {
                            task.applyInt(getIndex(x, y, z), biome - 1);
                        }
                    }
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
            throw new RuntimeException(e);
        }
    }

    @Override
    public BiomeType getBiome(int index) {
        if (!hasBiomes()) {
            return null;
        }
        int biome = biomes.get(index);
        return biome == 0 ? null : BiomeTypes.get(biome - 1);
    }

    @Override
    public BiomeType getBiomeType(int x, int y, int z) {
        return getBiome(getBiomeIndex(x, y, z));
    }

    @Override
    public BiomeType getBiome(BlockVector3 position) {
        return getBiome(getBiomeIndex(position.x(), position.y(), position.z()));
    }

    @Override
    public Collection<CompoundTag> getTileEntities() {
        return nbtMap.values();
    }

    public int getIndex(int x, int y, int z) {
        return x + y * getArea() + z * getWidth();
    }

    public int getBiomeIndex(int x, int y, int z) {
        return biomeLayout().index(x, y, z);
    }

    private ClipboardBiomeLayout biomeLayout() {
        if (biomeLayout == null) {
            biomeLayout = ClipboardBiomeLayout.of(BiomeResolution.current(), getWidth(), getHeight(), getLength());
        }
        return biomeLayout;
    }

    @Override
    public BaseBlock getFullBlock(int x, int y, int z) {
        int index = getIndex(x, y, z);
        return getFullBlock(index);
    }

    private BaseBlock toBaseBlock(BlockState state, int i) {
        if (state.getMaterial().hasContainer() && !nbtMap.isEmpty()) {
            CompoundTag nbt;
            if (nbtMap.size() < 4) {
                nbt = null;
                for (Map.Entry<IntTriple, CompoundTag> entry : nbtMap.entrySet()) {
                    IntTriple trio = entry.getKey();
                    int index = getIndex(trio.x(), trio.y(), trio.z());
                    if (index == i) {
                        nbt = entry.getValue();
                        break;
                    }
                }
            } else {
                int y = i / getArea();
                int newI = i - y * getArea();
                int z = newI / getWidth();
                int x = newI - z * getWidth();
                nbt = nbtMap.get(new IntTriple(x, y, z));
            }
            return state.toBaseBlock(nbt);
        }
        return state.toBaseBlock();
    }

    @Override
    public BaseBlock getFullBlock(int index) {
        return toBaseBlock(getBlock(index), index);
    }

    @Override
    public BlockState getBlock(int index) {
        int combinedID = states.get(index);
        return BlockState.getFromOrdinal(combinedID);
    }

    @Override
    public BlockState getBlock(int x, int y, int z) {
        return getBlock(getIndex(x, y, z));
    }

    public int size() {
        return states.compressedSize() + (biomes == null ? 0 : biomes.compressedSize());
    }

    @Override
    public boolean setTile(int x, int y, int z, CompoundTag tag) {
        final Map<String, Tag<?, ?>> values = new HashMap<>(tag.getValue());
        values.put("x", new IntTag(x));
        values.put("y", new IntTag(y));
        values.put("z", new IntTag(z));
        nbtMap.put(new IntTriple(x, y, z), new CompoundTag(values));
        return true;
    }

    @Override
    public boolean tile(final int x, final int y, final int z, final FaweCompoundTag tile) throws WorldEditException {
        // TODO replace
        return setTile(x, y, z, new CompoundTag(tile.linTag()));
    }

    @Override
    public <B extends BlockStateHolder<B>> boolean setBlock(int x, int y, int z, B block) {
        return setBlock(getIndex(x, y, z), block);
    }

    @Override
    public <B extends BlockStateHolder<B>> boolean setBlock(int index, B block) {
        int ordinal = block.getOrdinal();
        if (ordinal == BlockTypesCache.ReservedIDs.__RESERVED__) {
            ordinal = BlockTypesCache.ReservedIDs.AIR;
        }
        states.set(index, ordinal);
        boolean hasNbt = block instanceof BaseBlock && block.hasNbtData();
        if (hasNbt) {
            int y = index / getArea();
            int newI = index - y * getArea();
            int z = newI / getWidth();
            int x = newI - z * getWidth();
            setTile(x, y, z, block.getNbtData());
        }
        return true;
    }

}
