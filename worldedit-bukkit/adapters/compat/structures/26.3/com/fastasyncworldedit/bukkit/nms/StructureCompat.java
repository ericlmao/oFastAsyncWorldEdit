package com.fastasyncworldedit.bukkit.nms;

import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;

import javax.annotation.Nullable;

final class StructureCompat {

    private StructureCompat() {
    }

    /**
     * Lay out a structure, ignoring the biome.
     *
     * @return null if the structure cannot generate here
     */
    @Nullable
    static StructureStart generate(
            Holder<Structure> structure,
            ServerLevel level,
            ChunkPos chunk,
            LevelHeightAccessor heightAccessor
    ) {
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState randomState = level.getChunkSource().randomState();
        StructureStart start = structure.value().generate(
                structure,
                level.dimension(),
                level.registryAccess(),
                generator,
                generator.getBiomeSource(),
                randomState.createClimateSampler(SamplerContext.EMPTY_UNCACHED),
                randomState,
                level.getStructureTemplateManager(),
                level.getSeed(),
                chunk,
                0,
                heightAccessor,
                biome -> true
        );
        return start.isValid() ? start : null;
    }

}
