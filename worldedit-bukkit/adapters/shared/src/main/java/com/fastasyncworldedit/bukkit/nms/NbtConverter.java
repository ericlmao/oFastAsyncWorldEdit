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

import com.sk89q.worldedit.internal.util.LogManagerCompat;
import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.EndTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.ShortTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.apache.logging.log4j.Logger;
import org.enginehub.linbus.common.LinTagId;
import org.enginehub.linbus.tree.LinByteArrayTag;
import org.enginehub.linbus.tree.LinByteTag;
import org.enginehub.linbus.tree.LinCompoundTag;
import org.enginehub.linbus.tree.LinDoubleTag;
import org.enginehub.linbus.tree.LinEndTag;
import org.enginehub.linbus.tree.LinFloatTag;
import org.enginehub.linbus.tree.LinIntArrayTag;
import org.enginehub.linbus.tree.LinIntTag;
import org.enginehub.linbus.tree.LinListTag;
import org.enginehub.linbus.tree.LinLongArrayTag;
import org.enginehub.linbus.tree.LinLongTag;
import org.enginehub.linbus.tree.LinShortTag;
import org.enginehub.linbus.tree.LinStringTag;
import org.enginehub.linbus.tree.LinTag;
import org.enginehub.linbus.tree.LinTagType;

/**
 * Converts between Minecraft and LinBus NBT trees.
 */
final class NbtConverter {

    private static final Logger LOGGER = LogManagerCompat.getLogger();

    private NbtConverter() {
    }

    /**
     * Converts from a non-native NMS NBT structure to a native WorldEdit NBT
     * structure.
     *
     * @param foreign non-native NMS NBT structure
     * @return native WorldEdit NBT structure
     */
    static LinTag<?> toNativeLin(Tag foreign) {
        if (foreign == null) {
            return null;
        }
        if (foreign instanceof CompoundTag compoundTag) {
            LinCompoundTag.Builder builder = LinCompoundTag.builder();
            for (var entry : compoundTag.keySet()) {
                builder.put(entry, toNativeLin(compoundTag.get(entry)));
            }
            return builder.build();
        } else if (foreign instanceof ByteTag byteTag) {
            return LinByteTag.of(byteTag.byteValue());
        } else if (foreign instanceof ByteArrayTag byteArrayTag) {
            return LinByteArrayTag.of(byteArrayTag.getAsByteArray());
        } else if (foreign instanceof DoubleTag doubleTag) {
            return LinDoubleTag.of(doubleTag.doubleValue());
        } else if (foreign instanceof FloatTag floatTag) {
            return LinFloatTag.of(floatTag.floatValue());
        } else if (foreign instanceof IntTag intTag) {
            return LinIntTag.of(intTag.intValue());
        } else if (foreign instanceof IntArrayTag intArrayTag) {
            return LinIntArrayTag.of(intArrayTag.getAsIntArray());
        } else if (foreign instanceof LongArrayTag longArrayTag) {
            return LinLongArrayTag.of(longArrayTag.getAsLongArray());
        } else if (foreign instanceof ListTag listTag) {
            try {
                return toNativeList(listTag);
            } catch (Throwable e) {
                LOGGER.warn("Failed to convert list tag", e);
                return LinListTag.empty(LinTagType.endTag());
            }
        } else if (foreign instanceof LongTag longTag) {
            return LinLongTag.of(longTag.longValue());
        } else if (foreign instanceof ShortTag shortTag) {
            return LinShortTag.of(shortTag.shortValue());
        } else if (foreign instanceof StringTag stringTag) {
            return LinStringTag.of(stringTag.value());
        } else if (foreign instanceof EndTag) {
            return LinEndTag.instance();
        } else {
            throw new IllegalArgumentException("Don't know how to make native " + foreign.getClass().getCanonicalName());
        }
    }

    /**
     * Convert a foreign NBT list tag into a native WorldEdit one.
     *
     * @param foreign the foreign tag
     * @return the converted tag
     * @throws SecurityException on error
     * @throws IllegalArgumentException on error
     */
    private static LinListTag<?> toNativeList(ListTag foreign) throws SecurityException, IllegalArgumentException {
        byte rawType = identifyRawElementType(foreign);
        LinListTag.Builder<LinTag<?>> builder = LinListTag.builder(LinTagType.fromId(
                LinTagId.fromId(rawType)
        ));
        for (Tag tag : foreign) {
            if (rawType == LinTagId.COMPOUND.id() && !(tag instanceof CompoundTag)) {
                builder.add(toNativeLin(wrapTag(tag)));
            } else {
                builder.add(toNativeLin(tag));
            }
        }
        return builder.build();
    }

    private static byte identifyRawElementType(ListTag list) {
        byte b = 0;

        for (Tag tag : list) {
            byte c = tag.getId();
            if (b == 0) {
                b = c;
            } else if (b != c) {
                return 10;
            }
        }

        return b;
    }

    private static CompoundTag wrapTag(Tag tag) {
        if (tag instanceof CompoundTag compoundTag) {
            return compoundTag;
        }
        var compoundTag = new CompoundTag();
        compoundTag.put("", tag);
        return compoundTag;
    }

    /**
     * Converts a WorldEdit-native NBT structure to a NMS structure.
     *
     * @param foreign structure to convert
     * @return non-native structure
     */
    static Tag fromNative(LinTag<?> foreign) {
        if (foreign == null) {
            return null;
        }
        if (foreign instanceof LinCompoundTag compoundTag) {
            CompoundTag tag = new CompoundTag();
            for (var entry : compoundTag.value().entrySet()) {
                tag.put(entry.getKey(), fromNative(entry.getValue()));
            }
            return tag;
        } else if (foreign instanceof LinByteTag byteTag) {
            return ByteTag.valueOf(byteTag.valueAsByte());
        } else if (foreign instanceof LinByteArrayTag byteArrayTag) {
            return new ByteArrayTag(byteArrayTag.value());
        } else if (foreign instanceof LinDoubleTag doubleTag) {
            return DoubleTag.valueOf(doubleTag.valueAsDouble());
        } else if (foreign instanceof LinFloatTag floatTag) {
            return FloatTag.valueOf(floatTag.valueAsFloat());
        } else if (foreign instanceof LinIntTag intTag) {
            return IntTag.valueOf(intTag.valueAsInt());
        } else if (foreign instanceof LinIntArrayTag intArrayTag) {
            return new IntArrayTag(intArrayTag.value());
        } else if (foreign instanceof LinLongArrayTag longArrayTag) {
            return new LongArrayTag(longArrayTag.value());
        } else if (foreign instanceof LinListTag<?> listTag) {
            ListTag tag = new ListTag();
            for (var t : listTag.value()) {
                tag.addAndUnwrap(fromNative(t));
            }
            return tag;
        } else if (foreign instanceof LinLongTag longTag) {
            return LongTag.valueOf(longTag.valueAsLong());
        } else if (foreign instanceof LinShortTag shortTag) {
            return ShortTag.valueOf(shortTag.valueAsShort());
        } else if (foreign instanceof LinStringTag stringTag) {
            return StringTag.valueOf(stringTag.value());
        } else if (foreign instanceof LinEndTag) {
            return EndTag.INSTANCE;
        } else {
            throw new IllegalArgumentException("Don't know how to make NMS " + foreign.getClass().getCanonicalName());
        }
    }

}
