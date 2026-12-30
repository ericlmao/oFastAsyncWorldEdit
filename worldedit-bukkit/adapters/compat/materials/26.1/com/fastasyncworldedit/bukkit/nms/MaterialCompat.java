package com.fastasyncworldedit.bukkit.nms;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;

final class MaterialCompat {

    private MaterialCompat() {
    }

    @SuppressWarnings("deprecation")
    static boolean blocksMotion(BlockState state) {
        return state.blocksMotion();
    }

    static boolean isDestroyedByPiston(BlockState state) {
        return state.getPistonPushReaction() == PushReaction.DESTROY;
    }

    static boolean isImmovable(BlockState state) {
        return state.getPistonPushReaction() == PushReaction.BLOCK;
    }

}
