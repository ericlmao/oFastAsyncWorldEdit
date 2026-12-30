package com.fastasyncworldedit.core.extent.clipboard;

import com.fastasyncworldedit.core.Fawe;
import com.fastasyncworldedit.core.configuration.Settings;
import com.fastasyncworldedit.core.internal.exception.FaweClipboardVersionMismatchException;
import com.fastasyncworldedit.core.internal.io.ByteBufferInputStream;
import com.fastasyncworldedit.core.jnbt.streamer.IntValueReader;
import com.fastasyncworldedit.core.math.IntTriple;
import com.fastasyncworldedit.core.nbt.FaweCompoundTag;
import com.fastasyncworldedit.core.util.MainUtil;
import com.fastasyncworldedit.core.util.NbtUtils;
import com.fastasyncworldedit.core.util.ReflectionUtils;
import com.fastasyncworldedit.core.world.biome.BiomeResolution;
import com.google.common.collect.Collections2;
import com.sk89q.jnbt.CompoundTag;
import com.sk89q.jnbt.DoubleTag;
import com.sk89q.jnbt.ListTag;
import com.sk89q.jnbt.NBTInputStream;
import com.sk89q.jnbt.NBTOutputStream;
import com.sk89q.jnbt.Tag;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.entity.BaseEntity;
import com.sk89q.worldedit.extension.platform.Capability;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.internal.util.LogManagerCompat;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.biome.BiomeTypes;
import com.sk89q.worldedit.world.block.BaseBlock;
import com.sk89q.worldedit.world.block.BlockState;
import com.sk89q.worldedit.world.block.BlockStateHolder;
import com.sk89q.worldedit.world.block.BlockTypes;
import com.sk89q.worldedit.world.block.BlockTypesCache;
import org.apache.logging.log4j.Logger;
import org.enginehub.linbus.tree.LinCompoundTag;
import org.enginehub.linbus.tree.LinTagType;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A clipboard with disk backed storage. (lower memory + loads on crash)
 * - Uses an auto closable RandomAccessFile for getting / setting id / data
 * - I don't know how to reduce nbt / entities to O(2) complexity, so it is stored in memory.
 */
public class DiskOptimizedClipboard extends LinearClipboard {

    public static final int VERSION = 3;
    private static final Logger LOGGER = LogManagerCompat.getLogger();
    private static final int HEADER_SIZE = 68; // Current header size
    private static final int VERSION_1_HEADER_SIZE = 22; // Header size of "version 1"
    private static final int VERSION_2_HEADER_SIZE = 27; // Header size of "version 2" i.e. when NBT/entities could be saved
    private static final int BIOME_ID_WIDTH = 2; // Bytes per biome since version 3
    private static final Map<String, LockHolder> LOCK_HOLDER_CACHE = new ConcurrentHashMap<>();

    private final HashMap<IntTriple, FaweCompoundTag> nbtMap;
    private final File file;
    private final int version;
    private final int headerSize;

    private RandomAccessFile braf;
    private MappedByteBuffer byteBuffer = null;

    private FileChannel fileChannel = null;
    private boolean hasBiomes = false;
    private boolean canHaveBiomes = true;
    private boolean warnedAboutBiomeId = false;
    // Only known once biomes are used
    private ClipboardBiomeLayout biomeLayout = null;

    /**
     * Creates a new DiskOptimizedClipboard for the given region. Creates or overwrites a file using the given UUID as a name.
     */
    public DiskOptimizedClipboard(Region region, UUID uuid) {
        this(
                region.getDimensions(),
                MainUtil.getFile(
                        Fawe.instance() != null ? Fawe.platform().getDirectory() : new File("."),
                        Settings.settings().PATHS.CLIPBOARD + File.separator + uuid + ".bd"
                )
        );
        setOffset(region.getMinimumPoint());
        setOrigin(region.getMinimumPoint());
    }

    /**
     * Creates a new DiskOptimizedClipboard with the given dimensions. Creates a new file with a random UUID name.
     *
     * @deprecated Use {@link DiskOptimizedClipboard#DiskOptimizedClipboard(Region, UUID)} or
     *         {@link DiskOptimizedClipboard#DiskOptimizedClipboard(BlockVector3, File)} to avoid creating a large number of clipboard
     *         files that won't be cleaned until `clipboard.delete-after-days` and a server restart.
     */
    @Deprecated(forRemoval = true, since = "2.3.0")
    public DiskOptimizedClipboard(BlockVector3 dimensions) {
        this(
                dimensions,
                MainUtil.getFile(
                        Fawe.platform() != null ? Fawe.platform().getDirectory() : new File("."),
                        Settings.settings().PATHS.CLIPBOARD + File.separator + UUID.randomUUID() + ".bd"
                )
        );
    }

    /**
     * New DiskOptimizedClipboard. If the file specified exists, then it will be completely overwritten. To load an existing
     * clipboard, use {@link DiskOptimizedClipboard#DiskOptimizedClipboard(File)}.
     */
    public DiskOptimizedClipboard(BlockVector3 dimensions, File file) {
        super(dimensions, BlockVector3.ZERO);
        version = VERSION;
        headerSize = HEADER_SIZE;
        if (biomeOffset() >= Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "Dimensions too large for this clipboard format. Use //lazycopy for large selections.");
        }
        nbtMap = new HashMap<>();
        try {
            this.file = file;
            try {
                if (!file.exists()) {
                    File parent = file.getParentFile();
                    if (parent != null) {
                        file.getParentFile().mkdirs();
                    }
                    file.createNewFile();
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
            this.braf = new RandomAccessFile(file, "rw");
            braf.setLength(0);
            braf.setLength(biomeOffset());
            init();
            // write getLength() etc
            byteBuffer.putChar(2, (char) version);
            byteBuffer.putChar(4, (char) getWidth());
            byteBuffer.putChar(6, (char) getHeight());
            byteBuffer.putChar(8, (char) getLength());
            byteBuffer.putInt(32, serverDataVersion());
        } catch (IOException e) {
            close();
            throw new RuntimeException(e);
        } catch (Throwable t) {
            close();
            throw t;
        }
    }

    /**
     * Load an existing file as a DiskOptimizedClipboard. The file MUST exist and MUST be created as a DiskOptimizedClipboard
     * with data written to it.
     * @deprecated Will be made private, use {@link DiskOptimizedClipboard#loadFromFile(File)}
     */
    @Deprecated(forRemoval = true, since = "2.6.2")
    public DiskOptimizedClipboard(File file) {
        this(file, VERSION);
    }

    /**
     * Load an existing file as a DiskOptimizedClipboard. The file MUST exist and MUST be created as a DiskOptimizedClipboard
     * with data written to it.
     *
     * @param file            File to read from
     * @param versionOverride An override version to allow loading of older clipboards if required
     * @deprecated Will be made private, use {@link DiskOptimizedClipboard#loadFromFile(File)}
     */
    @Deprecated(forRemoval = true, since = "2.6.2")
    public DiskOptimizedClipboard(File file, int versionOverride) {
        super(readSize(file, versionOverride), BlockVector3.ZERO);
        version = versionOverride;
        headerSize = getHeaderSizeOverrideFromVersion(versionOverride);
        nbtMap = new HashMap<>();
        try {
            this.file = file;
            this.braf = new RandomAccessFile(file, "rw");
            init();

            if (version < 3) {
                biomeLayout = ClipboardBiomeLayout.legacy(getWidth(), getHeight(), getLength());
            }

            if (headerSize >= VERSION_2_HEADER_SIZE) {
                if (readBiomeStatusFromHeader() && version >= 3) {
                    readBiomeLayoutFromHeader();
                }
                if (version >= 3) {
                    warnAboutDataVersion();
                }
                int nbtCount = readNBTSavedCountFromHeader();
                int entitiesCount = readEntitiesSavedCountFromHeader();
                if (Settings.settings().CLIPBOARD.SAVE_CLIPBOARD_NBT_TO_DISK && (nbtCount + entitiesCount > 0)) {
                    loadNBTFromFileFooter(nbtCount, entitiesCount);
                }
            } else if (braf.length() == biomeOffset() + biomeLayout.size()) {
                hasBiomes = true;
            }
            getAndSetOffsetAndOrigin();
        } catch (IOException e) {
            // Leave files that can't be read as they are
            close(false);
            throw new RuntimeException(e);
        } catch (Throwable t) {
            close(false);
            throw t;
        }
    }

    /**
     * Load a file into a new {@link DiskOptimizedClipboard} instance. Files written by older versions are supported.
     *
     * @param file File to load
     * @return new {@link DiskOptimizedClipboard} instance.
     * @throws FaweClipboardVersionMismatchException if the version of the file is not known, e.g. as it was written by a newer
     *                                               version
     */
    public static DiskOptimizedClipboard loadFromFile(final File file) {
        int version;
        try (DataInputStream is = new DataInputStream(new FileInputStream(file))) {
            is.readChar();
            version = is.readChar();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        if (version < 1 || version > VERSION) {
            throw new FaweClipboardVersionMismatchException(VERSION, version);
        }
        return new DiskOptimizedClipboard(file, version);
    }

    private static BlockVector3 readSize(File file, int expectedVersion) {
        try (DataInputStream is = new DataInputStream(new FileInputStream(file))) {
            is.skipBytes(2);
            int version = is.readChar();
            if (version != expectedVersion) {
                throw new FaweClipboardVersionMismatchException(expectedVersion, version);
            }
            return BlockVector3.at(is.readChar(), is.readChar(), is.readChar());
        } catch (IOException e) {
            e.printStackTrace();
            throw new RuntimeException(e);
        }
    }

    private static int serverDataVersion() {
        return WorldEdit.getInstance().getPlatformManager().queryCapability(Capability.WORLD_EDITING).getDataVersion();
    }

    private void warnAboutDataVersion() {
        int dataVersion = byteBuffer.getInt(32);
        int serverDataVersion = serverDataVersion();
        if (dataVersion != serverDataVersion) {
            LOGGER.warn(
                    "Clipboard file {} was saved with Minecraft data version {}, but the server uses {}. Blocks and biomes may differ.",
                    file.getName(),
                    dataVersion,
                    serverDataVersion
            );
        }
    }

    private void readBiomeLayoutFromHeader() throws IOException {
        int shift = byteBuffer.get(27);
        int idWidth = byteBuffer.get(28);
        BiomeResolution resolution = BiomeResolution.fromShift(shift);
        if (resolution == null || idWidth != BIOME_ID_WIDTH) {
            throw new IOException("Unknown biome storage in clipboard: cell shift " + shift + ", " + idWidth + " bytes per biome");
        }
        biomeLayout = ClipboardBiomeLayout.of(resolution, getWidth(), getHeight(), getLength());
    }

    private void writeBiomeLayoutToHeader() {
        byteBuffer.put(27, (byte) biomeLayout.shift());
        byteBuffer.put(28, (byte) BIOME_ID_WIDTH);
    }

    private ClipboardBiomeLayout biomeLayout() {
        if (biomeLayout == null) {
            biomeLayout = ClipboardBiomeLayout.of(BiomeResolution.current(), getWidth(), getHeight(), getLength());
        }
        return biomeLayout;
    }

    private int biomeIdWidth() {
        return version >= 3 ? BIOME_ID_WIDTH : 1;
    }

    /**
     * Position in the file at which blocks end and biomes start, if there are any.
     */
    private long biomeOffset() {
        return headerSize + ((long) getVolume() << 1);
    }

    /**
     * Position in the file at which blocks and biomes end and NBT starts, if there is any.
     */
    private long footerOffset() {
        return biomeOffset() + (hasBiomes ? (long) biomeLayout().size() * biomeIdWidth() : 0);
    }

    private void loadNBTFromFileFooter(int nbtCount, int entitiesCount) throws IOException {
        long offset = footerOffset();
        MappedByteBuffer tmp = fileChannel.map(FileChannel.MapMode.READ_ONLY, offset, braf.length() - offset);
        try (NBTInputStream nbtIS = new NBTInputStream(MainUtil.getCompressedIS(new ByteBufferInputStream(tmp)))) {
            Iterator<CompoundTag> iter = nbtIS.toIterator();
            while (nbtCount > 0 && iter.hasNext()) { // TileEntities are stored "before" entities
                LinCompoundTag tag = iter.next().toLinTag();
                int x = tag.getTag("x", LinTagType.intTag()).valueAsInt();
                int y = tag.getTag("y", LinTagType.intTag()).valueAsInt();
                int z = tag.getTag("z", LinTagType.intTag()).valueAsInt();
                IntTriple pos = new IntTriple(x, y, z);
                nbtMap.put(pos, FaweCompoundTag.of(tag));
                nbtCount--;
            }
            while (entitiesCount > 0 && iter.hasNext()) {
                CompoundTag tag = iter.next();
                Tag posTag = tag.getValue().get("Pos");
                if (posTag == null) {
                    LOGGER.warn("Missing pos tag: {}", tag);
                    return;
                }
                List<DoubleTag> pos = (List<DoubleTag>) posTag.getValue();
                double x = pos.get(0).getValue();
                double y = pos.get(1).getValue();
                double z = pos.get(2).getValue();
                BaseEntity entity = new BaseEntity(tag);
                BlockArrayClipboard.ClipboardEntity clipboardEntity = new BlockArrayClipboard.ClipboardEntity(
                        this,
                        x,
                        y,
                        z,
                        0f,
                        0f,
                        entity
                );
                this.entities.add(clipboardEntity);
                entitiesCount--;
            }
        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            closeDirectBuffer(tmp);
        }
    }

    private int getHeaderSizeOverrideFromVersion(int versionOverride) {
        return switch (versionOverride) {
            case 1 -> VERSION_1_HEADER_SIZE;
            case 2 -> VERSION_2_HEADER_SIZE;
            case VERSION -> HEADER_SIZE;
            default -> throw new FaweClipboardVersionMismatchException(VERSION, versionOverride);
        };
    }

    @Override
    public URI getURI() {
        return file.toURI();
    }

    public File getFile() {
        return file;
    }

    private void init() throws IOException {
        if (this.fileChannel == null) {
            this.fileChannel = braf.getChannel();
            if (Settings.settings().CLIPBOARD.LOCK_CLIPBOARD_FILE) {
                try {
                    FileLock lock = this.fileChannel.lock();
                    LOCK_HOLDER_CACHE.put(file.getName(), new LockHolder(lock));
                } catch (OverlappingFileLockException e) {
                    LockHolder existing = LOCK_HOLDER_CACHE.get(file.getName());
                    if (existing != null) {
                        long ms = System.currentTimeMillis() - existing.lockHeldSince;
                        LOGGER.error(
                                "Cannot lock clipboard file {} acquired by thread {}, {}ms ago",
                                file.getName(),
                                existing.thread,
                                ms
                        );
                    }
                    // Rethrow to prevent clipboard access
                    throw e;
                }
            }
            this.byteBuffer = fileChannel.map(FileChannel.MapMode.READ_WRITE, 0, braf.length());
        }
    }

    private boolean initBiome() {
        if (hasBiomes) {
            return true;
        }
        if (!canHaveBiomes) {
            return false;
        }
        long offset = biomeOffset();
        long length = offset + (long) biomeLayout().size() * biomeIdWidth();
        if (length >= Integer.MAX_VALUE) {
            LOGGER.error("Dimensions are too large for biomes to be stored in clipboard file {}", file.getName());
            canHaveBiomes = false;
            return false;
        }
        try {
            long oldLength = braf.length();
            if (oldLength < length) {
                braf.setLength(length);
            }
            MappedByteBuffer extended = fileChannel.map(FileChannel.MapMode.READ_WRITE, 0, braf.length());
            closeDirectBuffer(byteBuffer);
            byteBuffer = extended;
            if (oldLength > offset) {
                // Biomes replace the NBT of a clipboard loaded from disk. If enabled, it is written again when closing.
                for (int i = (int) offset; i < Math.min(oldLength, length); i++) {
                    byteBuffer.put(i, (byte) 0);
                }
                if (headerSize >= VERSION_2_HEADER_SIZE) {
                    writeNBTSavedCountToHeader(0);
                    writeEntitiesSavedCountToHeader(0);
                }
            }
            hasBiomes = true;
            if (version >= 3) {
                writeBiomeLayoutToHeader();
            }
            if (headerSize >= VERSION_2_HEADER_SIZE) {
                writeBiomeStatusToHeader();
            }
            return true;
        } catch (IOException e) {
            LOGGER.error("Could not extend clipboard file {} to store biomes", file.getName(), e);
            return false;
        }
    }

    @Override
    public boolean hasBiomes() {
        return hasBiomes;
    }

    @Override
    public boolean setBiome(BlockVector3 position, BiomeType biome) {
        return setBiome(position.x(), position.y(), position.z(), biome);
    }

    @Override
    public boolean setBiome(int x, int y, int z, BiomeType biome) {
        setBiome(getBiomeIndex(x, y, z), biome);
        return true;
    }

    @Override
    public void setBiome(int index, BiomeType biome) {
        if (!initBiome()) {
            return;
        }
        int offset = (int) biomeOffset();
        if (version >= 3) {
            byteBuffer.putChar(offset + index * BIOME_ID_WIDTH, biome == null ? 0 : (char) (biome.getInternalId() + 1));
        } else if (biome != null) {
            // Clipboards saved by older versions have a single byte per biome, and no way to unset one
            int id = biome.getInternalId();
            if (id > 0xFF) {
                if (!warnedAboutBiomeId) {
                    warnedAboutBiomeId = true;
                    LOGGER.warn(
                            "Biome {} can't be stored in clipboard file {} saved by an older version. Copy again to fix this.",
                            biome,
                            file.getName()
                    );
                }
                return;
            }
            byteBuffer.put(offset + index, (byte) id);
        }
    }

    /**
     * Get the internal id of a biome, or -1 if it is not set.
     */
    private int getBiomeId(int index) {
        int offset = (int) biomeOffset();
        if (version >= 3) {
            return byteBuffer.getChar(offset + index * BIOME_ID_WIDTH) - 1;
        }
        return byteBuffer.get(offset + index) & 0xFF;
    }

    @Override
    public BiomeType getBiome(int index) {
        if (!hasBiomes()) {
            return null;
        }
        int id = getBiomeId(index);
        return id == -1 ? null : BiomeTypes.get(id);
    }

    @Override
    public void streamBiomes(IntValueReader task) {
        if (!hasBiomes()) {
            return;
        }
        try {
            for (int y = 0; y < getHeight(); y++) {
                for (int z = 0; z < getLength(); z++) {
                    for (int x = 0; x < getWidth(); x++) {
                        int biome = getBiomeId(getBiomeIndex(x, y, z));
                        if (biome != -1) {
                            task.applyInt(getIndex(x, y, z), biome);
                        }
                    }
                }
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public BiomeType getBiomeType(int x, int y, int z) {
        return getBiome(getBiomeIndex(x, y, z));
    }

    @Override
    public BiomeType getBiome(BlockVector3 position) {
        return getBiome(getBiomeIndex(position.x(), position.y(), position.z()));
    }

    public BlockArrayClipboard toClipboard() {
        try {
            Region region = getRegion();
            region.shift(offset);
            BlockArrayClipboard clipboard = new BlockArrayClipboard(region, this);
            clipboard.setOrigin(getOrigin().add(offset));
            return clipboard;
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return null;
    }

    @Override
    public void setOrigin(BlockVector3 origin) {
        super.setOrigin(origin);
        origin = origin.subtract(offset);
        try {
            writePositionToHeader(origin, 10, 44);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    @Override
    protected void setOffset(BlockVector3 offset) {
        super.setOffset(offset);
        try {
            writePositionToHeader(offset, 16, 56);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    private void getAndSetOffsetAndOrigin() {
        super.setOffset(readPositionFromHeader(16, 56));
        super.setOrigin(readPositionFromHeader(10, 44));
    }

    /**
     * Versions before 3 only have space for shorts, which is not enough for positions in a world.
     */
    private void writePositionToHeader(BlockVector3 position, int legacyIndex, int index) {
        if (version >= 3) {
            byteBuffer.putInt(index, position.x());
            byteBuffer.putInt(index + 4, position.y());
            byteBuffer.putInt(index + 8, position.z());
        } else {
            byteBuffer.putShort(legacyIndex, (short) position.x());
            byteBuffer.putShort(legacyIndex + 2, (short) position.y());
            byteBuffer.putShort(legacyIndex + 4, (short) position.z());
        }
    }

    private BlockVector3 readPositionFromHeader(int legacyIndex, int index) {
        if (version >= 3) {
            return BlockVector3.at(byteBuffer.getInt(index), byteBuffer.getInt(index + 4), byteBuffer.getInt(index + 8));
        }
        return BlockVector3.at(
                byteBuffer.getShort(legacyIndex),
                byteBuffer.getShort(legacyIndex + 2),
                byteBuffer.getShort(legacyIndex + 4)
        );
    }

    @Override
    public void flush() {
        byteBuffer.force();
    }

    private void closeDirectBuffer(ByteBuffer cb) {
        if (cb == null || !cb.isDirect()) {
            return;
        }
        ReflectionUtils.getUnsafe().invokeCleaner(cb);
    }

    private void writeBiomeStatusToHeader() {
        byteBuffer.put(22, (byte) (hasBiomes ? 1 : 0));
    }

    private void writeNBTSavedCountToHeader(int count) {
        writeCountToHeader(count, 23, 36);
    }

    private void writeEntitiesSavedCountToHeader(int count) {
        writeCountToHeader(count, 25, 40);
    }

    private void writeCountToHeader(int count, int legacyIndex, int index) {
        if (version >= 3) {
            byteBuffer.putInt(index, count);
        } else {
            byteBuffer.putChar(legacyIndex, (char) count);
        }
    }

    private boolean readBiomeStatusFromHeader() {
        return this.hasBiomes = byteBuffer.get(22) == 1;
    }

    private int readNBTSavedCountFromHeader() {
        return version >= 3 ? byteBuffer.getInt(36) : byteBuffer.getChar(23);
    }

    private int readEntitiesSavedCountFromHeader() {
        return version >= 3 ? byteBuffer.getInt(40) : byteBuffer.getChar(25);
    }

    @Override
    @SuppressWarnings("ResultOfMethodCallIgnored")
    public void close() {
        close(true);
    }

    private void close(boolean save) {
        try {
            if (byteBuffer != null) {
                if (save && headerSize >= VERSION_2_HEADER_SIZE) {
                    if (Settings.settings().CLIPBOARD.SAVE_CLIPBOARD_NBT_TO_DISK) {
                        try {
                            writeNBTToDisk();
                        } catch (Exception e) {
                            LOGGER.error("Unable to save NBT data to disk.", e);
                        }
                    }
                    writeBiomeStatusToHeader();
                }
                byteBuffer.force();
                fileChannel.close();
                braf.close();
                file.setWritable(true);
                MappedByteBuffer tmpBuffer = byteBuffer;
                byteBuffer = null;
                closeDirectBuffer(tmpBuffer);
                fileChannel = null;
                braf = null;
            } else if (fileChannel != null) {
                fileChannel.close();
                fileChannel = null;
            }
        } catch (IOException e) {
            e.printStackTrace();
            if (fileChannel != null) {
                try {
                    fileChannel.close();
                    fileChannel = null;
                } catch (IOException ex) {
                    LOGGER.error("Could not close file channel on clipboard {}. If this belongs to a player, the server may " +
                            "need to be restarted for clipboard use to work.", getFile().getName(), ex);
                }
            }
        }
    }

    private void writeNBTToDisk() throws IOException {
        if (!nbtMap.isEmpty() || !entities.isEmpty()) {
            long footerOffset = footerOffset();
            long nbtBytesRemaining = Integer.MAX_VALUE - footerOffset;
            byte[] output = null;
            boolean entitiesFit = false;
            // Closing a BAOS does nothing
            ByteArrayOutputStream baOS = new ByteArrayOutputStream();
            try (NBTOutputStream nbtOS = new NBTOutputStream(MainUtil.getCompressedOS(
                    baOS,
                    Settings.settings().CLIPBOARD.COMPRESSION_LEVEL
            ))) {
                if (!nbtMap.isEmpty()) {
                    try {
                        for (FaweCompoundTag tag : nbtMap.values()) {
                            nbtOS.writeTag(new CompoundTag(tag.linTag()));
                        }
                    } catch (IOException e) {
                        e.printStackTrace();
                    }
                    nbtOS.flush();
                    if (baOS.size() > nbtBytesRemaining) {
                        LOGGER.warn(
                                "Clipboard file {} does not have enough remaining space to store NBT data on disk.",
                                file.getName()
                        );
                        writeNBTSavedCountToHeader(0);
                        writeEntitiesSavedCountToHeader(0);
                        return;
                    } else {
                        writeNBTSavedCountToHeader(nbtMap.size());
                    }
                    output = baOS.toByteArray(); //Keep this in case entities are unable to fit.
                }

                if (!entities.isEmpty()) {
                    try {
                        for (BlockArrayClipboard.ClipboardEntity entity : entities) {
                            if (entity.getState() != null && entity.getState().getNbtData() != null) {
                                CompoundTag data = entity.getState().getNbtData();
                                HashMap<String, Tag<?, ?>> value = new HashMap<>(data.getValue());
                                List<DoubleTag> pos = new ArrayList<>(3);
                                pos.add(new DoubleTag(entity.getLocation().x()));
                                pos.add(new DoubleTag(entity.getLocation().y()));
                                pos.add(new DoubleTag(entity.getLocation().z()));
                                value.put("Pos", new ListTag(DoubleTag.class, pos));
                                nbtOS.writeTag(new CompoundTag(value));
                            }
                        }
                    } catch (IOException e) {
                        e.printStackTrace();
                    }
                    nbtOS.flush();
                    if (baOS.size() > nbtBytesRemaining) {
                        LOGGER.warn(
                                "Clipboard file {} does not have enough remaining space to store entity data on disk.",
                                file.getName()
                        );
                        writeEntitiesSavedCountToHeader(0);
                    } else {
                        entitiesFit = true;
                        writeEntitiesSavedCountToHeader(entities.size());
                    }
                }
            }

            if (entitiesFit || entities.isEmpty()) {
                output = baOS.toByteArray();
            }

            if (output == null) {
                return;
            }

            // Replace NBT the file may already have. It can't be truncated on all systems while it is mapped.
            if (this.braf.length() < footerOffset + output.length) {
                this.braf.setLength(footerOffset + output.length);
            }
            MappedByteBuffer tempBuffer = fileChannel.map(
                    FileChannel.MapMode.READ_WRITE,
                    footerOffset,
                    output.length
            );
            tempBuffer.put(output);
            tempBuffer.force();
            closeDirectBuffer(tempBuffer);
        } else {
            writeNBTSavedCountToHeader(0);
            writeEntitiesSavedCountToHeader(0);
        }
    }

    @Override
    public Collection<CompoundTag> getTileEntities() {
        return Collections2.transform(nbtMap.values(), fct -> new CompoundTag(fct.linTag()));
    }

    public int getIndex(int x, int y, int z) {
        return x + y * getArea() + z * getWidth();
    }

    public int getBiomeIndex(int x, int y, int z) {
        return biomeLayout().index(x, y, z);
    }

    @Override
    public BaseBlock getFullBlock(int x, int y, int z) {
        return toBaseBlock(getBlock(x, y, z), x, y, z);
    }

    private BaseBlock toBaseBlock(BlockState state, int i) {
        if (state.getMaterial().hasContainer() && !nbtMap.isEmpty()) {
            FaweCompoundTag nbt;
            if (nbtMap.size() < 4) {
                nbt = null;
                for (Map.Entry<IntTriple, FaweCompoundTag> entry : nbtMap.entrySet()) {
                    IntTriple key = entry.getKey();
                    int index = getIndex(key.x(), key.y(), key.z());
                    if (index == i) {
                        nbt = entry.getValue();
                        break;
                    }
                }
            } else {
                int y = i / getArea();
                int newI = i - y * getArea();
                int z = newI / getWidth();
                int x = newI - z * getWidth();
                nbt = nbtMap.get(new IntTriple(x, y, z));
            }
            return state.toBaseBlock(nbt == null ? null : nbt.linTag());
        }
        return state.toBaseBlock();
    }

    private BaseBlock toBaseBlock(BlockState state, int x, int y, int z) {
        if (state.getMaterial().hasContainer() && !nbtMap.isEmpty()) {
            FaweCompoundTag nbt = nbtMap.get(new IntTriple(x, y, z));
            return state.toBaseBlock(nbt == null ? null : nbt.linTag());
        }
        return state.toBaseBlock();
    }

    @Override
    public BaseBlock getFullBlock(int i) {
        return toBaseBlock(getBlock(i), i);
    }

    @Override
    public BlockState getBlock(int index) {
        try {
            int diskIndex = headerSize + (index << 1);
            char ordinal = byteBuffer.getChar(diskIndex);
            return BlockState.getFromOrdinal(ordinal);
        } catch (IndexOutOfBoundsException ignored) {
        }
        return BlockTypes.AIR.getDefaultState();
    }

    @Override
    public BlockState getBlock(int x, int y, int z) {
        return getBlock(getIndex(x, y, z));
    }

    @Override
    public boolean tile(final int x, final int y, final int z, final FaweCompoundTag tile) throws WorldEditException {
        nbtMap.put(new IntTriple(x, y, z), NbtUtils.withPosition(tile, x, y, z));
        return true;
    }

    @Override
    public <B extends BlockStateHolder<B>> boolean setBlock(int x, int y, int z, B block) {
        try {
            int index = headerSize + (getIndex(x, y, z) << 1);
            char ordinal = block.getOrdinalChar();
            if (ordinal == BlockTypesCache.ReservedIDs.__RESERVED__) {
                ordinal = BlockTypesCache.ReservedIDs.AIR;
            }
            byteBuffer.putChar(index, ordinal);
            boolean hasNbt = block instanceof BaseBlock && block.hasNbtData();
            if (hasNbt) {
                setTile(x, y, z, block.getNbtData());
            }
            return true;
        } catch (Exception e) {
            e.printStackTrace();
        }
        return false;
    }

    @Override
    public <B extends BlockStateHolder<B>> boolean setBlock(int i, B block) {
        try {
            char ordinal = block.getOrdinalChar();
            int index = headerSize + (i << 1);
            byteBuffer.putChar(index, ordinal);
            boolean hasNbt = block instanceof BaseBlock && block.hasNbtData();
            if (hasNbt) {
                int y = i / getArea();
                int newI = i - y * getArea();
                int z = newI / getWidth();
                int x = newI - z * getWidth();
                setTile(x, y, z, block.getNbtData());
            }
            return true;
        } catch (Exception e) {
            e.printStackTrace();
        }
        return false;
    }

    private static class LockHolder {

        final FileLock lock;
        final long lockHeldSince;
        final String thread;

        LockHolder(FileLock lock) {
            this.lock = lock;
            lockHeldSince = System.currentTimeMillis();
            this.thread = Thread.currentThread().getName();
        }
    }


}
