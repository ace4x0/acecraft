package acecraft.client;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * What a Photo Frame shows. It is the game's own item frame, invisible, holding an item with this written on it: id of the photo ("" = none yet,
 * "newest" = always the latest one), w = blocks wide, r = height per 1000 of width. The same class is in the server and the player add-on: change both together.
 */
public record FrameData(String id, int w, int r) {
    public static final int WIDEST = 6;
    static final String KEY = "acecraft_photo", NEWEST = "newest";

    /** Null: a normal item frame, or whatever else is in it. */
    public static FrameData of(ItemStack held) {
        var data = held.get(DataComponents.CUSTOM_DATA);
        if (data == null || !data.contains(KEY)) return null;
        CompoundTag t = data.copyTag().getCompoundOrEmpty(KEY);
        return new FrameData(t.getStringOr("id", ""), Math.clamp(t.getIntOr("w", 1), 1, WIDEST), Math.clamp(t.getIntOr("r", 562), 300, 1800));
    }

    void write(ItemStack held) {
        CompoundTag t = new CompoundTag(), all = new CompoundTag();
        t.putString("id", id); t.putInt("w", w); t.putInt("r", r); all.put(KEY, t);
        net.minecraft.world.item.component.CustomData.set(DataComponents.CUSTOM_DATA, held, all);
    }

    /** Upright photos count their size in height, so that no frame gets huge. */
    double wide() { return (r > 1000 ? w * 1000.0 / r : w) - 0.02; }
    double high() { return (r > 1000 ? w : w * r / 1000.0) - 0.02; }

    /** The space of the whole picture, so that all of it can be clicked. An even number of blocks lines up with the blocks, half a block to the right. */
    public AABB box(BlockPos at, Direction to) {
        Vec3 c = Vec3.atCenterOf(at).relative(to, -0.46875);
        if (to.getAxis() == Direction.Axis.Y) return AABB.ofSize(c, wide(), 0.0625, high());
        if (r <= 1000 && w % 2 == 0) c = c.relative(to.getCounterClockWise(), 0.5);
        return to.getAxis() == Direction.Axis.X ? AABB.ofSize(c, 0.0625, high(), wide()) : AABB.ofSize(c, wide(), high(), 0.0625);
    }
}
