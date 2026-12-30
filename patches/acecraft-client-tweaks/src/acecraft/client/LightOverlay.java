package acecraft.client;

import java.util.ArrayList;
import java.util.List;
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
 * That is how it starts out; each player can change it (Settings).
 */
public final class LightOverlay {
    public enum Mode { OFF, CROSSES, NUMBERS }

    private static final int UP = 6, DOWN = 12, ROWS_PER_TICK = 4;   // a full look around takes 9 ticks, 17 at the greatest distance
    private static final double LIFT = 0.012;   // above the ground, so the two do not flicker

    private record Cell(int x, double y, int z, int danger, int light) { }
    private record Quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color) { }

    private static Mode mode = Mode.OFF;
    private static Level world;
    private static BlockPos middle = BlockPos.ZERO;
    private static int row, facing, reach = 16;
    private static List<Cell> finding = new ArrayList<>(), found = List.of();
    private static List<Quad> quads = List.of();

    public static Mode mode() { return mode; }
    public static int count() { return found.size(); }

    public static void next() {
        Settings.View view = Settings.VIEW.get();
        show(switch (mode) {
            case OFF -> view == Settings.View.NUMBERS ? Mode.NUMBERS : Mode.CROSSES;
            case CROSSES -> view == Settings.View.BOTH ? Mode.NUMBERS : Mode.OFF;
            case NUMBERS -> Mode.OFF;
        });
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (mode == Mode.OFF) { mc.player.sendOverlayMessage(Component.translatable("acecraft_client.message.off", Keys.SETTINGS.getTranslatedKeyMessage())); return; }
        var c = Component.translatable(mode == Mode.CROSSES ? "acecraft_client.message.crosses" : "acecraft_client.message.numbers").append(part(MobLight.NOW));
        if (shows(MobLight.NIGHT)) c.append(", ").append(part(MobLight.NIGHT));
        if (shows(MobLight.SAFE)) c.append(", ").append(part(MobLight.SAFE));
        if (mode == Mode.CROSSES && Settings.VIEW.get() == Settings.View.BOTH) c.append(Component.translatable("acecraft_client.message.again"));
        mc.player.sendOverlayMessage(c);
    }

    /** For example "red now", in that color. */
    private static Component part(int danger) {
        Settings.Paint paint = (danger == MobLight.NOW ? Settings.NOW_COLOR : danger == MobLight.NIGHT ? Settings.NIGHT_COLOR : Settings.SAFE_COLOR).get();
        String color = Component.translatable("acecraft_client.color." + paint.name().toLowerCase(java.util.Locale.ROOT)).getString().toLowerCase(java.util.Locale.ROOT);
        return Component.translatable("acecraft_client.message." + (danger == MobLight.NOW ? "now" : danger == MobLight.NIGHT ? "night" : "safe"), color).withColor(paint.rgb);
    }

    static void show(Mode m) { mode = m; restart(); Settings.showing(m); }

    /** Called for every change on the settings screen: show it at once. */
    static void settingsChanged() {
        Settings.View view = Settings.VIEW.get();
        if (mode == Mode.CROSSES && view == Settings.View.NUMBERS) show(Mode.NUMBERS);
        else if (mode == Mode.NUMBERS && view == Settings.View.CROSSES) show(Mode.CROSSES);
        else restart();
    }

    private static boolean shows(int danger) {
        if (danger == MobLight.NOW) return true;
        if (danger == MobLight.NIGHT) return Settings.NIGHT.get();
        return Settings.SAFE.get() == Settings.Safe.ALWAYS || Settings.SAFE.get() == Settings.Safe.NUMBERS && mode == Mode.NUMBERS;
    }

    private static int color(int danger) { return (danger == MobLight.NOW ? Settings.NOW_COLOR : danger == MobLight.NIGHT ? Settings.NIGHT_COLOR : Settings.SAFE_COLOR).get().rgb; }

    private static void restart() { row = 0; finding = new ArrayList<>(); found = List.of(); quads = List.of(); world = null; }

    static void tick(Minecraft mc) {
        if (mode == Mode.OFF) return;
        if (mc.level == null || mc.player == null) { restart(); return; }
        if (mc.level != world) { restart(); world = mc.level; }
        boolean redraw = false;
        if (row == 0) { middle = mc.player.blockPosition(); reach = Settings.REACH.get(); }
        for (int i = 0; i < ROWS_PER_TICK && row <= 2 * reach; i++) look(world, middle.getX() - reach + row++);
        if (row > 2 * reach) { found = finding; finding = new ArrayList<>(found.size() + 64); row = 0; redraw = true; }
        int now = mc.player.getDirection().get2DDataValue();
        if (now != facing) { facing = now; redraw |= mode == Mode.NUMBERS; }
        if (redraw) draw();
        if (!quads.isEmpty()) Gizmos.addGizmo(LightOverlay::emit);
    }

    private static void look(Level level, int x) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int z = middle.getZ() - reach; z <= middle.getZ() + reach; z++) for (int y = middle.getY() - DOWN; y <= middle.getY() + UP; y++) {
            p.set(x, y, z);
            if (!MobLight.spot(level, p)) continue;
            int danger = MobLight.danger(level, p);
            if (!shows(danger) || !MobLight.monstersHere(level, p)) continue;
            BlockState in = level.getBlockState(p);
            double top = in.getBlock() instanceof SnowLayerBlock || in.getBlock() instanceof CarpetBlock ? in.getShape(level, p).max(net.minecraft.core.Direction.Axis.Y) : 0;
            finding.add(new Cell(x, y + top + LIFT, z, danger, level.getBrightness(LightLayer.BLOCK, p)));
        }
    }

    // ---- drawing ----
    private static void draw() {
        List<Quad> q = new ArrayList<>(found.size() * 6);
        for (Cell c : found) {
            int color = color(c.danger);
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
        double size = Settings.SIZE.get() / 10.0, thick = Settings.LINES.get() / 10.0;
        half *= thick; longer *= thick;
        x1 = 0.5 + (x1 - 0.5) * size; z1 = 0.5 + (z1 - 0.5) * size; x2 = 0.5 + (x2 - 0.5) * size; z2 = 0.5 + (z2 - 0.5) * size;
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
