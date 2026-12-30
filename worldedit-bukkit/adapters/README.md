# Minecraft adapters

FAWE edits chunks through Minecraft's internal code, which changes with most releases. This directory has one implementation for
every supported release and keeps what differs between them in a few small classes.

```
gradle/minecraft-versions.json      supported releases, the only place that lists them
worldedit-bukkit/adapters/
  shared/                           the implementation, compiled once for every release
  compat/<seam>/<since>/            code that differs between releases
  adapter-<release>/                Gradle project that compiles shared + compat for one release
worldedit-bukkit/compat-test/       tests on real servers
```

## Layers

| Layer | Where | May use |
|---|---|---|
| Core | `worldedit-core` | No Bukkit, no Minecraft |
| Platform | `worldedit-bukkit/src` | Paper API |
| Shared NMS | `adapters/shared` | Minecraft code that is the same in all releases |
| Seams | `adapters/compat` | Minecraft code of one release |

`PaperweightFaweAdapter` implements `BukkitImplAdapter`, the interface between the platform and everything below. It delegates to
classes with one job each, for example `ChunkSections`, `ChunkEntities`, `ItemConverter` or `FeatureGenerator`.

## Seams

A seam is a class whose name ends with `Compat`. Every directory below `compat/<seam>/` holds the same class with the same methods
and is named after the first release it works with. A release uses the newest directory that is not newer than itself, so a seam
that has `26.1` and `26.3` uses `26.1` for 26.2 and `26.3` for 26.4.

Rules:

- Shared code must not check the version. Move the difference into a seam.
- Keep seams small. Take and return values, and leave decisions to the shared code.
- Prefer code that compiles everywhere over a seam. For example, `fluidState.getType()` works on every release, even though the
  set of fluids changed in 26.4.
- If Minecraft changed a method we override, make the seam a base class (`LevelCompat`, `ChunkAccessCompat`), so that `@Override`
  still catches the next rename.

## Building

`buildlogic.adapter` compiles `shared` and the matching seams against the dev bundle from the manifest. It then moves the classes from
`com.fastasyncworldedit.bukkit.nms` to a package per release, for example `com.fastasyncworldedit.bukkit.nms.v26_4`, and
`:worldedit-bukkit:shadowJar` puts all of them into the plugin.

At startup `BukkitImplLoader` reads the manifest from the jar and loads the adapter for the data version of the server. A server
between or after the known releases uses the closest older adapter, with a warning after the known range. There is no fallback to
another adapter if the matching one fails to load. The error is logged.

IntelliJ IDEA attaches `shared` to only one of the adapter projects. To see errors for all releases, compile them:

```
./gradlew :worldedit-bukkit:adapters:adapter-26.1:compileJava :worldedit-bukkit:adapters:adapter-26.4:compileJava
```

## Biomes

Minecraft stores biomes per 4x4x4 blocks up to 26.3 and per block since 26.4. Core code must not assume either. Use
`BiomeResolution.current()` for sizes and indices, and `BiomeSection` to pass biomes around. Biome history stores its resolution, so
edits made before a server upgrade can still be undone.

Clipboards count the cells from their corner. Before 26.4, biomes of a selection whose corner is not a multiple of 4 therefore move
by up to 3 blocks when they are copied.

Biome history and clipboard files written by this version cannot be read by older versions of FAWE.

## Testing

```
./gradlew :worldedit-bukkit:compat-test:compatTest-26.4   # one release
./gradlew :worldedit-bukkit:compat-test:compatTest        # all, one after another
```

Each task starts the Paper build from the manifest twice. The first run edits worlds through FAWE and checks the result with the
Bukkit API, the second run checks what was saved and undoes an edit from the history on disk. Running it accepts the
[Minecraft EULA](https://aka.ms/MinecraftEULA) for the test server. Results are in `compat-test/build/test-results/compat-test`,
server logs in `compat-test/build/compat-test/<release>`.

Always read results with the Bukkit API in these tests. FAWE's own reads could have the same bug as its writes.

## Known limitations

- Placing chunks does not update points of interest, so villagers do not notice beds or job sites that FAWE placed. Minecraft logs
  "POI data mismatch" when such a block is removed later.
- Structures and features are captured as blocks, without the contents of their chests and spawners.
- Snapshots of a whole level folder only provide its overworld. To restore another dimension, put its folder
  (`dimensions/<namespace>/<path>`) into the snapshot and name it after the Bukkit world.

## Adding a Minecraft release

1. Add an entry to `gradle/minecraft-versions.json`. `dataVersion` is the range from the `version.json` in the server jars.
   A hotfix that works with the existing code only needs an update of `devBundle`, `server`, `minecraft` and `dataVersion.max`.
2. Copy an `adapter-<release>` directory and compile it.
3. Fix compile errors with a new directory in the affected seams, or with a new seam.
4. Compile the other releases and run the compatibility tests.
5. Update `curseforge-game-versions` in `.github/workflows/upload-release-assets.yml` and the versions in
   `.github/ISSUE_TEMPLATE/bug_report.yml`.

To drop the oldest release, remove its entry and `adapter-<release>` directory, then delete the seam directories no release uses.
Rename the oldest remaining directory of a seam to the new minimum.
