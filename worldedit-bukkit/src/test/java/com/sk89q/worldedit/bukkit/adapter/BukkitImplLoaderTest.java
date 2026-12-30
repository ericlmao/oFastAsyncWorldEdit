package com.sk89q.worldedit.bukkit.adapter;

import com.sk89q.worldedit.bukkit.adapter.BukkitImplLoader.AdapterTarget;
import com.sk89q.worldedit.bukkit.adapter.BukkitImplLoader.DataVersionRange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BukkitImplLoaderTest {

    private static final List<AdapterTarget> TARGETS = List.of(
            new AdapterTarget("9.2", List.of("9.2"), new DataVersionRange(200, 200)),
            new AdapterTarget("9.1", List.of("9.1", "9.1.1"), new DataVersionRange(100, 110)),
            new AdapterTarget("9.10", List.of("9.10"), new DataVersionRange(300, 305))
    );

    @ParameterizedTest
    @CsvSource({
            "100, 9.1", // first supported version
            "110, 9.1", // hotfix
            "150, 9.1", // hotfix newer than this build
            "200, 9.2",
            "300, 9.10",
            "999, 9.10", // release newer than this build
    })
    void selectsNewestAdapterThatIsNotNewerThanTheServer(int dataVersion, String expected) {
        assertEquals(expected, BukkitImplLoader.select(TARGETS, dataVersion).orElseThrow().id());
    }

    @Test
    void doesNotSelectAnAdapterForOlderServers() {
        assertTrue(BukkitImplLoader.select(TARGETS, 99).isEmpty());

        AdapterLoadException e = assertThrows(
                AdapterLoadException.class,
                () -> new BukkitImplLoader(99, TARGETS, null).loadAdapter()
        );
        assertTrue(e.getMessage().contains("9.1.1"), e.getMessage());
    }

    @Test
    void classNameMatchesTheRelocatedPackage() {
        assertEquals(
                "com.fastasyncworldedit.bukkit.nms.v9_10.PaperweightFaweAdapter",
                BukkitImplLoader.select(TARGETS, 300).orElseThrow().className()
        );
    }

    @Test
    void reportsWhyTheAdapterFailedToLoad() {
        AdapterLoadException e = assertThrows(
                AdapterLoadException.class,
                () -> new BukkitImplLoader(200, TARGETS, null).loadAdapter()
        );
        assertEquals(ClassNotFoundException.class, e.getCause().getClass());
    }

    @Test
    void overrideMustBeAnAdapter() {
        AdapterLoadException e = assertThrows(
                AdapterLoadException.class,
                () -> new BukkitImplLoader(200, TARGETS, "java.lang.Object").loadAdapter()
        );
        assertEquals(ClassCastException.class, e.getCause().getClass());
    }

    @Test
    void bundledIndexIsUsable() throws AdapterLoadException {
        List<AdapterTarget> targets = BukkitImplLoader.readIndex();
        assertFalse(targets.isEmpty());
        for (AdapterTarget target : targets) {
            assertTrue(target.dataVersion().min() <= target.dataVersion().max(), target.id());
            assertFalse(target.minecraft().isEmpty(), target.id());
            // No range may hide another one
            assertEquals(target, BukkitImplLoader.select(targets, target.dataVersion().min()).orElseThrow());
            assertEquals(target, BukkitImplLoader.select(targets, target.dataVersion().max()).orElseThrow());
        }
    }

}
