package com.fastasyncworldedit.bukkit.nms;

import com.fastasyncworldedit.core.nbt.FaweCompoundTag;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.enginehub.linbus.tree.LinCompoundTag;

/**
 * Reads and writes entity and block entity data as LinBus NBT without a detour through Minecraft NBT.
 */
final class NbtIo {

    private NbtIo() {
    }

    static LinValueOutput createOutput() {
        return LinValueOutput.createWithContext(
                ProblemReporter.DISCARDING,
                DedicatedServer.getServer().registryAccess()
        );
    }

    static LinValueInput createInput(LinCompoundTag input) {
        return LinValueInput.create(
                ProblemReporter.DISCARDING,
                DedicatedServer.getServer().registryAccess(),
                input
        );
    }

    /**
     * Save a block entity right away.
     */
    static LinCompoundTag save(BlockEntity blockEntity) {
        LinValueOutput output = createOutput();
        blockEntity.saveWithId(output);
        return output.buildResult();
    }

    /**
     * A tag that saves the block entity when it is first read, on the thread that reads it.
     */
    static FaweCompoundTag lazy(BlockEntity blockEntity) {
        return FaweCompoundTag.of(() -> save(blockEntity));
    }

    /**
     * A tag that captures the state of the block entity now and only defers building the tree.
     */
    static FaweCompoundTag snapshot(BlockEntity blockEntity) {
        LinValueOutput output = createOutput();
        blockEntity.saveWithId(output);
        return FaweCompoundTag.of(output::buildResult);
    }

    static FaweCompoundTag snapshot(Entity entity) {
        LinValueOutput output = createOutput();
        entity.save(output);
        return FaweCompoundTag.of(output::buildResult);
    }

}
