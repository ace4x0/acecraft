package acecraft.client;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Puts a torch down where monsters could spawn, as the player walks. Off at every start of the game unless the player chose otherwise; a key turns it on.
 * Only uses torches in the hand, the other hand or the hotbar, only on ground the player could click, and never opens or changes a block.
 */
public final class AutoTorch {
    private static final int REACH = 4, PAUSE = 8, FORGET = 100, SETTLE = 10, AGAIN = 10, LOOKS = 8, DUG = 60, MOST = 8000;   // ticks: wait for the light after a torch; try a refused spot again; stay dark this long first; measure a spot again. Spots measured at a time. Ticks after digging before small places get a torch; blocks looked at for one
    private static long lastDig = -DUG;
    private static BlockPos ahead, aheadFrom; private static int aheadSteps;   // the place found last where a normally spaced torch can go, and from where
    private static boolean on, told;
    private static int wait;
    private static long time;
    private static final Map<BlockPos, Long> TRIED = new HashMap<>(), NEAR = new HashMap<>();   // refused; too close to light
    private static Map<BlockPos, Long> dark = new HashMap<>();   // since when each spot around the player is dark

    public static boolean on() { return on; }

    public static void toggle() {
        on = !on; told = false; wait = 0; TRIED.clear(); NEAR.clear(); dark.clear(); ahead = lastFeet = null;
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null) p.sendOverlayMessage(Component.literal(on ? "Auto torch: on. It uses the torches in your " + (Settings.TORCH_FROM.get() == Settings.From.HELD ? "hand" : "hotbar") : "Auto torch: off").withColor(on ? 0xFFD21F : 0xFFFFFF));
    }

    static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) { on = Settings.TORCH_START.get(); told = false; ahead = lastFeet = null; return; }   // not in a world
        time++;
        if (mc.gameMode.isDestroying()) lastDig = time;
        if (!on || wait-- > 0) return;
        wait = 1;
        if (!p.isAlive() || p.isSpectator() || !p.mayBuild() || p.isUsingItem() || p.isSleeping() || mc.gui.screen() != null) return;
        int slot = torches(p);
        if (slot == -1) {
            if (Settings.TORCH_FROM.get() == Settings.From.HELD) return;   // simply not holding any now
            if (!told) { p.sendOverlayMessage(Component.literal("Auto torch: no torches in your hotbar").withColor(0xFF6A5A)); told = true; }
            return;
        }
        told = false;
        if (slot >= 0 && slot != p.getInventory().getSelectedSlot() && mc.gameMode.isDestroying()) return;   // do not break off the mining
        TRIED.values().removeIf(t -> time - t > FORGET); NEAR.values().removeIf(t -> time - t > AGAIN);
        BlockHitResult hit = best(mc.level, p);
        if (hit == null) return;
        TRIED.put(hit.getBlockPos().above().immutable(), time);
        wait = PAUSE;
        if (slot == -2) { place(mc, p, InteractionHand.OFF_HAND, hit); return; }
        int before = p.getInventory().getSelectedSlot();
        p.getInventory().setSelectedSlot(slot);
        try { place(mc, p, InteractionHand.MAIN_HAND, hit); } finally { p.getInventory().setSelectedSlot(before); }
    }

    private static void place(Minecraft mc, LocalPlayer p, InteractionHand hand, BlockHitResult hit) {
        var swing = p.getItemInHand(hand).getInteractAnimation();
        if (mc.gameMode.useItemOn(p, hand, hit) instanceof InteractionResult.Success) p.swing(hand, swing, false);
    }

    /** -2: other hand, 0 to 8: hotbar, -1: none. */
    private static int torches(LocalPlayer p) {
        if (p.getOffhandItem().is(Items.TORCH)) return -2;
        if (p.getMainHandItem().is(Items.TORCH)) return p.getInventory().getSelectedSlot();
        if (Settings.TORCH_FROM.get() == Settings.From.HOTBAR) for (int i = 0; i < 9; i++) if (p.getInventory().getItem(i).is(Items.TORCH)) return i;
        return -1;
    }

    private static BlockPos lastFeet;   // where the last look was from
    private static boolean inside(BlockPos feet, BlockPos b) { int y = b.getY() - feet.getY(); return Math.abs(b.getX() - feet.getX()) <= REACH && Math.abs(b.getZ() - feet.getZ()) <= REACH && y >= -3 && y <= 2; }

    private static BlockHitResult best(Level level, LocalPlayer p) {
        BlockPos feet = p.blockPosition();
        Vec3 eye = p.getEyePosition();
        double reach = Math.min(p.blockInteractionRange(), 4.5) - 0.2, most = reach * reach;
        Map<BlockPos, Long> now = new HashMap<>(); List<BlockPos> ready = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-REACH, -3, -REACH), feet.offset(REACH, 2, REACH))) {
            Vec3 top = new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            if (!free(level, pos) || !MobLight.spot(level, pos) || !dark(level, pos) || !MobLight.monstersHere(level, pos) || TRIED.containsKey(pos)) continue;
            // a hole that was just dug has light 0 until the light around it flows in; a spot the player walked up to was dark already
            BlockPos here = pos.immutable(); long since = dark.getOrDefault(here, lastFeet == null || inside(lastFeet, here) ? time : time - SETTLE); now.put(here, since);
            if (eye.distanceToSqr(top) < most && time - since >= SETTLE && !NEAR.containsKey(here)) ready.add(here);
        }
        dark = now; lastFeet = feet;
        ready.sort(Comparator.comparingDouble(b -> eye.distanceToSqr(b.getX() + 0.5, b.getY(), b.getZ() + 0.5)));
        int looks = 0, gap = Settings.TORCH_GAP.get(); List<BlockPos> small = new ArrayList<>();
        for (BlockPos pos : ready) {
            BlockHitResult hit = click(level, p, pos);
            if (hit == null) continue;
            if (looks++ >= LOOKS) break;   // the others next time
            if (farFromLight(level, pos, gap)) return hit;
            NEAR.put(pos, time); small.add(pos);
        }
        // Too close to light for the spacing. That is fine where the dark goes on: the next torch goes further in and lights this too.
        // In a corner or a small pocket no such place exists, so it gets a torch now. Not while digging: the tunnel's end is always such a corner.
        if (small.isEmpty() || time - lastDig < DUG) return null;
        int steps = lights(level);
        if (ahead != null && good(level, ahead) && farFromLight(level, ahead, gap)) small.removeIf(b -> b.distManhattan(aheadFrom) + aheadSteps <= steps);
        if (small.isEmpty()) return null;
        BlockPos pos = pocket(level, small.getFirst(), small, gap, steps);
        return pos == null ? null : click(level, p, pos);
    }

    /** The click that puts a torch there, or null if the player cannot see the ground. */
    private static BlockHitResult click(Level level, LocalPlayer p, BlockPos pos) {
        BlockPos ground = pos.below();
        BlockHitResult seen = level.clip(new ClipContext(p.getEyePosition(), new Vec3(pos.getX() + 0.5, pos.getY() - 0.01, pos.getZ() + 0.5), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        return seen.getType() == HitResult.Type.BLOCK && seen.getBlockPos().equals(ground) && seen.getDirection() == Direction.UP ? new BlockHitResult(seen.getLocation(), Direction.UP, ground, false) : null;
    }

    /** How many blocks from a torch (light 14) it is still too light for monsters: 13 in the overworld, 6 in the Nether. */
    private static int lights(Level level) {
        var d = level.dimensionType(); int limit = d.monsterSpawnBlockLightLimit(), most = d.monsterSpawnLightTest().maxInclusive();
        return 14 - ((limit < 15 ? Math.min(limit, most) : most) + 1);
    }

    private static boolean good(Level level, BlockPos pos) { return dark(level, pos) && free(level, pos) && MobLight.spot(level, pos) && MobLight.monstersHere(level, pos); }

    /** Looks through the dark around this spot. Null if a torch with the full spacing can go somewhere that also lights this spot; otherwise the best of the spots for one now: the one deepest in the dark. */
    private static BlockPos pocket(Level level, BlockPos from, List<BlockPos> spots, int gap, int steps) {
        Long2IntOpenHashMap way = new Long2IntOpenHashMap(), deep = new Long2IntOpenHashMap(); way.defaultReturnValue(-1); deep.defaultReturnValue(0);
        LongArrayFIFOQueue edge = new LongArrayFIFOQueue(), in = new LongArrayFIFOQueue();
        BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
        way.put(from.asLong(), 0); edge.enqueue(from.asLong());
        while (!edge.isEmpty()) {
            long at = edge.dequeueLong(); int n = way.get(at); boolean lit = false;
            for (Direction d : Direction.values()) {
                long to = BlockPos.offset(at, d);
                if (way.containsKey(to)) continue;
                next.set(to);
                if (level.getBlockState(next).isSolidRender()) continue;
                if (!dark(level, next)) { lit = true; continue; }
                if (n < steps + gap && way.size() < MOST) { way.put(to, n + 1); edge.enqueue(to); }
            }
            if (lit) { deep.put(at, 1); in.enqueue(at); }
        }
        while (!in.isEmpty()) {
            long at = in.dequeueLong(); int n = deep.get(at);
            for (Direction d : Direction.values()) { long to = BlockPos.offset(at, d); if (way.containsKey(to) && !deep.containsKey(to)) { deep.put(to, n + 1); in.enqueue(to); } }
        }
        BlockPos found = null; int near = steps + 1;
        for (var e : way.long2IntEntrySet()) {
            int n = e.getIntValue(), depth = deep.get(e.getLongKey());
            if (n >= near || depth > 0 && depth < gap) continue;   // depth 0: no light anywhere
            BlockPos pos = BlockPos.of(e.getLongKey());
            if (good(level, pos)) { found = pos; near = n; }
        }
        if (found != null) { ahead = found; aheadFrom = from; aheadSteps = near; return null; }
        BlockPos best = from;
        for (BlockPos b : spots) if (deep.get(b.asLong()) > deep.get(best.asLong())) best = b;
        return best;
    }

    private static boolean dark(Level level, BlockPos pos) { return MobLight.danger(level, pos) >= (Settings.TORCH_WHERE.get() == Settings.Where.NOW ? MobLight.NOW : MobLight.NIGHT); }

    /** Are there at least this many dark blocks, this one included, on the shortest way that light could take from here to a lit block? */
    private static boolean farFromLight(Level level, BlockPos from, int blocks) {
        Set<BlockPos> seen = new HashSet<>(); ArrayDeque<BlockPos> edge = new ArrayDeque<>(); seen.add(from); edge.add(from);
        for (int step = 1; step < blocks && !edge.isEmpty(); step++) for (int n = edge.size(); n > 0; n--) {
            BlockPos at = edge.poll();
            for (Direction d : Direction.values()) {
                BlockPos next = at.relative(d);
                if (!seen.add(next) || level.getBlockState(next).isSolidRender()) continue;
                if (!dark(level, next)) return false;
                edge.add(next);
            }
        }
        return true;
    }

    /** Empty air above plain ground: nothing that a click would open, play or change. */
    private static boolean free(Level level, BlockPos pos) {
        if (!level.getBlockState(pos).isAir()) return false;
        BlockPos below = pos.below();
        BlockState g = level.getBlockState(below);
        Block b = g.getBlock();
        return !g.isAir() && !g.hasBlockEntity() && g.getMenuProvider(level, below) == null && !g.isSignalSource()
                && !(b instanceof NoteBlock) && !(b instanceof FarmlandBlock) && !(b instanceof BedBlock) && !(b instanceof DoorBlock) && !(b instanceof TrapDoorBlock)
                && !(b instanceof CakeBlock) && !(b instanceof ComposterBlock) && !(b instanceof RespawnAnchorBlock) && Block.canSupportCenter(level, below, Direction.UP);
    }
}
