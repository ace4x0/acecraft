package acecraft.client;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

/**
 * The cool places from the server's web page behind the loading screen, with their name, who took them and a like button.
 * The server gives each player's game a pass for that while it connects (Places.java there), so even the first join has pictures: they are fetched
 * while the shaders are built. Later they are fetched at the main menu and kept in acecraft-places, so loading never waits for the internet. Pictures not seen here yet come first, newest to oldest.
 */
public final class Places {
    record Pass(String url, String ticket) implements CustomPacketPayload {
        static final Type<Pass> TYPE = new Type<>(Identifier.fromNamespaceAndPath("acecraft", "places_pass"));
        static final StreamCodec<FriendlyByteBuf, Pass> CODEC = StreamCodec.composite(ByteBufCodecs.STRING_UTF8, Pass::url, ByteBufCodecs.STRING_UTF8, Pass::ticket, Pass::new);
        @Override public Type<Pass> type() { return TYPE; }
    }
    static final class Shot { String id, title, by; int n; boolean me, sending; }
    private record Loaded(Shot shot, NativeImage image, int w, int h) { }

    static final Path DIR = FMLPaths.GAMEDIR.get().resolve("acecraft-places"), PASS = DIR.resolve("pass.json"), LIST = DIR.resolve("list.json"), SEEN = DIR.resolve("seen.txt");
    private static final int KEEP = 12, MAX_BYTES = 2_000_000;
    private static final long SHOW = 7_000_000_000L, FADE = 300_000_000L;
    static final Identifier HEART = Identifier.withDefaultNamespace("hud/heart/full"), NO_HEART = Identifier.withDefaultNamespace("hud/heart/container");
    private static final ExecutorService NET = thread("Acecraft pictures"), DISK = thread("Acecraft picture reader");
    private static ExecutorService thread(String name) { return Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, name); t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY + 1); return t; }); }

    // only touched by the game's own thread
    private static List<Shot> order = List.of(); private static int at; private static final Set<String> seen = new LinkedHashSet<>();
    private static final ArrayDeque<Loaded> ready = new ArrayDeque<>(); private static int reading, round;
    private static boolean on; private static Shot shot; private static TextureResources texture; private static int w, h; private static long since, drawn, asked; private static float zoom; private static String note = ""; private static long noteAt;
    private static int bx, by, bw; private static final int BH = 18;

    static void register(IEventBus bus) {
        bus.addListener(RegisterPayloadHandlersEvent.class, e -> e.registrar("1").optional().commonToClient(Pass.TYPE, Pass.CODEC));
        bus.addListener(RegisterClientPayloadHandlersEvent.class, e -> e.register(Pass.TYPE, HandlerThread.NETWORK, (p, c) -> NET.execute(() -> {
            if (safe(p.url()) == null) return;
            JsonObject o = new JsonObject(); o.addProperty("url", p.url()); o.addProperty("ticket", p.ticket());
            try { Files.createDirectories(DIR); Files.writeString(PASS, o.toString()); } catch (Exception x) { say(x); return; }
            fetch();
        })));
        NeoForge.EVENT_BUS.addListener(ScreenEvent.Opening.class, e -> {
            if (!(e.getNewScreen() instanceof TitleScreen) && !(e.getNewScreen() instanceof ConnectScreen)) return;
            if (order.isEmpty() && !showing()) DISK.execute(Places::readList);
            if (System.nanoTime() - asked > 60_000_000_000L || asked == 0) { asked = System.nanoTime(); NET.execute(Places::fetch); }
        });
        NeoForge.EVENT_BUS.addListener(ScreenEvent.Render.Post.class, e -> { if (!ShaderWait.drawing() && wants(e.getScreen()) && (!(e.getScreen() instanceof ConnectScreen) || e.getScreen().height >= 300)) info(e.getGuiGraphics(), e.getScreen()); });
        NeoForge.EVENT_BUS.addListener(ScreenEvent.MouseButtonPressed.Pre.class, e -> { if (e.getButton() == 0 && wants(e.getScreen()) && click(e.getMouseX(), e.getMouseY())) e.setCanceled(true); });
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, e -> { work(); if (on && System.nanoTime() - drawn > 1_000_000_000L) stop(); });
    }

    /** Work for the game's own thread. Not the game's list of tasks: it rests while the shaders are built, just when the next picture is needed. */
    private static final Queue<Runnable> TODO = new ConcurrentLinkedQueue<>();
    static void later(Runnable r) { TODO.add(r); }
    private static void work() { for (Runnable r; (r = TODO.poll()) != null; ) r.run(); }

    static void say(Throwable x) { System.out.println("[Acecraft pictures] " + x); }

    // ---- getting them ----

    private static URI safe(String url) {
        try { URI u = URI.create(url); return "https".equals(u.getScheme()) || "http".equals(u.getScheme()) && "127.0.0.1".equals(u.getHost()) ? u : null; } catch (IllegalArgumentException e) { return null; }
    }

    private static HttpClient http;
    private static synchronized HttpClient http() { if (http == null) http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NEVER).build(); return http; }   // one for all, so that only the first question waits for a connection
    static HttpResponse<byte[]> ask(String path, String body) throws Exception {
        JsonObject p = JsonParser.parseString(Files.readString(PASS)).getAsJsonObject(); String url = p.get("url").getAsString();
        if (safe(url) == null) throw new IllegalStateException("unsafe address");
        var q = HttpRequest.newBuilder(URI.create(url + "/api/game/" + path)).timeout(Duration.ofSeconds(20)).header("authorization", "Game " + p.get("ticket").getAsString());
        if (body != null) q.header("content-type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        return http().send(q.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    /** Only the list, for the gallery and the frames. */
    static void refresh() { NET.execute(() -> { try { if (list()) later(Photos::fresh); else later(Photos::noList); } catch (Exception x) { say(x); later(Photos::noList); } }); }

    private static boolean list() throws Exception {
        if (!Files.exists(PASS)) return false;
        var r = ask("places", null);
        if (r.statusCode() != 200) { say(new IllegalStateException("the page answered " + r.statusCode())); return false; }
        List<Shot> l; synchronized (LIST) { Files.write(LIST, r.body()); l = parse(); }
        later(() -> Photos.list(l, true)); return true;
    }

    /** The list from last time, until the page answers. */
    static void old() { DISK.execute(() -> { try { if (Files.exists(LIST)) { List<Shot> l; synchronized (LIST) { l = parse(); } later(() -> Photos.list(l, false)); } } catch (Exception x) { say(x); } }); }

    /** The list, then the pictures that come next. */
    private static void fetch() {
        try {
            if (!list()) return;
            List<Shot> next = sorted(parse(), readSeen()); Set<String> keep = next.stream().limit(KEEP).map(s -> s.id).collect(Collectors.toSet());
            int got = 0;
            for (Shot s : next.subList(0, Math.min(KEEP, next.size()))) {
                Path f = DIR.resolve(s.id + ".jpg"); if (Files.exists(f)) continue;
                var pic = ask("photo/" + s.id + ".jpg", null);
                if (pic.statusCode() != 200 || pic.body().length > MAX_BYTES) continue;
                Path t = DIR.resolve(s.id + ".tmp"); Files.write(t, pic.body()); Files.move(t, f, StandardCopyOption.REPLACE_EXISTING);
                if (++got <= 2) DISK.execute(Places::readList);   // the first join: show the newest ones already
            }
            try (var l = Files.newDirectoryStream(DIR, "*.jpg")) { for (Path f : l) if (!keep.contains(f.getFileName().toString().replace(".jpg", ""))) Files.deleteIfExists(f); }
            DISK.execute(Places::readList);
        } catch (Exception x) { say(x); }
    }

    private static Set<String> readSeen() { try { return Files.exists(SEEN) ? new LinkedHashSet<>(Files.readAllLines(SEEN)) : new LinkedHashSet<>(); } catch (Exception x) { return new LinkedHashSet<>(); } }

    private static List<Shot> parse() throws Exception {
        List<Shot> l = new ArrayList<>();
        for (JsonElement e : JsonParser.parseString(Files.readString(LIST)).getAsJsonObject().getAsJsonArray("places")) {
            JsonObject o = e.getAsJsonObject(); Shot s = new Shot(); s.id = o.get("id").getAsString(); s.title = o.get("title").getAsString(); s.by = o.get("by").getAsString(); s.n = o.get("n").getAsInt(); s.me = o.get("me").getAsBoolean();
            if (s.id.matches("[a-z0-9]{6,40}")) l.add(s);
        }
        return l;
    }

    /** Not seen yet first; both halves newest to oldest. */
    private static List<Shot> sorted(List<Shot> all, Set<String> seen) { List<Shot> l = new ArrayList<>(all); l.sort(Comparator.comparing(s -> seen.contains(s.id))); return l; }

    private static void readList() {
        try {
            if (!Files.exists(LIST)) return;
            Set<String> old = readSeen(); List<Shot> all = parse().stream().filter(s -> Files.exists(DIR.resolve(s.id + ".jpg"))).collect(Collectors.toList());
            if (all.stream().allMatch(s -> old.contains(s.id))) old.clear();   // seen them all: from the newest again
            List<Shot> l = sorted(all, old);
            later(() -> {
                if (showing()) {   // the first join: more pictures have come since the show began. The one on the screen goes last
                    if (l.size() <= order.size()) return;
                    l.removeIf(s -> s.id.equals(shot.id)); l.add(shot);
                } else { seen.clear(); seen.addAll(old); }
                order = l; at = 0; round++; while (!ready.isEmpty()) ready.poll().image().close(); fill();
            });
        } catch (Exception x) { say(x); }
    }

    /** Two pictures wait unpacked, so that the next one never holds up the drawing. */
    private static void fill() {
        while (!order.isEmpty() && ready.size() + reading < Math.min(2, order.size())) {
            Shot s = order.get(at++ % order.size()); int mine = round; reading++;
            CompletableFuture.supplyAsync(() -> unpack(s), DISK).whenComplete((p, x) -> later(() -> {
                reading--; if (x != null) { say(x); return; }
                if (mine != round) p.image().close(); else ready.add(p);
                fill();
            }));
        }
    }

    private static Loaded unpack(Shot s) {
        try {
            BufferedImage b = ImageIO.read(new ByteArrayInputStream(Files.readAllBytes(DIR.resolve(s.id + ".jpg"))));
            if (b == null || b.getWidth() > 4096 || b.getHeight() > 4096) throw new IllegalStateException("not a picture: " + s.id);
            int w = b.getWidth(), h = b.getHeight(); int[] row = new int[w]; NativeImage n = new NativeImage(w, h, false);
            for (int y = 0; y < h; y++) { b.getRGB(0, y, w, 1, row, 0, w); for (int x = 0; x < w; x++) n.setPixel(x, y, row[x] | 0xFF000000); }
            return new Loaded(s, n, w, h);
        } catch (java.io.IOException x) { throw new java.io.UncheckedIOException(x); }
    }

    // ---- showing them ----

    private static boolean wants(Screen s) { return s instanceof ConnectScreen || s instanceof ShaderWait.Note || on && s instanceof LevelLoadingScreen; }

    /** Is a picture behind this screen? */
    static boolean showing() { return on && texture != null; }

    /** Draws the picture instead of the screen's usual background. False if there is none. */
    public static boolean background(Screen s, GuiGraphicsExtractor g) {
        if (!wants(s)) return false;
        long now = System.nanoTime(); if (!on) { on = true; since = 0; }
        drawn = now; work();
        if ((texture == null || now - since > SHOW && !over()) && !ready.isEmpty()) next(now);
        if (texture == null) return false;
        zoom += ShaderWait.pan(Minecraft.getInstance().getDeltaTracker().getRealtimeDeltaTicks()) * 0.0005f;
        float want = s.width / (float) s.height, is = w / (float) h, u = Math.min(1, want / is) / zoom / 2, v = Math.min(1, is / want) / zoom / 2;
        g.blit(texture.textureView(), texture.sampler(), 0, 0, s.width, s.height, 0.5f - u, 0.5f + u, 0.5f - v, 0.5f + v);
        long age = now - since; float dark = Math.max(1 - age / (float) FADE, ready.isEmpty() || over() ? 0 : (age - SHOW + FADE) / (float) FADE);
        if (dark > 0) g.fill(0, 0, s.width, s.height, (int) (255 * Math.min(1, dark)) << 24);
        return true;
    }

    private static void next(long now) {
        Loaded p = ready.poll(); if (texture != null) texture.close();
        texture = TextureResources.from2dImage(() -> "Acecraft place", p.image(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)); p.image().close();
        shot = p.shot(); w = p.w(); h = p.h(); since = now; zoom = 1; note = ""; seen.add(shot.id); fill();
    }

    private static void stop() {
        on = false; bw = 0; if (texture != null) { texture.close(); texture = null; } if (shot == null) return;
        shot = null; List<String> ids = List.copyOf(seen);
        DISK.execute(() -> { try { Files.write(SEEN, ids); } catch (Exception x) { say(x); } });
    }

    /** The bottom of the screen: name, who took it, the like button, and the tip. */
    static void info(GuiGraphicsExtractor g, Screen s) {
        var font = Minecraft.getInstance().font;
        if (showing()) {
            g.fillGradient(0, s.height - 110, s.width, s.height, 0, 0xE0000000);
            String likes = shot.n == 0 ? "Like" : shot.n == 1 ? "1 like" : shot.n + " likes";
            bw = font.width(likes) + 25; bx = s.width - 10 - bw; by = s.height - 39;
            boolean hot = over();
            g.fill(bx - 1, by - 1, bx + bw + 1, by + BH + 1, hot ? 0xFFFFFFFF : 0xFF8A8A8A); g.fill(bx, by, bx + bw, by + BH, hot ? 0xFF4A4A4A : 0xFF262626);
            g.blitSprite(GuiPipeline.TEXTURED, NO_HEART, bx + 6, by + 5, 9, 9); if (shot.me) g.blitSprite(GuiPipeline.TEXTURED, HEART, bx + 6, by + 5, 9, 9);
            g.text(font, likes, bx + 19, by + 5, 0xFFFFFFFF);
            int room = bx - 20; String t = shot.title; if (font.width(t) > room) t = font.plainSubstrByWidth(t, room - font.width("...")) + "...";
            boolean bad = !note.isEmpty() && System.nanoTime() - noteAt < 4_000_000_000L;
            g.text(font, t, 10, s.height - 38, 0xFFFFFFFF); g.text(font, bad ? note : "by " + shot.by, 10, s.height - 27, bad ? 0xFFFF7070 : 0xFFC8C8C8);
        }
        g.centeredText(font, "Tip: type /snap to take a picture and add it to Cool Places.", s.width / 2, s.height - 12, 0xFFFFE27A);
    }

    // ---- likes ----

    /** Where the mouse is now, from Windows: the game does not notice the mouse while it loads. */
    private static boolean over() {
        var win = Minecraft.getInstance().getWindow(); float mx, my;
        try (var m = org.lwjgl.system.MemoryStack.stackPush()) { var px = m.mallocFloat(1); var py = m.mallocFloat(1); org.lwjgl.sdl.SDLMouse.SDL_GetMouseState(px, py); mx = px.get(0); my = py.get(0); }
        return inside((double) mx * win.getGuiScaledWidth() / Math.max(1, win.getScreenWidth()), (double) my * win.getGuiScaledHeight() / Math.max(1, win.getScreenHeight()));
    }
    private static boolean inside(double x, double y) { return bw > 0 && x >= bx - 1 && x <= bx + bw && y >= by - 1 && y <= by + BH; }

    /** True if that was the like button. */
    static boolean click(double x, double y) {
        if (!showing() || !inside(x, y)) return false;
        note = ""; like(shot, () -> { note = "Your like could not be saved. Try again."; noteAt = System.nanoTime(); });
        return true;
    }

    /** Shows at once, and is taken back if the page does not get it. */
    static void like(Shot s, Runnable failed) {
        if (s.sending) return;
        s.sending = true; s.me = !s.me; s.n += s.me ? 1 : -1; boolean want = s.me;
        JsonObject o = new JsonObject(); o.addProperty("id", s.id); o.addProperty("on", want);
        CompletableFuture.supplyAsync(() -> {
            try { var r = ask("like", o.toString()); return r.statusCode() == 200 ? JsonParser.parseString(new String(r.body(), java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject() : null; } catch (Exception e) { say(e); return null; }
        }, NET).thenAccept(r -> later(() -> {
            s.sending = false;
            if (r != null) { s.n = r.get("n").getAsInt(); s.me = r.get("me").getAsBoolean(); return; }
            s.me = !want; s.n += want ? -1 : 1; failed.run();
        }));
    }
}
