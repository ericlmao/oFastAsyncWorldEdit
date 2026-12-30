package com.fastasyncworldedit.compat;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Path;

public final class CompatPlugin extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
    }

    @EventHandler
    public void onLoaded(ServerLoadEvent event) {
        World flat = Bukkit.getWorlds().getFirst();
        World noise = new WorldCreator("compat_noise").seed(12345L).createWorld();
        for (World world : new World[]{flat, noise}) {
            world.setAutoSave(false);
            for (int x = -2; x < 14; x++) {
                for (int z = -2; z < 6; z++) {
                    world.addPluginChunkTicket(x, z, this);
                }
            }
        }
        Path out = Path.of(System.getProperty("fawe.compat.result"));
        String phase = System.getProperty("fawe.compat.phase", "edit");
        // Never the server thread: FAWE blocks on work it schedules there, and only uses ParallelQueueExtent off-main.
        Thread runner = new Thread(() -> {
            Report report = new Report("fawe-compat." + Bukkit.getMinecraftVersion() + "." + phase);
            try {
                new Suite(this, flat, noise, report).run(phase);
            } catch (Throwable t) {
                report.add("suite", 0, t);
            } finally {
                report.write(out);
                Bukkit.getScheduler().runTask(this, Bukkit::shutdown);
            }
        }, "fawe-compat");
        runner.start();
    }

}
