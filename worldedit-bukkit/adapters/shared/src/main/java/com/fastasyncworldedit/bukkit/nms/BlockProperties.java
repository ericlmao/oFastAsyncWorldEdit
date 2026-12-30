package com.fastasyncworldedit.bukkit.nms;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import com.sk89q.worldedit.registry.state.BooleanProperty;
import com.sk89q.worldedit.registry.state.DirectionalProperty;
import com.sk89q.worldedit.registry.state.EnumProperty;
import com.sk89q.worldedit.registry.state.IntegerProperty;
import com.sk89q.worldedit.registry.state.Property;
import com.sk89q.worldedit.util.Direction;
import com.sk89q.worldedit.world.block.BlockType;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.apache.logging.log4j.Logger;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Translates Minecraft block state properties to WorldEdit properties.
 */
final class BlockProperties {

    private static final Logger LOGGER = LogManagerCompat.getLogger();
    private static final LoadingCache<net.minecraft.world.level.block.state.properties.Property<?>, Property<?>> PROPERTY_CACHE =
            CacheBuilder.newBuilder().build(CacheLoader.from(BlockProperties::adapt));

    private BlockProperties() {
    }

    static Property<?> adapt(net.minecraft.world.level.block.state.properties.Property<?> property) {
        return switch (property) {
            case net.minecraft.world.level.block.state.properties.BooleanProperty booleanProperty ->
                    new BooleanProperty(booleanProperty.getName(), ImmutableList.copyOf(booleanProperty.getPossibleValues()));
            case net.minecraft.world.level.block.state.properties.IntegerProperty integerProperty ->
                    new IntegerProperty(integerProperty.getName(), ImmutableList.copyOf(integerProperty.getPossibleValues()));
            case net.minecraft.world.level.block.state.properties.EnumProperty<?> enumProperty -> {
                if (enumProperty.getValueClass() == net.minecraft.core.Direction.class) {
                    yield new DirectionalProperty(enumProperty.getName(), enumProperty.getPossibleValues().stream()
                            .map(StringRepresentable::getSerializedName)
                            .map(s -> s.toUpperCase(Locale.ROOT))
                            .map(Direction::valueOf)
                            .toList()
                    );
                }
                yield new EnumProperty(enumProperty.getName(), enumProperty.getPossibleValues().stream()
                        .map(StringRepresentable::getSerializedName).collect(Collectors.toCollection(ArrayList::new)));
            }
            default -> throw new IllegalArgumentException("FastAsyncWorldEdit needs an update to support " + property.getClass().getSimpleName());
        };
    }

    @SuppressWarnings({ "rawtypes" })
    static Map<String, ? extends Property<?>> getProperties(BlockType blockType) {
        Map<String, Property<?>> properties = new TreeMap<>();
        Block block = ItemConverter.block(blockType);
        StateDefinition<Block, net.minecraft.world.level.block.state.BlockState> blockStateList =
                block.getStateDefinition();
        for (net.minecraft.world.level.block.state.properties.Property state : blockStateList.getProperties()) {
            Property<?> property = PROPERTY_CACHE.getUnchecked(state);
            properties.put(property.getName(), property);
        }
        return properties;
    }

    /**
     * Collect every property Minecraft declares, grouped by lower case name.
     */
    static Map<String, List<Property<?>>> all() {
        Map<String, List<Property<?>>> properties = new HashMap<>();
        for (Field field : BlockStateProperties.class.getDeclaredFields()) {
            try {
                if (field.get(null) instanceof net.minecraft.world.level.block.state.properties.Property<?> state) {
                    Property<?> property = adapt(state);
                    properties.computeIfAbsent(property.getName().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(property);
                }
            } catch (IllegalAccessException e) {
                LOGGER.error("Failed to read block state property {}", field.getName(), e);
            }
        }
        return ImmutableMap.copyOf(properties);
    }

}
