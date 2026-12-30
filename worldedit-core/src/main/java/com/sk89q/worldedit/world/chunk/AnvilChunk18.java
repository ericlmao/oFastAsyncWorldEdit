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

package com.sk89q.worldedit.world.chunk;

import com.fastasyncworldedit.core.world.biome.BiomeResolution;
import com.fastasyncworldedit.core.world.biome.BiomeSection;
import com.sk89q.jnbt.CompoundTag;
import com.sk89q.jnbt.IntTag;
import com.sk89q.jnbt.ListTag;
import com.sk89q.jnbt.NBTUtils;
import com.sk89q.jnbt.Tag;
import com.sk89q.worldedit.entity.BaseEntity;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.registry.state.Property;
import com.sk89q.worldedit.util.concurrency.LazyReference;
import com.sk89q.worldedit.world.DataException;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.biome.BiomeTypes;
import com.sk89q.worldedit.world.block.BaseBlock;
import com.sk89q.worldedit.world.block.BlockState;
import com.sk89q.worldedit.world.block.BlockType;
import com.sk89q.worldedit.world.block.BlockTypes;
import com.sk89q.worldedit.world.entity.EntityTypes;
import com.sk89q.worldedit.world.storage.InvalidFormatException;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import org.enginehub.linbus.tree.LinCompoundTag;
import org.enginehub.linbus.tree.LinListTag;
import org.enginehub.linbus.tree.LinLongArrayTag;
import org.enginehub.linbus.tree.LinStringTag;
import org.enginehub.linbus.tree.LinTag;
import org.enginehub.linbus.tree.LinTagType;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The chunk format for Minecraft 1.18 and newer
 */
public class AnvilChunk18 implements Chunk {

    private final CompoundTag rootTag;
    private final Supplier<LinCompoundTag> entityTagSupplier;
    private final Int2ObjectOpenHashMap<BlockState[]> blocks;
    private final int rootX;
    private final int rootZ;

    private Map<BlockVector3, Map<String, Tag<?, ?>>> tileEntities;
    private List<BaseEntity> entities;
    //FAWE start - biome restore
    private Int2ObjectOpenHashMap<LinCompoundTag> biomeTags;
    private final Int2ObjectOpenHashMap<BiomeSection> biomes = new Int2ObjectOpenHashMap<>();
    //FAWE end

    /**
     * Construct the chunk with a compound tag.
     *
     * @param tag the tag to read
     * @throws DataException on a data error
     */
    public AnvilChunk18(CompoundTag tag, Supplier<LinCompoundTag> entityTag) throws DataException {
        rootTag = tag;
        entityTagSupplier = entityTag;

        rootX = NBTUtils.getChildTag(rootTag.getValue(), "xPos", IntTag.class).getValue();
        rootZ = NBTUtils.getChildTag(rootTag.getValue(), "zPos", IntTag.class).getValue();

        List<Tag> sections = NBTUtils.getChildTag(rootTag.getValue(), "sections", ListTag.class).getValue();
        blocks = new Int2ObjectOpenHashMap<>(sections.size());

        for (Tag rawSectionTag : sections) {
            if (!(rawSectionTag instanceof CompoundTag)) {
                continue;
            }

            var sectionTag = ((CompoundTag) rawSectionTag).toLinTag();
            Object yValue = sectionTag.value().get("Y").value(); // sometimes a byte, sometimes an int
            if (!(yValue instanceof Number)) {
                throw new InvalidFormatException("Y is not numeric: " + yValue);
            }
            int y = ((Number) yValue).intValue();

            var blockStatesTag = sectionTag.findTag("block_states", LinTagType.compoundTag()); // null for sections outside
                                                                                                  // of the world limits
            if (blockStatesTag == null) {
                // null for sections outside the world limits
                continue;
            }
            // parse palette
            //FAWE start - entries can be strings
            var paletteEntries = blockStatesTag.getTag("palette", LinTagType.listTag()).value();
            //FAWE end
            int paletteSize = paletteEntries.size();
            if (paletteSize == 0) {
                continue;
            }
            BlockState[] palette = new BlockState[paletteSize];
            for (int paletteEntryId = 0; paletteEntryId < paletteSize; paletteEntryId++) {
                //FAWE start - entries can be strings
                LinTag<?> rawPaletteEntry = paletteEntries.get(paletteEntryId);
                if (rawPaletteEntry instanceof LinCompoundTag wrapper && wrapper.value().get("") instanceof LinStringTag wrapped) {
                    // This is how lists store strings next to compounds
                    rawPaletteEntry = wrapped;
                }
                LinCompoundTag paletteEntry;
                String typeString;
                if (rawPaletteEntry instanceof LinStringTag typeTag) {
                    // Since 26.3, the default state of a block is only its id
                    paletteEntry = LinCompoundTag.builder().build();
                    typeString = typeTag.value();
                } else {
                    paletteEntry = (LinCompoundTag) rawPaletteEntry;
                    LinStringTag typeTag = paletteEntry.findTag("id", LinTagType.stringTag());
                    if (typeTag == null) {
                        typeTag = paletteEntry.getTag("Name", LinTagType.stringTag());
                    }
                    typeString = typeTag.value();
                }
                //FAWE end
                BlockType type = BlockTypes.get(typeString);
                if (type == null) {
                    throw new InvalidFormatException("Invalid block type: " + typeString);
                }
                BlockState blockState = type.getDefaultState();
                var properties = paletteEntry.findTag("properties", LinTagType.compoundTag());
                if (properties == null) {
                    properties = paletteEntry.findTag("Properties", LinTagType.compoundTag());
                }
                if (properties != null) {
                    for (Property<?> property : blockState.getStates().keySet()) {
                        var name = properties.findTag(property.getName(), LinTagType.stringTag());
                        if (name != null) {
                            String value = name.value();
                            try {
                                blockState = getBlockStateWith(blockState, property, value);
                            } catch (IllegalArgumentException e) {
                                throw new InvalidFormatException("Invalid block state for " + blockState.getBlockType().id() + ", " + property.getName() + ": " + value);
                            }
                        }
                    }
                }
                palette[paletteEntryId] = blockState;
            }
            if (paletteSize == 1) {
                // the same block everywhere
                blocks.put(y, palette);
                continue;
            }

            // parse block states
            long[] blockStatesSerialized = blockStatesTag.getTag("data", LinTagType.longArrayTag()).value();

            BlockState[] chunkSectionBlocks = new BlockState[16 * 16 * 16];
            blocks.put(y, chunkSectionBlocks);

            readBlockStates(palette, blockStatesSerialized, chunkSectionBlocks);
        }
    }

    protected void readBlockStates(BlockState[] palette, long[] blockStatesSerialized, BlockState[] chunkSectionBlocks) throws InvalidFormatException {
        PackedIntArrayReader reader = new PackedIntArrayReader(blockStatesSerialized);
        for (int blockPos = 0; blockPos < chunkSectionBlocks.length; blockPos++) {
            int index = reader.get(blockPos);
            if (index >= palette.length) {
                throw new InvalidFormatException("Invalid block state table entry: " + index);
            }
            chunkSectionBlocks[blockPos] = palette[index];
        }
    }

    //FAWE start - biome restore
    @Override
    public BiomeType getBiome(BlockVector3 position) throws DataException {
        int sectionY = position.y() >> 4;
        BiomeSection section = biomes.get(sectionY);
        if (section == null) {
            LinCompoundTag tag = getBiomeTags().get(sectionY);
            if (tag == null) {
                return null;
            }
            section = readBiomes(tag);
            biomes.put(sectionY, section);
        }
        return section.get(position.x(), position.y(), position.z());
    }

    private Int2ObjectOpenHashMap<LinCompoundTag> getBiomeTags() throws DataException {
        if (biomeTags != null) {
            return biomeTags;
        }
        Int2ObjectOpenHashMap<LinCompoundTag> tags = new Int2ObjectOpenHashMap<>();
        for (Object rawSectionTag : NBTUtils.getChildTag(rootTag.getValue(), "sections", ListTag.class).getValue()) {
            if (!(rawSectionTag instanceof CompoundTag compoundTag)) {
                continue;
            }
            LinCompoundTag sectionTag = compoundTag.toLinTag();
            LinCompoundTag biomesTag = sectionTag.findTag("biomes", LinTagType.compoundTag());
            if (biomesTag == null) {
                // Chunks that have not been fully generated since biomes are stored per block only have these
                biomesTag = sectionTag.findTag("noise_biomes", LinTagType.compoundTag());
            }
            if (biomesTag != null && sectionTag.value().get("Y").value() instanceof Number y) {
                tags.put(y.intValue(), biomesTag);
            }
        }
        return biomeTags = tags;
    }

    private static BiomeSection readBiomes(LinCompoundTag tag) throws InvalidFormatException {
        LinListTag<LinStringTag> paletteTag = tag.findListTag("palette", LinTagType.stringTag());
        if (paletteTag == null || paletteTag.value().isEmpty()) {
            throw new InvalidFormatException("Biomes without a palette");
        }
        BiomeType[] palette = new BiomeType[paletteTag.value().size()];
        for (int i = 0; i < palette.length; i++) {
            palette[i] = BiomeTypes.get(paletteTag.value().get(i).value());
        }
        LinLongArrayTag dataTag = tag.findTag("data", LinTagType.longArrayTag());
        if (palette.length == 1 || dataTag == null) {
            if (palette.length > 1) {
                throw new InvalidFormatException("Biomes with several palette entries, but without data");
            }
            // The same biome everywhere
            BiomeSection section = new BiomeSection(BiomeResolution.QUART);
            for (int i = 0; i < section.size(); i++) {
                section.set(i, palette[0]);
            }
            return section;
        }

        long[] data = dataTag.value();
        // 64 entries need less than 64 longs, and 4096 entries need at least that many
        BiomeSection section = new BiomeSection(data.length < 64 ? BiomeResolution.QUART : BiomeResolution.BLOCK);
        int size = section.size();
        int bits = Integer.SIZE - Integer.numberOfLeadingZeros(palette.length - 1);
        // More bits than needed might be used
        while (bits < Integer.SIZE && packedLength(size, bits) < data.length) {
            bits++;
        }
        if (packedLength(size, bits) != data.length) {
            throw new InvalidFormatException("Invalid length of biome data: " + data.length);
        }
        int entriesPerLong = Long.SIZE / bits;
        long mask = (1L << bits) - 1;
        for (int i = 0; i < size; i++) {
            int index = (int) (data[i / entriesPerLong] >>> (i % entriesPerLong * bits) & mask);
            if (index >= palette.length) {
                throw new InvalidFormatException("Invalid biome table entry: " + index);
            }
            section.set(i, palette[index]);
        }
        return section;
    }

    private static int packedLength(int entries, int bits) {
        int entriesPerLong = Long.SIZE / bits;
        return (entries + entriesPerLong - 1) / entriesPerLong;
    }
    //FAWE end

    private <T> BlockState getBlockStateWith(BlockState source, Property<T> property, String value) {
        return source.with(property, property.getValueFor(value));
    }

    /**
     * Used to load the tile entities.
     */
    private void populateTileEntities() throws DataException {
        tileEntities = new HashMap<>();
        if (!rootTag.getValue().containsKey("block_entities")) {
            return;
        }
        List<Tag> tags = NBTUtils.getChildTag(rootTag.getValue(),
                "block_entities", ListTag.class).getValue();

        for (Tag tag : tags) {
            if (!(tag instanceof CompoundTag)) {
                throw new InvalidFormatException("CompoundTag expected in block_entities");
            }

            CompoundTag t = (CompoundTag) tag;

            Map<String, Tag<?, ?>> values = new HashMap<>(t.getValue());
            int x = ((IntTag) values.get("x")).getValue();
            int y = ((IntTag) values.get("y")).getValue();
            int z = ((IntTag) values.get("z")).getValue();

            BlockVector3 vec = BlockVector3.at(x, y, z);
            tileEntities.put(vec, values);
        }
    }

    /**
     * Get the map of tags keyed to strings for a block's tile entity data. May
     * return null if there is no tile entity data. Not public yet because
     * what this function returns isn't ideal for usage.
     *
     * @param position the position
     * @return the compound tag for that position, which may be null
     * @throws DataException thrown if there is a data error
     */
    @Nullable
    private CompoundTag getBlockTileEntity(BlockVector3 position) throws DataException {
        if (tileEntities == null) {
            populateTileEntities();
        }

        Map<String, Tag<?, ?>> values = tileEntities.get(position);
        if (values == null) {
            return null;
        }

        return new CompoundTag(values);
    }

    @Override
    public BaseBlock getBlock(BlockVector3 position) throws DataException {
        int x = position.x() - rootX * 16;
        int y = position.y();
        int z = position.z() - rootZ * 16;

        int section = y >> 4;
        int yIndex = y & 0x0F;

        BlockState[] sectionBlocks = blocks.get(section);
        if (sectionBlocks == null) {
            return BlockTypes.AIR.getDefaultState().toBaseBlock();
        }
        BlockState state = sectionBlocks[sectionBlocks.length == 1 ? 0 : ((yIndex << 8) | (z << 4) | x)];

        CompoundTag tileEntity = getBlockTileEntity(position);

        if (tileEntity != null) {
            return state.toBaseBlock(tileEntity);
        }

        return state.toBaseBlock();
    }

    @Override
    public List<BaseEntity> getEntities() throws DataException {
        if (entities == null) {
            populateEntities();
        }
        return entities;
    }

    /**
     * Used to load the biomes.
     */
    private void populateEntities() {
        entities = new ArrayList<>();
        LinCompoundTag entityTag;
        if (entityTagSupplier == null || (entityTag = entityTagSupplier.get()) == null) {
            return;
        }
        LinListTag<LinCompoundTag> tags = entityTag.findListTag(
                "Entities", LinTagType.compoundTag()
        );
        if (tags == null) {
            return;
        }

        for (LinCompoundTag tag : tags.value()) {
            entities.add(new BaseEntity(
                    EntityTypes.get(tag.getTag("id", LinTagType.stringTag()).value()),
                    LazyReference.computed(tag)
            ));
        }

    }

}
