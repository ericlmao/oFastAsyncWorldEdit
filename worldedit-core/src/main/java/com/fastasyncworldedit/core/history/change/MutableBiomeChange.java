package com.fastasyncworldedit.core.history.change;

import com.fastasyncworldedit.core.math.MutableBlockVector3;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.history.UndoContext;
import com.sk89q.worldedit.history.change.Change;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.biome.BiomeTypes;
import org.jetbrains.annotations.Nullable;

public class MutableBiomeChange implements Change {

    private final MutableBlockVector3 mutable = new MutableBlockVector3();
    @Nullable
    private BiomeType from;
    @Nullable
    private BiomeType to;

    public MutableBiomeChange() {
    }

    public void setBiome(int x, int y, int z, int from, int to) {
        setBiome(x, y, z, BiomeTypes.get(from), BiomeTypes.get(to));
    }

    /**
     * Set the change this represents.
     *
     * @param x    block x
     * @param y    block y
     * @param z    block z
     * @param from previous biome. If null, undoing has no effect
     * @param to   new biome. If null, redoing has no effect
     * @since TODO
     */
    public void setBiome(int x, int y, int z, @Nullable BiomeType from, @Nullable BiomeType to) {
        mutable.setComponents(x, y, z);
        this.from = from;
        this.to = to;
    }

    @Override
    public void undo(UndoContext context) throws WorldEditException {
        if (from != null) {
            context.getExtent().setBiome(mutable, from);
        }
    }

    @Override
    public void redo(UndoContext context) throws WorldEditException {
        if (to != null) {
            context.getExtent().setBiome(mutable, to);
        }
    }

}
