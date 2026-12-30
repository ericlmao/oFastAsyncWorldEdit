package com.sk89q.worldedit.world.snapshot;

import com.fastasyncworldedit.core.world.biome.BiomeResolution;
import com.fastasyncworldedit.core.world.biome.BiomeTestSupport;
import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.util.test.ResourceLockKeys;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.chunk.Chunk;
import com.sk89q.worldedit.world.snapshot.experimental.Snapshot;
import com.sk89q.worldedit.world.storage.ChunkStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock(ResourceLockKeys.WORLDEDIT_PLATFORM)
class SnapshotRestoreBiomeTest {

    private final BiomeType biome = BiomeTestSupport.biome("minecraft:plains");

    @AfterEach
    void tearDown() {
        BiomeTestSupport.useResolution(null);
    }

    @ParameterizedTest
    @CsvSource({"QUART, 8, false", "QUART, 8, true", "BLOCK, 512, false", "BLOCK, 512, true"})
    void everyCellIsRestored(BiomeResolution resolution, int cells, boolean experimental) throws Exception {
        BiomeTestSupport.useResolution(resolution);
        CuboidRegion region = new CuboidRegion(BlockVector3.at(-8, -8, -8), BlockVector3.at(-1, -1, -1));
        BlockVector3 unknown = BlockVector3.at(-4, -4, -4);
        Chunk chunk = mock();
        when(chunk.getBiome(any())).thenAnswer(call -> call.getArgument(0).equals(unknown) ? null : biome);
        EditSession editSession = mock();

        if (experimental) {
            Snapshot snapshot = mock();
            when(snapshot.getChunk(any())).thenReturn(chunk);
            new com.sk89q.worldedit.world.snapshot.experimental.SnapshotRestore(snapshot, editSession, region, true, false)
                    .restore();
        } else {
            ChunkStore store = mock();
            when(store.getChunk(any(), any())).thenReturn(chunk);
            new SnapshotRestore(store, editSession, region, true, false).restore();
        }

        verify(editSession, times(cells - 1)).setBiome(any(BlockVector3.class), same(biome));
        verify(editSession, never()).setBiome(any(BlockVector3.class), isNull());
    }

}
