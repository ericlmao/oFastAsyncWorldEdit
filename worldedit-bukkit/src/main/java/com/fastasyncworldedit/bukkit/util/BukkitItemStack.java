package com.fastasyncworldedit.bukkit.util;

import com.sk89q.jnbt.CompoundTag;
import com.sk89q.worldedit.blocks.BaseItemStack;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.bukkit.WorldEditPlugin;
import com.sk89q.worldedit.bukkit.adapter.BukkitImplAdapter;
import com.sk89q.worldedit.world.item.ItemType;
import org.bukkit.inventory.ItemStack;

import java.util.Objects;
import javax.annotation.Nullable;

public class BukkitItemStack extends BaseItemStack {

    private ItemStack stack;
    private boolean loadedNBT;

    public BukkitItemStack(ItemStack stack) {
        super(BukkitAdapter.asItemType(stack.getType()));
        this.stack = stack;
    }

    public BukkitItemStack(ItemType type, ItemStack stack) {
        super(type);
        this.stack = stack;
    }

    @Override
    public int getAmount() {
        return stack.getAmount();
    }

    public ItemStack getBukkitItemStack() {
        return stack;
    }

    @Override
    public boolean hasNbtData() {
        if (!loadedNBT) {
            return stack.hasItemMeta();
        }
        return super.hasNbtData();
    }

    @Nullable
    @Override
    public CompoundTag getNbtData() {
        if (!loadedNBT) {
            loadedNBT = true;
            super.setNbtData(adapter().adapt(stack).getNbtData());
        }
        return super.getNbtData();
    }

    @Override
    public void setNbtData(@Nullable CompoundTag nbtData) {
        loadedNBT = true;
        super.setNbtData(nbtData);
        stack = adapter().adapt(new BaseItemStack(getType(), getNbtReference(), stack.getAmount()));
    }

    private static BukkitImplAdapter<?> adapter() {
        return Objects.requireNonNull(WorldEditPlugin.getInstance().getBukkitImplAdapter(), "No adapter for this server version");
    }

}
