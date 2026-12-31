package acecraft.client;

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
    private static final int REACH = 4, PAUSE = 8, FORGET = 100, SETTLE = 10, AGAIN = 10, LOOKS = 8;   // ticks: wait for the light after a torch; try a refused spot again; stay dark this long first; measure a spot again. Spots measured at a time
    private static boolean on, told;
    private static int wait;
    private static long time;
    private static final Map<BlockPos, Long> TRIED = new HashMap<>(), NEAR = new HashMap<>();   // refused; too close to light
    private static Map<BlockPos, Long> dark = new HashMap<>();   // since when each spot around the player is dark

    public static boolean on() { return on; }

    public static void toggle() {
        on = !on; told = false; wait = 0; TRIED.clear(); NEAR.clear(); dark.clear();
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null) p.sendOverlayMessage(Component.literal(on ? "Auto torch: on. It uses the torches in your " + (Settings.TORCH_FROM.get() == Settings.From.HELD ? "hand" : "hotbar") : "Auto torch: off").withColor(on ? 0xFFD21F : 0xFFFFFF));
    }

    static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) { on = Settings.TORCH_START.get(); told = false; return; }   // not in a world
        time++;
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

    private static BlockHitResult best(Level level, LocalPlayer p) {
        BlockPos feet = p.blockPosition();
        Vec3 eye = p.getEyePosition();
        double reach = Math.min(p.blockInteractionRange(), 4.5) - 0.2, most = reach * reach;
        Map<BlockPos, Long> now = new HashMap<>(); List<BlockPos> ready = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-REACH, -3, -REACH), feet.offset(REACH, 2, REACH))) {
            Vec3 top = new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            if (eye.distanceToSqr(top) >= most || !free(level, pos) || !MobLight.spot(level, pos) || !dark(level, pos) || !MobLight.monstersHere(level, pos) || TRIED.containsKey(pos)) continue;
            // a hole that was just dug has light 0 until the light around it flows in
            BlockPos here = pos.immutable(); long since = dark.getOrDefault(here, time); now.put(here, since);
            if (time - since >= SETTLE && !NEAR.containsKey(here)) ready.add(here);
        }
        dark = now;
        ready.sort(Comparator.comparingDouble(b -> eye.distanceToSqr(b.getX() + 0.5, b.getY(), b.getZ() + 0.5)));
        int looks = 0;
        for (BlockPos pos : ready) {
            Vec3 top = new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            BlockPos ground = pos.below();
            BlockHitResult seen = level.clip(new ClipContext(eye, top.subtract(0, 0.01, 0), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
            if (seen.getType() != HitResult.Type.BLOCK || !seen.getBlockPos().equals(ground) || seen.getDirection() != Direction.UP) continue;
            if (looks++ >= LOOKS) return null;   // the others next time
            if (farFromLight(level, pos, Settings.TORCH_GAP.get())) return new BlockHitResult(seen.getLocation(), Direction.UP, ground, false);
            NEAR.put(pos, time);
        }
        return null;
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
