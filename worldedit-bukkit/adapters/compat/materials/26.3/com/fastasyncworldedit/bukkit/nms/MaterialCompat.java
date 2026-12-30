package com.fastasyncworldedit.bukkit.nms;

import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;

final class MaterialCompat {

    private MaterialCompat() {
    }

    static boolean blocksMotion(BlockState state) {
        return state.is(BlockTags.BLOCKS_MOTION);
    }

    static boolean isDestroyedByPiston(BlockState state) {
        return state.getPistonPushReaction() == PushReaction.POPPED;
    }

    static boolean isImmovable(BlockState state) {
        return state.getPistonPushReaction() == PushReaction.IMMOVEABLE;
    }

}
