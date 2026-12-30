package com.fastasyncworldedit.bukkit.nms;

import net.minecraft.world.item.ItemStack;
import org.bukkit.craftbukkit.inventory.CraftItemStack;

final class ItemCompat {

    private ItemCompat() {
    }

    static org.bukkit.inventory.ItemStack toBukkitMirror(ItemStack stack) {
        return CraftItemStack.asBukkitMirror(stack);
    }

}
