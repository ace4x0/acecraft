package acecraft.client;

import java.nio.file.*;
import java.util.concurrent.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.*;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * A progress bar while joining. Iris builds every shader of the world in one go (15 to 25 seconds) while the game takes in
 * the server's first message, so no picture is drawn and it looks frozen. The mixins call step() between shaders; that
 * draws one picture every 0.1 s, outside the normal frame, as the game itself does with setScreenAndShow.
 * After that JEI makes its item lists (2 to 5 seconds), shown the same way.
 */
public final class ShaderWait {
    private static final long GAP = 100_000_000L, FIRST = 300_000_000L;
    private static final Path FILE = FMLPaths.GAMEDIR.get().resolve("config/acecraft-shader-steps.txt");
    private static boolean building, drawing, broken, joining; private static long last, started, waiting; private static int steps, usual = 250; private static long making = 12_000, finishing = 9_000; private static float shown; private static String text;

    static void register() { NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ScreenEvent.Render.Pre.class, ShaderWait::draw); }

    public static void begin() {
        building = true; joining = Minecraft.getInstance().level == null; steps = 0; shown = 0; started = System.nanoTime(); waiting = 0; last = started + FIRST - GAP; text = "acecraft_client.wait.shaders";
        try {
            String[] w = Files.readString(FILE).trim().split(" ");
            usual = Math.max(20, Integer.parseInt(w[0])); making = Math.max(100, Long.parseLong(w[1])); finishing = Math.max(100, Long.parseLong(w[2]));
        } catch (Exception e) { /* the first time: a guess */ }
    }

    public static void end() {
        if (!building) return;
        building = false;
        if (Minecraft.getInstance().gui.screen() instanceof Note) Minecraft.getInstance().gui.setScreen(null);
        // how many there were and how long both halves took, so that the next bar is right
        long now = System.nanoTime(), half = waiting == 0 ? now : waiting;
        if (steps >= 20 && joining) try { Files.writeString(FILE, steps + " " + (half - started) / 1_000_000 + " " + (now - half) / 1_000_000 + "\n"); } catch (Exception e) { /* only a worse guess */ }
    }

    /** One more shader is about to be worked on. */
    public static void step() {
        if (!building || drawing || !Minecraft.getInstance().isSameThread()) return;
        steps++; shown = Math.max(shown, share() * Math.min(1, steps / (float) usual)); frame();
    }

    /** The first half's part of the bar, by the time it took the last time. */
    private static float share() { return making / (float) (making + finishing); }

    /** Iris waits here until the graphics card's side of all shaders is done. */
    public static void waitFor(CompletableFuture<?> all) {
        if (!building || drawing || broken || !Minecraft.getInstance().isSameThread()) return;
        if (waiting == 0) waiting = System.nanoTime();
        while (!all.isDone()) {
            double part = (System.nanoTime() - waiting) / 1e6 / finishing;
            part = part < 0.8 ? part : 1 - 0.2 * Math.exp((0.8 - part) * 5);   // slower than last time: it slows down but never stops
            shown = Math.max(shown, share() + (1 - share()) * (float) part); frame();
            try { all.get(20, TimeUnit.MILLISECONDS); } catch (TimeoutException e) { /* go on */ } catch (Exception e) { return; /* Iris reports it */ }
        }
    }

    /** JEI is about to ask the next mod for its items. */
    public static void lists() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || building || drawing || !mc.isSameThread() || !(mc.gui.screen() instanceof LevelLoadingScreen)) return;
        text = "acecraft_client.wait.lists"; shown = -1; frame();
    }

    private static void frame() {
        long now = System.nanoTime();
        if (broken || now - last < GAP) return;
        Minecraft mc = Minecraft.getInstance(); drawing = true;
        try {
            if (mc.gui.screen() == null) mc.gui.setScreen(new Note());   // through a portal: the game shows its own screen after this
            Alive.tell(); mc.renderFrame(false);
        } catch (RuntimeException | Error t) {
            broken = true;
            if (mc.windowSurface().isAcquired()) throw t;   // a half-drawn picture: the game could never draw again, a crash report is better
            System.out.println("[Acecraft] No progress bar while the shaders load: " + t);
        }
        finally { drawing = false; last = System.nanoTime(); }
    }

    private static void draw(ScreenEvent.Render.Pre e) {
        if (!drawing) return;
        e.setCanceled(true);
        Minecraft mc = Minecraft.getInstance(); GuiGraphicsExtractor g = e.getGuiGraphics(); Screen s = e.getScreen();
        if (mc.level != null && !(s instanceof LevelLoadingScreen)) mc.gameRenderer.panorama().extractRenderState(g, s.width, s.height);   // the game leaves it out once there is a world
        s.extractBackground(g);
        int x = s.width / 2, y = s.height / 2, w = 200;
        g.centeredText(mc.font, Component.translatable(text), x, y - 20, -1);
        g.fill(x - w / 2 - 1, y - 1, x + w / 2 + 1, y + 7, 0xFFFFFFFF); g.fill(x - w / 2, y, x + w / 2, y + 6, 0xFF000000);
        if (shown >= 0) {
            g.fill(x - w / 2, y, x - w / 2 + Math.round(w * shown), y + 6, 0xFF55C23A);
            g.centeredText(mc.font, Component.literal(Math.min(99, Math.round(100 * shown)) + "%"), x, y + 14, -1);
        } else {   // how long is not known: a block that goes back and forth
            double t = System.nanoTime() / 1e9 % 2; int at = (int) ((w - 50) * (t < 1 ? t : 2 - t));
            g.fill(x - w / 2 + at, y, x - w / 2 + at + 50, y + 6, 0xFF55C23A);
        }
    }

    private static final class Note extends Screen {
        Note() { super(Component.empty()); }
        @Override public boolean shouldCloseOnEsc() { return false; }
    }

    /** Windows calls a window "not responding" when it has not looked at its messages for 5 seconds. This only looks; clicks and keys stay for the game. */
    private static final class Alive {
        static void tell() {
            if (org.lwjgl.system.Platform.get() != org.lwjgl.system.Platform.WINDOWS) return;
            try (var m = org.lwjgl.system.windows.MSG.calloc()) { org.lwjgl.system.windows.User32.PeekMessage(m, 0, 0, 0, org.lwjgl.system.windows.User32.PM_NOREMOVE); }
        }
    }
}
