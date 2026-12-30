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

import com.fastasyncworldedit.core.entity.LazyBaseEntity;
import com.sk89q.worldedit.entity.BaseEntity;
import com.sk89q.worldedit.internal.Constants;
import com.sk89q.worldedit.world.entity.EntityTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import org.bukkit.Location;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.enginehub.linbus.tree.LinCompoundTag;

import java.util.function.Supplier;
import javax.annotation.Nullable;

final class EntityConverter {

    private EntityConverter() {
    }

    static BaseEntity toWorldEdit(org.bukkit.entity.Entity entity) {
        Entity mcEntity = ((CraftEntity) entity).getHandle();
        String id = EntityType.getKey(mcEntity.getType()).toString();
        Supplier<LinCompoundTag> saveTag = () -> {
            LinValueOutput output = NbtIo.createOutput();
            if (!mcEntity.save(output)) {
                return null;
            }
            //add Id for AbstractChangeSet to work
            return output.toBuilder().putString("Id", id).build();
        };
        return new LazyBaseEntity(EntityTypes.get(id), saveTag);
    }

    /**
     * Spawn an entity including its passengers. Has to be called on the main thread.
     */
    @Nullable
    static org.bukkit.entity.Entity spawn(Location location, BaseEntity state) {
        ServerLevel level = ((CraftWorld) location.getWorld()).getHandle();
        String id = state.getType().id();
        EntityType<?> type = level.registryAccess()
                .lookupOrThrow(Registries.ENTITY_TYPE)
                .getOptional(Identifier.parse(id))
                .orElse(null);
        if (type == null) {
            return null;
        }

        CompoundTag tag = new CompoundTag();
        if (state.getNbt() != null) {
            tag = (CompoundTag) NbtConverter.fromNative(state.getNbt());
            removeUnwantedTags(tag);
        }
        tag.putString("id", id);

        Entity created = EntityType.loadEntityRecursive(type, tag, level, EntitySpawnReason.COMMAND, loaded -> {
            loaded.absSnapTo(location.getX(), location.getY(), location.getZ(), location.getYaw(), location.getPitch());
            return loaded;
        });
        if (created == null) {
            return null;
        }
        level.addFreshEntityWithPassengers(created, SpawnReason.CUSTOM);
        return created.getBukkitEntity();
    }

    // This removes all unwanted tags from the main entity and all its passengers
    private static void removeUnwantedTags(CompoundTag tag) {
        for (String name : Constants.NO_COPY_ENTITY_NBT_FIELDS) {
            tag.remove(name);
        }
        // Adapted from net.minecraft.world.entity.EntityType#loadEntityRecursive
        tag.getList("Passengers").ifPresent(passengers -> {
            for (int i = 0; i < passengers.size(); ++i) {
                removeUnwantedTags(passengers.getCompoundOrEmpty(i));
            }
        });
    }

}
