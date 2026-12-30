package com.fastasyncworldedit.compat;

import com.fastasyncworldedit.core.function.mask.SingleBlockStateMask;
import com.fastasyncworldedit.core.history.changeset.AbstractChangeSet;
import com.fastasyncworldedit.core.internal.simd.SimdSupport;
import com.fastasyncworldedit.core.registry.state.PropertyKey;
import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.bukkit.BukkitCommandSender;
import com.sk89q.worldedit.bukkit.WorldEditPlugin;
import com.sk89q.worldedit.entity.BaseEntity;
import com.sk89q.worldedit.event.platform.CommandEvent;
import com.sk89q.worldedit.extension.platform.Capability;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.BuiltInClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardReader;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardWriter;
import com.sk89q.worldedit.function.mask.Mask;
import com.sk89q.worldedit.function.operation.ChangeSetExecutor;
import com.sk89q.worldedit.function.operation.ForwardExtentCopy;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.function.pattern.Pattern;
import com.sk89q.worldedit.history.changeset.ChangeSet;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.math.Vector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.regions.selector.CuboidRegionSelector;
import com.sk89q.worldedit.session.ClipboardHolder;
import com.sk89q.worldedit.session.SessionKey;
import com.sk89q.worldedit.util.Direction;
import com.sk89q.worldedit.util.Identifiable;
import com.sk89q.worldedit.util.Location;
import com.sk89q.worldedit.util.concurrency.LazyReference;
import com.sk89q.worldedit.util.formatting.text.Component;
import com.sk89q.worldedit.world.RegenOptions;
import com.sk89q.worldedit.world.biome.BiomeTypes;
import com.sk89q.worldedit.world.block.BaseBlock;
import com.sk89q.worldedit.world.block.BlockState;
import com.sk89q.worldedit.world.block.BlockType;
import com.sk89q.worldedit.world.block.BlockTypes;
import com.sk89q.worldedit.world.block.BlockTypesCache;
import com.sk89q.worldedit.world.entity.EntityTypes;
import com.sk89q.worldedit.world.generation.ConfiguredFeatureType;
import com.sk89q.worldedit.world.generation.StructureType;
import com.sk89q.worldedit.world.snapshot.experimental.SnapshotInfo;
import com.sk89q.worldedit.world.snapshot.experimental.SnapshotRestore;
import com.sk89q.worldedit.world.snapshot.experimental.fs.FileSystemSnapshotDatabase;
import com.sk89q.worldedit.world.snapshot.experimental.fs.FolderSnapshot;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.ArmorStand;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.structure.Structure;
import org.bukkit.util.BlockVector;
import org.enginehub.linbus.tree.LinCompoundTag;
import org.enginehub.linbus.tree.LinListTag;
import org.enginehub.linbus.tree.LinTagType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;

final class Suite {

    private static final UUID ACTOR_ID = UUID.fromString("00000000-0000-4000-8000-00000000fa3e");
    private static final BlockVector3 CHEST = BlockVector3.at(130, 100, 2);
    private static final BlockVector3 BIOME = BlockVector3.at(133, 85, 6);

    private final Plugin plugin;
    private final World flat;
    private final World noise;
    private final com.sk89q.worldedit.world.World weFlat;
    private final com.sk89q.worldedit.world.World weNoise;
    private final Report report;
    private final TestActor actor = new TestActor(ACTOR_ID);
    /** Edits of commands that no player runs belong to the console, whoever the actor is. */
    private final TestActor console = new TestActor(Identifiable.CONSOLE);
    private final boolean perBlockBiomes = Bukkit.getUnsafe().getDataVersion() >= 5136;

    interface Body {

        void run() throws Exception;

    }

    Suite(Plugin plugin, World flat, World noise, Report report) {
        this.plugin = plugin;
        this.flat = flat;
        this.noise = noise;
        this.weFlat = BukkitAdapter.adapt(flat);
        this.weNoise = BukkitAdapter.adapt(noise);
        this.report = report;
    }

    void run(String phase) {
        test("adapter", this::adapter);
        if (phase.equals("verify")) {
            test("persisted", this::persisted);
            test("undoAfterRestart", this::undoAfterRestart); // before anything adds to the history on disk
            test("snapshotRestore", this::snapshotRestore);
            test("setReplaceUndoRedo", this::setReplaceUndoRedo);
            test("vectorizedEdit", this::vectorizedEdit); // only the second boot has the vector module
            return;
        }
        test("setReplaceUndoRedo", this::setReplaceUndoRedo);
        test("mainThreadEdit", this::mainThreadEdit);
        test("allBlocks", this::allBlocks);
        test("items", this::items);
        test("blockEntity", this::blockEntity);
        test("entity", this::entity);
        test("singleBlockBiome", this::singleBlockBiome);
        test("copyPasteSchematic", this::copyPasteSchematic);
        test("structureFile", this::structureFile);
        test("light", this::light);
        test("heightmap", this::heightmap);
        test("commandsAndSessionHistory", this::commandsAndSessionHistory);
        test("feature", () -> generated(s -> s.generateFeature(
                ConfiguredFeatureType.REGISTRY.get("minecraft:oak"), BlockVector3.at(8, surface(8, 72), 72))));
        test("structure", () -> generated(s -> s.generateStructure(
                StructureType.REGISTRY.get("minecraft:desert_pyramid"), BlockVector3.at(32, surface(32, 32), 32))));
        test("regen", this::regen);
        test("preparePersistence", this::preparePersistence);
    }

    private void test(String name, Body body) {
        long start = System.nanoTime();
        Throwable failure = null;
        try {
            body.run();
        } catch (Throwable t) {
            failure = t;
        }
        report.add(name, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), failure);
    }

    // ---- cases

    private void adapter() {
        var adapter = WorldEditPlugin.getInstance().getBukkitImplAdapter();
        check(adapter != null, "no adapter loaded");
        String expected = "." + System.getProperty("fawe.compat.adapter") + ".";
        check(adapter.getClass().getName().contains(expected), adapter.getClass().getName() + " is not " + expected);
        int dataVersion = WorldEdit.getInstance().getPlatformManager().queryCapability(Capability.WORLD_EDITING).getDataVersion();
        check(dataVersion == Bukkit.getUnsafe().getDataVersion(), "data version " + dataVersion);
    }

    private void setReplaceUndoRedo() throws Exception {
        Region region = box(0, 80, 0, 40, 100, 20); // several chunks, several sections, partial edges
        String[] before = snapshot(region);
        List<ChangeSet> history = setReplace(region);
        eventually(() -> type(5, 85, 5) == Material.GLASS && type(40, 100, 20) == Material.GLASS, "replace visible");
        String[] after = snapshot(region);
        history.reversed().forEach(c -> replay(c, ChangeSetExecutor.Type.UNDO));
        eventually(() -> Arrays.equals(before, snapshot(region)), "undo restores");
        history.forEach(c -> replay(c, ChangeSetExecutor.Type.REDO));
        eventually(() -> Arrays.equals(after, snapshot(region)), "redo restores");
        history.reversed().forEach(c -> replay(c, ChangeSetExecutor.Type.UNDO));
    }

    private void mainThreadEdit() throws Exception {
        Region region = box(0, 90, 32, 3, 93, 35);
        String[] before = snapshot(region);
        List<ChangeSet> history = main(() -> setReplace(region));
        eventually(() -> Arrays.stream(blocks(region)).allMatch("minecraft:glass"::equals), "replaced");
        main(() -> {
            history.reversed().forEach(c -> replay(c, ChangeSetExecutor.Type.UNDO));
            return null;
        });
        eventually(() -> Arrays.equals(before, snapshot(region)), "undo restores");
    }

    /** Only some masks and patterns have a vectorized version. The ones that {@link #setReplace} uses do not. */
    private void vectorizedEdit() throws Exception {
        check(SimdSupport.useVectorApi(), "the vector API is not in use");
        // The highest ordinals do not fit into a signed short
        BlockState high = BlockTypesCache.states[BlockTypesCache.states.length - 1];
        BlockState stone = BlockTypes.STONE.getDefaultState();
        Mask mask = new SingleBlockStateMask(weFlat, stone);
        check(SimdSupport.vectorizedPattern(high) != null && SimdSupport.vectorizedTargetMask(mask) != null, "not vectorized");
        Region region = box(3, 140, 3, 36, 170, 20);
        String[] before = snapshot(region);
        ChangeSet set = edit(weFlat, s -> s.setBlocks(region, (Pattern) stone));
        eventually(() -> Arrays.stream(blocks(region)).allMatch("minecraft:stone"::equals), "set");
        // Leaves the stone around it alone
        Region inner = box(5, 142, 5, 34, 168, 18);
        String expected = BukkitAdapter.adapt(high).getAsString();
        ChangeSet replace = edit(weFlat, s -> s.replaceBlocks(inner, mask, (Pattern) high));
        eventually(() -> Arrays.stream(blocks(inner)).allMatch(expected::equals)
                && Arrays.stream(blocks(region)).filter("minecraft:stone"::equals).count() == region.getVolume() - inner.getVolume(),
                "replace");
        replay(replace, ChangeSetExecutor.Type.UNDO);
        replay(set, ChangeSetExecutor.Type.UNDO);
        eventually(() -> Arrays.equals(before, snapshot(region)), "undo restores");
    }

    /** Two sessions: flushQueue() closes the change set, so one session must not flush halfway. */
    private List<ChangeSet> setReplace(Region region) {
        return List.of(
                edit(weFlat, s -> s.setBlocks(region, BlockTypes.STONE.getDefaultState())),
                edit(weFlat, s -> s.replaceBlocks(
                        region, Set.of(BlockTypes.STONE.getDefaultState().toBaseBlock()), BlockTypes.GLASS.getDefaultState()))
        );
    }

    /** Every block arrives as itself and changes the height maps the way vanilla does. */
    private void allBlocks() throws Exception {
        List<BlockType> types = BlockType.REGISTRY.values().stream()
                .filter(type -> !type.id().contains("__reserved__"))
                .sorted(Comparator.comparing(BlockType::id))
                .toList();
        Function<Integer, BlockVector3> position = i -> BlockVector3.at(144 + i % 40 * 2, 120, i / 40 * 2);
        ChangeSet history = edit(weFlat, s -> {
            for (int i = 0; i < types.size(); i++) {
                s.setBlock(position.apply(i), types.get(i).getDefaultState());
            }
        });
        int last = types.size() - 1;
        eventually(() -> data(position.apply(last)).equals(vanilla(types.get(last)).getAsString()), "last block visible");
        List<String> problems = new ArrayList<>();
        main(() -> {
            for (int i = 0; i < types.size(); i++) {
                BlockVector3 pos = position.apply(i);
                BlockData expected = vanilla(types.get(i));
                if (!data(pos).equals(expected.getAsString())) {
                    problems.add(expected.getAsString() + " became " + data(pos));
                    continue;
                }
                String actual = heights(pos);
                Block block = flat.getBlockAt(pos.x(), pos.y(), pos.z());
                block.setType(Material.AIR, false);
                block.setBlockData(expected, false);
                if (!heights(pos).equals(actual)) {
                    problems.add(types.get(i).id() + " has height maps " + actual + " instead of " + heights(pos));
                }
            }
            return null;
        });
        check(problems.isEmpty(), String.join("\n", problems));
        replay(history, ChangeSetExecutor.Type.UNDO);
        eventually(() -> IntStream.rangeClosed(0, last)
                .allMatch(i -> data(position.apply(i)).equals("minecraft:air")), "undo");
    }

    private String heights(BlockVector3 pos) {
        return Stream.of(HeightMap.WORLD_SURFACE, HeightMap.MOTION_BLOCKING, HeightMap.MOTION_BLOCKING_NO_LEAVES,
                HeightMap.OCEAN_FLOOR).map(map -> flat.getHighestBlockYAt(pos.x(), pos.z(), map)).toList().toString();
    }

    private static BlockData vanilla(BlockType type) {
        return Material.matchMaterial(type.id()).createBlockData();
    }

    private void items() {
        ItemStack sword = new ItemStack(Material.DIAMOND_SWORD);
        sword.addEnchantment(Enchantment.SHARPNESS, 3);
        sword.editMeta(meta -> meta.displayName(net.kyori.adventure.text.Component.text("compat")));
        ItemStack converted = BukkitAdapter.adapt(BukkitAdapter.adapt(sword));
        check(converted.equals(sword), converted + " is not " + sword);
    }

    /** Vanilla must read the structure files of FAWE and the other way round. */
    private void structureFile() throws Exception {
        Region source = box(0, 90, 48, 2, 91, 49);
        edit(weFlat, s -> {
            s.setBlocks(source, BlockTypes.OAK_PLANKS.getDefaultState());
            s.setBlock(BlockVector3.at(1, 91, 49), BlockTypes.OAK_LOG.getDefaultState()
                    .with(PropertyKey.AXIS, Direction.EAST));
        });
        String[] expected = blocks(source);
        Clipboard clipboard = new BlockArrayClipboard(source, actor.getUniqueId());
        try (EditSession s = session(weFlat)) {
            Operations.complete(new ForwardExtentCopy(s, source, clipboard, source.getMinimumPoint()));
        }
        Path fromFawe = plugin.getDataFolder().toPath().resolve("fawe.nbt");
        Files.createDirectories(fromFawe.getParent());
        try (ClipboardWriter writer = BuiltInClipboardFormat.MINECRAFT_STRUCTURE.getWriter(Files.newOutputStream(fromFawe))) {
            writer.write(clipboard);
        }
        main(() -> {
            Bukkit.getStructureManager().loadStructure(fromFawe.toFile()).place(
                    new org.bukkit.Location(flat, 8, 90, 48), false, StructureRotation.NONE, Mirror.NONE, 0, 1, new Random(0));
            return null;
        });
        check(Arrays.equals(expected, blocks(box(8, 90, 48, 10, 91, 49))), "vanilla could not read the structure of FAWE");

        Path fromVanilla = plugin.getDataFolder().toPath().resolve("vanilla.nbt");
        main(() -> {
            Structure structure = Bukkit.getStructureManager().createStructure();
            structure.fill(new org.bukkit.Location(flat, 0, 90, 48), new BlockVector(3, 2, 2), false);
            Bukkit.getStructureManager().saveStructure(fromVanilla.toFile(), structure);
            return null;
        });
        Clipboard loaded;
        try (ClipboardReader reader = BuiltInClipboardFormat.MINECRAFT_STRUCTURE.getReader(Files.newInputStream(fromVanilla))) {
            loaded = reader.read();
        }
        edit(weFlat, s -> Operations.complete(new ClipboardHolder(loaded).createPaste(s)
                .to(BlockVector3.at(16, 90, 48)).ignoreAirBlocks(false).build()));
        eventually(() -> Arrays.equals(expected, blocks(box(16, 90, 48, 18, 91, 49))), "structure of vanilla pasted");
    }

    private void blockEntity() throws Exception {
        BlockVector3 pos = BlockVector3.at(2, 90, 2);
        ChangeSet history = edit(weFlat, s -> s.setBlock(pos, chest()));
        eventually(() -> diamonds(pos) == 3, "chest contents");
        ChangeSet removed = edit(weFlat, s -> s.setBlock(pos, BlockTypes.AIR.getDefaultState()));
        eventually(() -> type(2, 90, 2) == Material.AIR, "chest removed");
        replay(removed, ChangeSetExecutor.Type.UNDO);
        eventually(() -> diamonds(pos) == 3, "undo restores chest NBT");
        replay(history, ChangeSetExecutor.Type.UNDO);
        eventually(() -> type(2, 90, 2) == Material.AIR, "undo removes chest");
    }

    private void entity() throws Exception {
        Vector3 at = Vector3.at(6.5, 90, 6.5);
        ChangeSet history = edit(weFlat, s -> s.createEntity(new Location(weFlat, at), armorStand()));
        eventually(() -> stands(flat, at) == 1, "entity spawned with NBT");
        replay(history, ChangeSetExecutor.Type.UNDO);
        eventually(() -> stands(flat, at) == 0, "undo removes entity");
        replay(history, ChangeSetExecutor.Type.REDO);
        eventually(() -> stands(flat, at) == 1, "redo restores entity");
        replay(history, ChangeSetExecutor.Type.UNDO);
    }

    private void singleBlockBiome() throws Exception {
        BlockVector3 pos = BlockVector3.at(21, 86, 7);
        ChangeSet history = edit(weFlat, s -> s.setBiome(pos, BiomeTypes.DESERT));
        eventually(() -> biomeOnlyAt(pos), "biome resolution");
        replay(history, ChangeSetExecutor.Type.UNDO);
        eventually(() -> biome(pos).equals("minecraft:plains"), "biome undo");
        replay(history, ChangeSetExecutor.Type.REDO);
        eventually(() -> biomeOnlyAt(pos), "biome redo");
        replay(history, ChangeSetExecutor.Type.UNDO);
    }

    private void copyPasteSchematic() throws Exception {
        // Clipboards count the cells of biomes from their corner, so larger cells only survive if the corner is aligned with them
        int bottom = perBlockBiomes ? 90 : 88;
        Region source = box(48, bottom, 0, 55, bottom + 5, 7);
        edit(weFlat, s -> {
            s.setBlocks(source, BlockTypes.OAK_PLANKS.getDefaultState());
            s.setBlock(BlockVector3.at(50, bottom + 2, 2), chest());
            s.setBiome(BlockVector3.at(49, bottom + 1, 1), BiomeTypes.DESERT);
            s.createEntity(new Location(weFlat, Vector3.at(52.5, bottom + 5.5, 4.5)), armorStand());
        });
        eventually(() -> stands(flat, Vector3.at(52.5, bottom + 5.5, 4.5)) == 1, "source entity");
        Clipboard clipboard = new BlockArrayClipboard(source, actor.getUniqueId());
        clipboard.setOrigin(source.getMinimumPoint());
        try (EditSession s = session(weFlat)) {
            ForwardExtentCopy copy = new ForwardExtentCopy(s, source, clipboard, source.getMinimumPoint());
            copy.setCopyingEntities(true);
            copy.setCopyingBiomes(true);
            Operations.complete(copy);
        }
        int offset = 64;
        for (BuiltInClipboardFormat format : List.of(BuiltInClipboardFormat.FAST_V3, BuiltInClipboardFormat.SPONGE_V3_SCHEMATIC)) {
            Path file = plugin.getDataFolder().toPath().resolve(format.name() + ".schem");
            Files.createDirectories(file.getParent());
            try (ClipboardWriter writer = format.getWriter(Files.newOutputStream(file))) {
                writer.write(clipboard);
            }
            Clipboard loaded;
            try (ClipboardReader reader = format.getReader(Files.newInputStream(file))) {
                loaded = reader.read();
            }
            BlockVector3 to = BlockVector3.at(offset, bottom, 0);
            offset += 16;
            edit(weFlat, s -> Operations.complete(new ClipboardHolder(loaded).createPaste(s)
                    .to(to).copyEntities(true).copyBiomes(true).ignoreAirBlocks(false).build()));
            eventually(() -> diamonds(to.add(2, 2, 2)) == 3, format + " chest");
            eventually(() -> biome(to.add(1, 1, 1)).equals("minecraft:desert"), format + " biome");
            eventually(() -> stands(flat, to.toVector3().add(4.5, 5.5, 4.5)) == 1, format + " entity");
        }
    }

    private void light() throws Exception {
        Region shell = box(100, 90, 4, 110, 100, 14);
        edit(weFlat, s -> {
            s.setBlocks(shell, BlockTypes.STONE.getDefaultState());
            s.setBlocks(box(101, 91, 5, 109, 99, 13), BlockTypes.AIR.getDefaultState());
        });
        eventually(() -> flat.getBlockAt(105, 95, 9).getLightFromSky() == 0, "sealed room is dark");
        ChangeSet lamp = edit(weFlat, s -> s.setBlock(BlockVector3.at(105, 95, 9), BlockTypes.GLOWSTONE.getDefaultState()));
        eventually(() -> flat.getBlockAt(106, 95, 9).getLightFromBlocks() == 14
                && flat.getBlockAt(109, 95, 9).getLightFromBlocks() == 11, "block light spreads");
        replay(lamp, ChangeSetExecutor.Type.UNDO);
        eventually(() -> flat.getBlockAt(106, 95, 9).getLightFromBlocks() == 0, "block light removed");
        edit(weFlat, s -> s.setBlocks(box(105, 100, 9, 105, 100, 9), BlockTypes.AIR.getDefaultState()));
        eventually(() -> flat.getBlockAt(105, 95, 9).getLightFromSky() == 15, "sky light enters");
    }

    private void heightmap() throws Exception {
        edit(weFlat, s -> {
            s.setBlock(BlockVector3.at(70, 150, 40), BlockTypes.STONE.getDefaultState());
            s.setBlock(BlockVector3.at(70, 160, 40), BlockTypes.OAK_LEAVES.getDefaultState());
            s.setBlock(BlockVector3.at(70, 170, 40), BlockTypes.GLASS_PANE.getDefaultState());
            s.setBlock(BlockVector3.at(70, 180, 40), BlockTypes.SHORT_GRASS.getDefaultState());
        });
        eventually(() -> flat.getHighestBlockYAt(70, 40, HeightMap.WORLD_SURFACE) == 180
                && flat.getHighestBlockYAt(70, 40, HeightMap.MOTION_BLOCKING) == 170
                && flat.getHighestBlockYAt(70, 40, HeightMap.MOTION_BLOCKING_NO_LEAVES) == 170
                && flat.getHighestBlockYAt(70, 40, HeightMap.OCEAN_FLOOR) == 170, "raised heightmaps");
        edit(weFlat, s -> s.setBlocks(box(70, 151, 40, 70, 180, 40), BlockTypes.AIR.getDefaultState()));
        eventually(() -> Arrays.stream(new HeightMap[]{HeightMap.WORLD_SURFACE, HeightMap.MOTION_BLOCKING,
                HeightMap.MOTION_BLOCKING_NO_LEAVES, HeightMap.OCEAN_FLOOR})
                .allMatch(h -> flat.getHighestBlockYAt(70, 40, h) == 150), "lowered heightmaps");
    }

    /** Drives the real command layer and LocalSession, the way the console does. */
    private void commandsAndSessionHistory() throws Exception {
        LocalSession session = WorldEdit.getInstance().getSessionManager().get(console);
        session.setWorldOverride(weFlat);
        session.setRegionSelector(weFlat, new CuboidRegionSelector(
                weFlat, BlockVector3.at(80, 90, 40), BlockVector3.at(90, 95, 50)));
        command("/set stone");
        eventually(() -> type(85, 92, 45) == Material.STONE, "//set");
        command("/replace stone glass");
        eventually(() -> type(85, 92, 45) == Material.GLASS, "//replace");
        command("/undo 2");
        eventually(() -> type(85, 92, 45) == Material.AIR, "//undo 2 left " + main(() -> type(85, 92, 45)));
        command("/redo 1");
        eventually(() -> type(85, 92, 45) == Material.STONE, "//redo");
        command("/undo 1");
    }

    private void generated(Edit edit) throws Exception {
        Region watched = box(0, -64, 32, 63, 0, 95);
        String[] before = snapshot(watched);
        ChangeSet history = edit(weFlat, edit);
        eventually(() -> !Arrays.equals(before, snapshot(watched)), "something was generated");
        replay(history, ChangeSetExecutor.Type.UNDO);
        eventually(() -> Arrays.equals(before, snapshot(watched)), "generation undone");
    }

    private void regen() throws Exception {
        Region region = new CuboidRegion(weNoise, BlockVector3.at(16, -64, 16), BlockVector3.at(31, 123, 31));
        String[] pristine = blocks(noise, region);
        String[] pristineBiomes = biomes(noise, region);
        edit(weNoise, s -> {
            s.setBlocks(region, BlockTypes.SPONGE.getDefaultState());
            for (BlockVector3 pos : region) {
                s.setBiome(pos, BiomeTypes.THE_VOID);
            }
        });
        eventually(() -> Arrays.stream(blocks(noise, region)).allMatch("minecraft:sponge"::equals)
                && Arrays.stream(biomes(noise, region)).allMatch("minecraft:the_void"::equals), "sentinel fill");
        edit(weNoise, s -> check(weNoise.regenerate(region, s, RegenOptions.builder().regenBiomes(true).build()), "regen failed"));
        eventually(() -> Arrays.stream(blocks(noise, region)).noneMatch("minecraft:sponge"::equals), "every block regenerated");
        eventually(() -> Arrays.equals(pristineBiomes, biomes(noise, region)), "biomes regenerated");
        // Features depend on the order in which chunks generate, so only most of the blocks have to match
        String[] now = blocks(noise, region);
        Map<String, Integer> changes = new HashMap<>();
        for (int i = 0; i < now.length; i++) {
            if (!now[i].equals(pristine[i])) {
                changes.merge(pristine[i] + " -> " + now[i], 1, Integer::sum);
            }
        }
        int different = changes.values().stream().mapToInt(Integer::intValue).sum();
        String details = different + "/" + now.length + " blocks differ from the original chunk: " + changes.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(12).toList();
        plugin.getLogger().info(details);
        check(different <= now.length * 0.1, details);
    }

    // ---- restart

    private void preparePersistence() throws Exception {
        LocalSession session = WorldEdit.getInstance().getSessionManager().get(actor);
        // Load the on-disk history first, so remember() does not add this edit twice.
        session.loadSessionHistoryFromDisk(actor.getUniqueId(), weFlat);
        EditSession edit = session(weFlat);
        try (edit) {
            edit.setBlock(CHEST, chest());
            edit.setBiome(BIOME, BiomeTypes.DESERT);
        }
        closeHistory(edit.getChangeSet());
        session.remember(edit);
        eventually(() -> diamonds(CHEST) == 3 && biomeOnlyAt(BIOME), "written");
        main(() -> {
            flat.setAutoSave(true);
            flat.save();
            return null;
        });
    }

    private void persisted() throws Exception {
        eventually(() -> diamonds(CHEST) == 3, "chest survives restart");
        eventually(() -> biomeOnlyAt(BIOME), "biome survives restart");
    }

    /** Restores the saved chest and biome from the level folder, as if it was a backup. */
    private void snapshotRestore() throws Exception {
        Region region = new CuboidRegion(weFlat, CHEST.subtract(4, 20, 4), CHEST.add(8, 4, 8));
        edit(weFlat, s -> {
            s.setBlocks(region, BlockTypes.STONE.getDefaultState());
            for (BlockVector3 pos : region) {
                s.setBiome(pos, BiomeTypes.JUNGLE);
            }
        });
        eventually(() -> type(CHEST.x(), CHEST.y(), CHEST.z()) == Material.STONE && biome(BIOME).equals("minecraft:jungle"), "changed");
        // <level>/dimensions/minecraft/overworld
        Path level = flat.getWorldPath().toAbsolutePath().getParent().getParent().getParent();
        SnapshotInfo info = SnapshotInfo.create(FileSystemSnapshotDatabase.createUri("compat"), ZonedDateTime.now());
        try (FolderSnapshot snapshot = new FolderSnapshot(info, level, null)) {
            edit(weFlat, s -> {
                SnapshotRestore restore = new SnapshotRestore(snapshot, s, region, true, true);
                restore.restore();
                check(restore.getMissingChunks().isEmpty(), "missing chunks: " + restore.getMissingChunks());
                check(restore.getErrorChunks().isEmpty(), "chunk errors: " + restore.getLastErrorMessage());
            });
        }
        eventually(() -> diamonds(CHEST) == 3, "chest restored");
        eventually(() -> biomeOnlyAt(BIOME), "biome restored");
    }

    private void undoAfterRestart() throws Exception {
        LocalSession session = WorldEdit.getInstance().getSessionManager().get(actor);
        session.setWorldOverride(weFlat);
        check(session.undo(null, actor) != null, "history was not found on disk");
        eventually(() -> type(CHEST.x(), CHEST.y(), CHEST.z()) == Material.AIR, "chest undone");
        eventually(() -> biome(BIOME).equals("minecraft:plains"), "biome undone");
    }

    // ---- editing helpers

    interface Edit {

        void apply(EditSession session) throws Exception;

    }

    private EditSession session(com.sk89q.worldedit.world.World world) {
        return WorldEdit.getInstance().newEditSessionBuilder()
                .world(world)
                .actor(actor)            // without an actor FAWE falls back to HISTORY.ENABLE_FOR_CONSOLE
                .fastMode(false)
                .checkMemory(false)
                .limitUnlimited()
                .allowedRegionsEverywhere()
                .build();
    }

    private ChangeSet edit(com.sk89q.worldedit.world.World world, Edit edit) {
        EditSession session = session(world);
        try (session) {
            edit.apply(session);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return closeHistory(session.getChangeSet());
    }

    /** EditSession#close only schedules the change set to close (HISTORY.COMBINE_STAGES), so wait for the streams here. */
    private static ChangeSet closeHistory(ChangeSet changeSet) {
        try {
            ((AbstractChangeSet) changeSet).close();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return changeSet;
    }

    /** What LocalSession#undo and #redo do, minus the session bookkeeping. */
    private void replay(ChangeSet changeSet, ChangeSetExecutor.Type type) {
        com.sk89q.worldedit.world.World world = ((AbstractChangeSet) changeSet).getWorld();
        try (EditSession session = WorldEdit.getInstance().newEditSessionBuilder()
                .world(world).actor(actor).fastMode(false).checkMemory(false)
                .limitUnlimited().allowedRegionsEverywhere().changeSetNull().build()) {
            session.setBlocks(changeSet, type);
        }
    }

    private void command(String line) {
        console.errors.setLength(0);
        WorldEdit.getInstance().getPlatformManager().getPlatformCommandManager()
                .handleCommandOnCurrentThread(new CommandEvent(console, line));
        check(console.errors.isEmpty(), line + " -> " + console.errors);
    }

    private Region box(int x1, int y1, int z1, int x2, int y2, int z2) {
        return new CuboidRegion(weFlat, BlockVector3.at(x1, y1, z1), BlockVector3.at(x2, y2, z2));
    }

    private static BaseBlock chest() {
        LinCompoundTag item = LinCompoundTag.builder()
                .putByte("Slot", (byte) 4).putString("id", "minecraft:diamond").putInt("count", 3).build();
        return BlockTypes.CHEST.getDefaultState().toBaseBlock(LinCompoundTag.builder()
                .putString("id", "minecraft:chest")
                .put("Items", LinListTag.builder(LinTagType.compoundTag()).add(item).build())
                .build());
    }

    private static BaseEntity armorStand() {
        return new BaseEntity(EntityTypes.ARMOR_STAND, LazyReference.computed(LinCompoundTag.builder()
                .putString("id", "minecraft:armor_stand").putByte("NoGravity", (byte) 1).putByte("Small", (byte) 1).build()));
    }

    // ---- independent oracle: Bukkit API on the server thread, never FAWE's own reads

    private <T> T main(Callable<T> call) throws Exception {
        if (Bukkit.isPrimaryThread()) {
            return call.call();
        }
        // The scheduler drops errors and returns null instead
        AtomicReference<Error> error = new AtomicReference<>();
        T result = Bukkit.getScheduler().callSyncMethod(plugin, () -> {
            try {
                return call.call();
            } catch (Error e) {
                error.set(e);
                return null;
            }
        }).get(60, TimeUnit.SECONDS);
        if (error.get() != null) {
            throw new AssertionError(error.get().getMessage(), error.get());
        }
        return result;
    }

    private void eventually(Callable<Boolean> condition, String what) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!main(condition)) {
            check(System.nanoTime() < deadline, "timed out: " + what);
            Thread.sleep(50);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private Material type(int x, int y, int z) {
        return flat.getBlockAt(x, y, z).getType();
    }

    private int surface(int x, int z) throws Exception {
        return main(() -> flat.getHighestBlockYAt(x, z) + 1);
    }

    private String data(BlockVector3 pos) {
        return flat.getBlockAt(pos.x(), pos.y(), pos.z()).getBlockData().getAsString();
    }

    private String[] blocks(Region region) throws Exception {
        return blocks(flat, region);
    }

    private String[] blocks(World world, Region region) throws Exception {
        return read(region, pos -> world.getBlockAt(pos.x(), pos.y(), pos.z()).getBlockData().getAsString());
    }

    private String[] biomes(World world, Region region) throws Exception {
        return read(region, pos -> world.getBiome(pos.x(), pos.y(), pos.z()).getKey().toString());
    }

    private String[] read(Region region, Function<BlockVector3, String> reader) throws Exception {
        return main(() -> {
            List<String> result = new ArrayList<>();
            for (BlockVector3 pos : region) {
                result.add(reader.apply(pos));
            }
            return result.toArray(String[]::new);
        });
    }

    private String biome(BlockVector3 pos) {
        return flat.getBiome(pos.x(), pos.y(), pos.z()).getKey().toString();
    }

    private boolean biomeOnlyAt(BlockVector3 pos) {
        for (int x = pos.x() & ~15; x <= (pos.x() | 15); x++) {
            for (int y = pos.y() & ~15; y <= (pos.y() | 15); y++) {
                for (int z = pos.z() & ~15; z <= (pos.z() | 15); z++) {
                    boolean inside = perBlockBiomes
                            ? x == pos.x() && y == pos.y() && z == pos.z()
                            : x >> 2 == pos.x() >> 2 && y >> 2 == pos.y() >> 2 && z >> 2 == pos.z() >> 2;
                    if (inside != biome(BlockVector3.at(x, y, z)).equals("minecraft:desert")) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private int diamonds(BlockVector3 pos) {
        Block block = flat.getBlockAt(pos.x(), pos.y(), pos.z());
        if (!(block.getState() instanceof Chest chest)) {
            return -1;
        }
        var item = chest.getInventory().getItem(4);
        return item != null && item.getType() == Material.DIAMOND ? item.getAmount() : 0;
    }

    private static long stands(World world, Vector3 at) {
        return world.getEntitiesByClass(ArmorStand.class).stream()
                .filter(e -> e.isSmall() && !e.hasGravity())
                .filter(e -> e.getLocation().toVector().distanceSquared(new org.bukkit.util.Vector(at.x(), at.y(), at.z())) < 0.01)
                .count();
    }

    private String[] snapshot(Region region) throws Exception {
        return snapshot(flat, region);
    }

    private String[] snapshot(World world, Region region) throws Exception {
        return main(() -> {
            String[] out = new String[Math.toIntExact(region.getVolume())];
            int i = 0;
            for (BlockVector3 p : region) {
                out[i++] = world.getBlockAt(p.x(), p.y(), p.z()).getBlockData().getAsString()
                        + world.getBiome(p.x(), p.y(), p.z()).getKey();
            }
            return out;
        });
    }

    /** Console actor with its own id, so history lands in its own folder, that records errors instead of printing them. */
    private static final class TestActor extends BukkitCommandSender {

        private final StringBuilder errors = new StringBuilder();
        private final UUID id;

        TestActor(UUID id) {
            super(WorldEditPlugin.getInstance(), Bukkit.getConsoleSender());
            this.id = id;
        }

        @Override
        public UUID getUniqueId() {
            return id;
        }

        @Override
        public void printError(Component component) {
            errors.append(component).append('\n');
        }

        @Override
        public SessionKey getSessionKey() {
            return new SessionKey() {
                @Override
                public String getName() {
                    return "fawe-compat-" + id;
                }

                @Override
                public boolean isActive() {
                    return true;
                }

                @Override
                public boolean isPersistent() {
                    return true;
                }

                @Override
                public UUID getUniqueId() {
                    return id;
                }
            };
        }

    }

}
