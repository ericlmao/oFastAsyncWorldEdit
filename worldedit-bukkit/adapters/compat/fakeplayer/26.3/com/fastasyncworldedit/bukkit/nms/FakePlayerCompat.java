package com.fastasyncworldedit.bukkit.nms;

import com.mojang.authlib.GameProfile;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;

abstract class FakePlayerCompat extends ServerPlayer {

    FakePlayerCompat(MinecraftServer server, ServerLevel level, GameProfile profile, ClientInformation clientInformation) {
        super(server, level, profile, clientInformation);
    }

    @Override
    public void openTextEdit(SignBlockEntity sign, SignTextSlot slot) {
    }

}
