package acecraft.client;

import java.nio.file.*;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.Arrays;
import java.util.concurrent.*;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.*;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * A progress bar while joining. Iris builds every shader of the world in one go (15 to 25 seconds) while the game takes in
 * the server's first message, so no picture is drawn and it looks frozen. The mixins hand the slow part, rewriting a shader's
 * text, to away(): another thread does it, one shader at a time, while this one draws 60 pictures a second, outside the
 * normal frame, as the game itself does with setScreenAndShow. Between shaders, step() draws one if it is time.
 * After that JEI makes its item lists (2 to 5 seconds), shown the same way.
 */
public final class ShaderWait {
    private static final long GAP = 16_000_000L, FIRST = 300_000_000L;
    private static boolean building, drawing, broken, joining; private static long gap = GAP, last, started, stepAt, waiting; private static double slide; private static float shown, seen, waitAt; private static String text;
    /** When each step began, in ms, this time and the last time; the last number is the end. */
    private static final IntArrayList NOW = new IntArrayList(); private static int[] before = {};

    static void register() { 
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ScreenEvent.Render.Pre.class, ShaderWait::draw);
        NeoForge.EVENT_BUS.addListener(ScreenEvent.Opening.class, e -> { if (!ready && (e.getNewScreen() instanceof TitleScreen || e.getNewScreen() instanceof ConnectScreen)) { ready = true; HELPER.execute(ShaderWait::ready); } });
    }

    private static boolean ready;
    /** At the main menu: Java reads the big parts of Iris the first time they are used, half a second that would stop the picture later. */
    private static void ready() {
        if (!net.neoforged.fml.ModList.get().isLoaded("iris")) return;
        ShaderStore.open();
        for (String c : new String[] { "pipeline.transform.TransformPatcher", "pipeline.transform.vulkan.VulkanShaderPatcher", "pipeline.transform.WorldShaderTransformer", "pipeline.transform.LayoutTransformer", "parsing.IrisFunctions" })
            try { Class.forName("net.irisshaders.iris." + c, true, ShaderWait.class.getClassLoader()); } catch (ClassNotFoundException e) { /* another version of Iris */ }
    }

    private static float speed = 1;
    /** How far the background moves, in ticks. It rests while the game cannot draw evenly: before the shaders and after them. */
    public static float pan(float ticks) {
        Screen s = Minecraft.getInstance().gui.screen();
        if (!(s instanceof LevelLoadingScreen) && !building && !(s instanceof ConnectScreen)) { speed = 1; return ticks; }
        ticks = Math.min(ticks, 1);
        float want = building && System.nanoTime() - started > 1_000_000_000L && shown < 0.95f ? 1 : 0, most = ticks * 0.06f;
        speed += Math.clamp(want - speed, -most, most);
        return ticks * speed;
    }

    /** In the middle of one of the pictures made here? */
    static boolean drawing() { return drawing; }

    private static Path file() { return FMLPaths.GAMEDIR.get().resolve(joining ? "config/acecraft-loading-join.txt" : "config/acecraft-loading-portal.txt"); }

    public static void begin() {
        building = true; joining = Minecraft.getInstance().level == null; shown = seen = 0; stepAt = started = System.nanoTime(); waiting = 0; last = started + (joining ? 0 : FIRST) - GAP; text = "acecraft_client.wait.shaders"; NOW.clear();
        try { before = Arrays.stream(Files.readString(file()).trim().split(" ")).mapToInt(Integer::parseInt).toArray(); } catch (Exception e) { before = new int[0]; /* the first time: a guess */ }
    }

    public static void end() {
        if (!building) return;
        building = false;
        System.out.println("[Acecraft] Shaders ready in " + ms(System.nanoTime() - started) + " ms (" + ShaderStore.counts() + ")");
        if (Minecraft.getInstance().gui.screen() instanceof Note) Minecraft.getInstance().gui.setScreen(null);
        if (NOW.size() < 20) return;
        NOW.add(ms(System.nanoTime() - started));   // so that the next bar runs evenly
        try { Files.writeString(file(), Arrays.stream(NOW.toIntArray()).mapToObj(Integer::toString).collect(java.util.stream.Collectors.joining(" "))); } catch (Exception e) { /* only a worse guess */ }
    }

    private static int ms(long nanos) { return (int) (nanos / 1_000_000); }

    /** One more shader is about to be worked on. */
    public static void step() {
        if (!building || drawing || !Minecraft.getInstance().isSameThread()) return;
        stepAt = System.nanoTime(); NOW.add(ms(stepAt - started)); frame();
    }

    /** How far it is: how long everything up to here took the last time, out of the whole time. Between two steps it goes on, up to where the next one began. */
    private static float far() {
        int k = NOW.size() - 1, n = before.length; double in = (System.nanoTime() - (waiting == 0 ? stepAt : waiting)) / 1e6;
        boolean known = n >= 20 && before[n - 1] > 0;
        if (waiting != 0) {   // slower than last time: it slows down but never stops
            double part = in / (known ? Math.max(100, before[n - 1] - before[n - 2]) : 4000);
            return waitAt + (1 - waitAt) * (float) (part < 0.8 ? part : 1 - 0.2 * Math.exp((0.8 - part) * 5));
        }
        if (k < 0) return 0;
        if (!known) return k / (k + 200f);
        double from = before[Math.min(k, n - 2)], to = before[Math.min(k + 1, n - 1)];
        return (float) (Math.min(from + in, to) / before[n - 1]);
    }

    private static final ExecutorService HELPER = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "Acecraft shader helper"); t.setDaemon(true); return t; });

    /** Does this work on the helper thread and draws until it is done. Iris keeps notes that are not made for two threads: there is one helper, and this thread does nothing else for Iris meanwhile. */
    public static <T> T away(Supplier<T> work) {
        if (!building || broken || drawing || !Minecraft.getInstance().isSameThread()) return work.get();
        Future<T> f = HELPER.submit(work::get);
        while (true) {
            try { return f.get(Math.max(100_000L, last + gap - System.nanoTime()), TimeUnit.NANOSECONDS); }
            catch (TimeoutException e) { frame(); }
            catch (ExecutionException e) { return work.get(); }   // once more, right here: a real mistake in a shader then shows up the way Iris expects
            catch (InterruptedException e) { Thread.currentThread().interrupt(); try { while (!f.isDone()) Thread.onSpinWait(); return f.resultNow(); } catch (IllegalStateException x) { return work.get(); } }
        }
    }

    /** Iris waits here until the graphics card's side of all shaders is done. */
    public static void waitFor(CompletableFuture<?> all) {
        if (!building || drawing || broken || !Minecraft.getInstance().isSameThread()) return;
        if (waiting == 0) { waiting = System.nanoTime(); waitAt = shown; }
        while (!all.isDone()) {
            frame();
            try { all.get(Math.max(100_000L, last + gap - System.nanoTime()), TimeUnit.NANOSECONDS); } catch (TimeoutException e) { /* go on */ } catch (Exception e) { return; /* Iris reports it */ }
        }
    }

    /** JEI is about to ask the next mod for its items. */
    public static void lists() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || building || drawing || System.nanoTime() - last < gap || !mc.isSameThread() || !(mc.gui.screen() instanceof LevelLoadingScreen)) return;
        text = "acecraft_client.wait.lists"; shown = -1; frame();
    }

    private static void frame() {
        long now = System.nanoTime();
        Minecraft mc = Minecraft.getInstance();
        if (broken || now - last < gap || mc.windowSurface().isAcquired()) return;   // acquired: in the middle of a normal picture
        if (building && shown >= 0) shown = Math.max(shown, Math.min(1, far()));
        slide += Math.min(now - last, 50_000_000L) / 1e9; drawing = true; last = now;
        try {
            if (mc.gui.screen() == null) mc.gui.setScreen(new Note());   // through a portal: the game shows its own screen after this
            listen(mc); mc.renderFrame(false);
        } catch (RuntimeException | Error t) {
            broken = true;
            if (mc.windowSurface().isAcquired()) throw t;   // a half-drawn picture: the game could never draw again, a crash report is better
            System.out.println("[Acecraft] No progress bar while the shaders load: " + t);
        }
        finally { drawing = false; }
        long took = System.nanoTime() - now; gap = took < 8_000_000L ? GAP : Math.min(GAP + 3 * took, 250_000_000L);   // where a picture has to wait for the screen, fewer of them: loading comes first
    }

    private static void draw(ScreenEvent.Render.Pre e) {
        if (!drawing) return;
        e.setCanceled(true);
        Minecraft mc = Minecraft.getInstance(); GuiGraphicsExtractor g = e.getGuiGraphics(); Screen s = e.getScreen();
        if (Places.background(s, g)) { Places.info(g, s); bar(g, mc, s.width / 2, s.height - 72); return; }
        if (mc.level != null && !(s instanceof LevelLoadingScreen)) mc.gameRenderer.panorama().extractRenderState(g, s.width, s.height);   // the game leaves it out once there is a world
        s.extractBackground(g);
        Places.info(g, s); bar(g, mc, s.width / 2, s.height / 2);
    }

    private static void bar(GuiGraphicsExtractor g, Minecraft mc, int x, int y) {
        int w = 200;
        g.centeredText(mc.font, Component.translatable(text), x, y - 20, -1);
        g.fill(x - w / 2 - 1, y - 1, x + w / 2 + 1, y + 7, 0xFFFFFFFF); g.fill(x - w / 2, y, x + w / 2, y + 6, 0xFF000000);
        if (shown >= 0) {
            seen += (shown - seen) * 0.12f;   // glides instead of jumping
            g.fill(x - w / 2, y, x - w / 2 + Math.round(w * seen), y + 6, 0xFF55C23A);
            g.centeredText(mc.font, Component.literal(Math.min(99, Math.round(100 * seen)) + "%"), x, y + 14, -1);
        } else {   // how long is not known: a block that goes back and forth
            double t = slide % 2; int at = (int) ((w - 50) * (t < 1 ? t : 2 - t));
            g.fill(x - w / 2 + at, y, x - w / 2 + at + 50, y + 6, 0xFF55C23A);
        }
    }

    static final class Note extends Screen {
        Note() { super(Component.empty()); }
        @Override public boolean shouldCloseOnEsc() { return false; }
    }

    /**
     * Windows calls a window "not responding" when it has not looked at its messages for 5 seconds. This collects them, and takes out the mouse
     * presses: for the like button, and because the game must not get them later, in the world. Everything else waits for the game.
     */
    private static void listen(Minecraft mc) {
        SDLEvents.SDL_PumpEvents();
        var win = mc.getWindow();
        try (var all = SDL_Event.calloc(8)) {
            int n = SDLEvents.SDL_PeepEvents(all, SDLEvents.SDL_GETEVENT, SDLEvents.SDL_EVENT_MOUSE_BUTTON_DOWN, SDLEvents.SDL_EVENT_MOUSE_BUTTON_DOWN);
            for (int i = 0; i < n; i++) {
                var b = all.get(i).button();
                if (b.button() == 1) Places.click(b.x() * (double) win.getGuiScaledWidth() / Math.max(1, win.getScreenWidth()), b.y() * (double) win.getGuiScaledHeight() / Math.max(1, win.getScreenHeight()));
            }
        }
    }
}
