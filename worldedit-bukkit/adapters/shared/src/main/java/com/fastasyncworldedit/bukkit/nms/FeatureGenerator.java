package com.fastasyncworldedit.bukkit.nms;

import com.fastasyncworldedit.core.util.TaskManager;
import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.world.generation.ConfiguredFeatureType;
import com.sk89q.worldedit.world.generation.StructureType;
import com.sk89q.worldedit.world.generation.TreeType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.bukkit.craftbukkit.block.CraftBlockState;
import org.bukkit.craftbukkit.util.TransformerLevelAccessor;

import java.util.ArrayList;
import java.util.List;

/**
 * Lets the server generate features, trees and structures, but captures the blocks and places them through an edit session.
 */
final class FeatureGenerator {

    private FeatureGenerator() {
    }

    static boolean generateFeature(ServerLevel level, ConfiguredFeatureType type, EditSession session, BlockVector3 position) {
        FeatureCompat.Placer feature = FeatureCompat.find(level.registryAccess(), Identifier.tryParse(type.id()));
        if (feature == null) {
            return false;
        }
        return generate(level, session, populator -> feature.place(
                populator,
                level.getChunkSource().getGenerator(),
                level.getRandom(),
                toBlockPos(position)
        ));
    }

    static boolean generateTree(ServerLevel level, TreeType type, EditSession session, BlockVector3 position) {
        PlacedFeature feature = level.registryAccess()
                .lookupOrThrow(Registries.PLACED_FEATURE)
                .getValue(Identifier.tryParse(type.id()));
        if (feature == null) {
            return false;
        }
        return generate(level, session, populator -> feature.place(
                populator,
                level.getChunkSource().getGenerator(),
                level.getRandom(),
                toBlockPos(position)
        ));
    }

    static boolean generateStructure(ServerLevel level, StructureType type, EditSession session, BlockVector3 position) {
        Registry<Structure> registry = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        Structure structure = registry.getValue(Identifier.tryParse(type.id()));
        if (structure == null) {
            return false;
        }
        return generate(level, session, populator -> {
            StructureStart start = StructureCompat.generate(
                    registry.wrapAsHolder(structure),
                    level,
                    ChunkPos.containing(toBlockPos(position)),
                    populator
            );
            if (start == null) {
                return false;
            }
            place(level, start, populator);
            return true;
        });
    }

    private static void place(ServerLevel level, StructureStart start, FaweBlockStateListPopulator populator) {
        TransformerLevelAccessor access = new TransformerLevelAccessor();
        access.setDelegate(populator);
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        BoundingBox box = start.getBoundingBox();
        ChunkPos min = new ChunkPos(SectionPos.blockToSectionCoord(box.minX()), SectionPos.blockToSectionCoord(box.minZ()));
        ChunkPos max = new ChunkPos(SectionPos.blockToSectionCoord(box.maxX()), SectionPos.blockToSectionCoord(box.maxZ()));
        ChunkPos.rangeClosed(min, max).forEach(chunk -> start.placeInChunk(
                access,
                level.structureManager(),
                generator,
                level.getRandom(),
                new BoundingBox(
                        chunk.getMinBlockX(),
                        level.getMinY(),
                        chunk.getMinBlockZ(),
                        chunk.getMaxBlockX(),
                        level.getMaxY(),
                        chunk.getMaxBlockZ()
                ),
                chunk
        ));
    }

    private static boolean generate(ServerLevel level, EditSession session, Generation generation) {
        FaweBlockStateListPopulator populator = new FaweBlockStateListPopulator(level);
        List<CraftBlockState> placed = TaskManager.taskManager().sync(() -> {
            startCapture(level);
            try {
                if (!generation.generate(populator)) {
                    return List.of();
                }
                List<CraftBlockState> blocks = new ArrayList<>(populator.getSnapshotBlocks());
                blocks.addAll(level.capturedBlockStates.values());
                return blocks;
            } finally {
                stopCapture(level);
            }
        });

        boolean changed = false;
        for (CraftBlockState state : placed) {
            if (state == null) {
                continue;
            }
            changed = true;
            BlockPos pos = state.getPosition();
            session.setBlock(pos.getX(), pos.getY(), pos.getZ(), BukkitAdapter.adapt(state.getBlockData()));
            BlockEntity blockEntity = populator.getBlockEntity(pos);
            if (blockEntity != null) {
                session.tile(pos.getX(), pos.getY(), pos.getZ(), NbtIo.snapshot(blockEntity));
            }
        }
        return changed;
    }

    /**
     * Let the level record block changes instead of applying them. Has to be called on the main thread.
     */
    static void startCapture(ServerLevel level) {
        level.captureTreeGeneration = true;
        level.captureBlockStates = true;
    }

    static void stopCapture(ServerLevel level) {
        level.captureBlockStates = false;
        level.captureTreeGeneration = false;
        level.capturedBlockStates.clear();
    }

    private static BlockPos toBlockPos(BlockVector3 position) {
        return new BlockPos(position.x(), position.y(), position.z());
    }

    private interface Generation {

        boolean generate(FaweBlockStateListPopulator populator);

    }

}
