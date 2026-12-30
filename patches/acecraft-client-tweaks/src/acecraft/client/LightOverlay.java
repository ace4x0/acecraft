package acecraft.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoPrimitives;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Shows on the ground where monsters can spawn. One key: X's, then light numbers, then off.
 * Red: they can spawn now. Yellow: only at night. Green (numbers only): lit well enough.
 */
public final class LightOverlay {
    public enum Mode { OFF, CROSSES, NUMBERS }

    private static final int REACH = 16, UP = 6, DOWN = 12, ROWS_PER_TICK = 4;   // a full look around takes 9 ticks
    private static final int RED = 0xFFFF2A2A, YELLOW = 0xFFFFD21F, GREEN = 0xFF3FD45A;
    private static final double LIFT = 0.012;   // above the ground, so the two do not flicker

    private record Cell(int x, double y, int z, int danger, int light) { }
    private record Quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color) { }

    private static Mode mode = Mode.OFF;
    private static Level world;
    private static BlockPos middle = BlockPos.ZERO;
    private static int row, facing;
    private static List<Cell> finding = new ArrayList<>(), found = List.of();
    private static List<Quad> quads = List.of();

    public static Mode mode() { return mode; }
    public static int count() { return found.size(); }

    public static void next() {
        mode = Mode.values()[(mode.ordinal() + 1) % 3];
        restart();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Component c = switch (mode) {
            case OFF -> Component.literal("Mob spawn spots: off");
            case CROSSES -> Component.literal("Mob spawn spots: ").append(Component.literal("red now").withColor(RED)).append(", ").append(Component.literal("yellow at night").withColor(YELLOW)).append(". Press again for numbers");
            case NUMBERS -> Component.literal("Light numbers: ").append(Component.literal("red now").withColor(RED)).append(", ").append(Component.literal("yellow at night").withColor(YELLOW)).append(", ").append(Component.literal("green safe").withColor(GREEN));
        };
        mc.player.sendOverlayMessage(c);
    }

    private static void restart() { row = 0; finding = new ArrayList<>(); found = List.of(); quads = List.of(); world = null; }

    static void tick(Minecraft mc) {
        if (mode == Mode.OFF) return;
        if (mc.level == null || mc.player == null) { restart(); return; }
        if (mc.level != world) { restart(); world = mc.level; }
        boolean redraw = false;
        if (row == 0) middle = mc.player.blockPosition();
        for (int i = 0; i < ROWS_PER_TICK && row <= 2 * REACH; i++) look(world, middle.getX() - REACH + row++);
        if (row > 2 * REACH) { found = finding; finding = new ArrayList<>(found.size() + 64); row = 0; redraw = true; }
        int now = mc.player.getDirection().get2DDataValue();
        if (now != facing) { facing = now; redraw |= mode == Mode.NUMBERS; }
        if (redraw) draw();
        if (!quads.isEmpty()) Gizmos.addGizmo(LightOverlay::emit);
    }

    private static void look(Level level, int x) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int z = middle.getZ() - REACH; z <= middle.getZ() + REACH; z++) for (int y = middle.getY() - DOWN; y <= middle.getY() + UP; y++) {
            p.set(x, y, z);
            if (!MobLight.spot(level, p)) continue;
            int danger = MobLight.danger(level, p);
            if (danger == MobLight.SAFE && mode == Mode.CROSSES || !MobLight.monstersHere(level, p)) continue;
            BlockState in = level.getBlockState(p);
            double top = in.getBlock() instanceof SnowLayerBlock || in.getBlock() instanceof CarpetBlock ? in.getShape(level, p).max(net.minecraft.core.Direction.Axis.Y) : 0;
            finding.add(new Cell(x, y + top + LIFT, z, danger, level.getBrightness(LightLayer.BLOCK, p)));
        }
    }

    // ---- drawing ----
    private static void draw() {
        List<Quad> q = new ArrayList<>(found.size() * 6);
        for (Cell c : found) {
            int color = c.danger == MobLight.NOW ? RED : c.danger == MobLight.NIGHT ? YELLOW : GREEN;
            if (mode == Mode.CROSSES) { bar(q, c, 0.2, 0.2, 0.8, 0.8, 0.045, 0, color); bar(q, c, 0.8, 0.2, 0.2, 0.8, 0.045, 0, color); }
            else if (c.light < 10) digit(q, c, c.light, 0.5, color);
            else { digit(q, c, c.light / 10, 0.3, color); digit(q, c, c.light % 10, 0.7, color); }
        }
        quads = q;
    }

    /** The seven lines of a digit as on a pocket calculator: top, upper left, upper right, middle, lower left, lower right, bottom. */
    private static final int[] DIGITS = { 0b1110111, 0b0010010, 0b1011101, 0b1011011, 0b0111010, 0b1101011, 0b1101111, 0b1010010, 0b1111111, 0b1111011 };

    private static void digit(List<Quad> q, Cell c, int n, double at, int color) {
        double l = at - 0.13, r = at + 0.13, t = 0.24, m = 0.5, b = 0.76;
        double[][] lines = { { l, t, r, t }, { l, t, l, m }, { r, t, r, m }, { l, m, r, m }, { l, m, l, b }, { r, m, r, b }, { l, b, r, b } };
        for (int i = 0; i < 7; i++) if ((DIGITS[n] >> (6 - i) & 1) != 0) bar(q, c, lines[i][0], lines[i][1], lines[i][2], lines[i][3], 0.035, 0.035, color);
    }

    /** A flat bar on the ground. Coordinates are 0 to 1 within the block as the player sees it: x to the right, z towards the player. */
    private static void bar(List<Quad> q, Cell c, double x1, double z1, double x2, double z2, double half, double longer, int color) {
        double dx = x2 - x1, dz = z2 - z1, len = Math.sqrt(dx * dx + dz * dz); dx /= len; dz /= len;
        x1 -= dx * longer; z1 -= dz * longer; x2 += dx * longer; z2 += dz * longer;
        double sx = -dz * half, sz = dx * half;
        q.add(new Quad(at(c, x1 + sx, z1 + sz), at(c, x2 + sx, z2 + sz), at(c, x2 - sx, z2 - sz), at(c, x1 - sx, z1 - sz), color));
    }

    /** Turned so digits can be read from where the player is looking (0 south, 1 west, 2 north, 3 east). */
    private static Vec3 at(Cell c, double x, double z) {
        return switch (mode == Mode.NUMBERS ? facing : 2) {
            case 0 -> new Vec3(c.x + 1 - x, c.y, c.z + 1 - z);
            case 1 -> new Vec3(c.x + z, c.y, c.z + 1 - x);
            case 3 -> new Vec3(c.x + 1 - z, c.y, c.z + x);
            default -> new Vec3(c.x + x, c.y, c.z + z);
        };
    }

    private static void emit(GizmoPrimitives to, float alpha) {
        var cam = Minecraft.getInstance().gameRenderer.mainCamera();
        Vec3 eye = cam.position();
        double yaw = Math.toRadians(cam.yRot()), pitch = Math.toRadians(cam.xRot());
        double lx = -Math.sin(yaw) * Math.cos(pitch), ly = -Math.sin(pitch), lz = Math.cos(yaw) * Math.cos(pitch);
        for (Quad k : quads) {   // what is behind the player is left out
            if ((k.a.x - eye.x) * lx + (k.a.y - eye.y) * ly + (k.a.z - eye.z) * lz > -1) to.addQuad(k.a, k.b, k.c, k.d, k.color);
        }
    }
}
