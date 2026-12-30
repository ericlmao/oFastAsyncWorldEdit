package com.fastasyncworldedit.bukkit.adapter;

import com.fastasyncworldedit.bukkit.listener.ChunkListener;
import com.fastasyncworldedit.core.queue.implementation.QueueHandler;

public class BukkitQueueHandler extends QueueHandler {

    @Override
    public void startUnsafe(boolean parallel) {
        ChunkListener.physicsFreeze = true;
    }

    @Override
    public void endUnsafe(boolean parallel) {
        ChunkListener.physicsFreeze = false;
    }

}
