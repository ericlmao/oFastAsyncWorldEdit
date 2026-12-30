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

package com.fastasyncworldedit.bukkit.nms;

import com.mojang.serialization.Codec;
import com.sk89q.worldedit.blocks.BaseItemStack;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.util.concurrency.LazyReference;
import com.sk89q.worldedit.util.formatting.text.Component;
import com.sk89q.worldedit.util.formatting.text.TranslatableComponent;
import com.sk89q.worldedit.util.formatting.text.serializer.gson.GsonComponentSerializer;
import com.sk89q.worldedit.world.block.BlockType;
import com.sk89q.worldedit.world.item.ItemType;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.enginehub.linbus.tree.LinCompoundTag;

import java.util.function.Supplier;

/**
 * Converts items between WorldEdit, Bukkit and Minecraft, including their data components.
 */
final class ItemConverter {

    /**
     * For serializing and deserializing components.
     */
    private static final Codec<DataComponentPatch> COMPONENTS_CODEC = DataComponentPatch.CODEC.optionalFieldOf(
            "components", DataComponentPatch.EMPTY
    ).codec();

    private ItemConverter() {
    }

    static Block block(BlockType blockType) {
        return DedicatedServer.getServer().registryAccess().lookupOrThrow(Registries.BLOCK).getValue(Identifier.tryParse(blockType.id()));
    }

    static Item item(ItemType itemType) {
        return DedicatedServer.getServer().registryAccess().lookupOrThrow(Registries.ITEM).getValue(Identifier.tryParse(itemType.id()));
    }

    static Component richName(BlockType blockType) {
        return TranslatableComponent.of(block(blockType).getDescriptionId());
    }

    static Component richName(ItemType itemType) {
        return TranslatableComponent.of(item(itemType).getDescriptionId());
    }

    static Component richName(BaseItemStack itemStack) {
        return GsonComponentSerializer.INSTANCE.deserialize(
                ComponentConverter.Serializer.toJson(
                        CraftItemStack.asNMSCopy(BukkitAdapter.adapt(itemStack)).getItemName(),
                        ((CraftServer) Bukkit.getServer()).getServer().registryAccess()
                )
        );
    }

    static org.bukkit.inventory.ItemStack toBukkit(BaseItemStack baseItemStack) {
        final RegistryAccess.Frozen registryAccess = DedicatedServer.getServer().registryAccess();
        ItemStack stack = new ItemStack(
                registryAccess.lookupOrThrow(Registries.ITEM).getValueOrThrow(ResourceKey.create(
                        Registries.ITEM, Identifier.parse(baseItemStack.getType().id())
                )),
                baseItemStack.getAmount()
        );
        final CompoundTag nbt = (CompoundTag) NbtConverter.fromNative(baseItemStack.getNbt());
        if (nbt != null) {
            final DataComponentPatch patch = COMPONENTS_CODEC
                    .parse(registryAccess.createSerializationContext(NbtOps.INSTANCE), nbt)
                    .getOrThrow();
            stack.applyComponents(patch);
        }
        return ItemCompat.toBukkitMirror(stack);
    }

    static BaseItemStack fromBukkit(org.bukkit.inventory.ItemStack itemStack) {
        final RegistryAccess.Frozen registryAccess = DedicatedServer.getServer().registryAccess();
        final ItemStack nmsStack = CraftItemStack.asNMSCopy(itemStack);
        // We should be fine to perform this later as we're using a deep-copied itemstack (above)
        final Supplier<net.minecraft.nbt.Tag> tag = () -> COMPONENTS_CODEC.encodeStart(
                registryAccess.createSerializationContext(NbtOps.INSTANCE),
                nmsStack.getComponentsPatch()
        ).getOrThrow();
        return new BaseItemStack(
                BukkitAdapter.asItemType(itemStack.getType()),
                LazyReference.from(() -> (LinCompoundTag) NbtConverter.toNativeLin(tag.get())),
                itemStack.getAmount()
        );
    }

}
