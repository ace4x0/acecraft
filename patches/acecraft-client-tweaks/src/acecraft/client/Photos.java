package acecraft.client;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.commands.Commands;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;

/**
 * The photos themselves, for the gallery (/photos, F10) and the Photo Frames: a small and a full version of each, fetched when something wants to show
 * it, kept in acecraft-places/all, and on the graphics card only while it is being looked at. Everything here runs on the game's own thread except reading.
 */
final class Photos {
    /** One version of one photo. */
    static final class Pic {
        final String id; final boolean full; final Identifier at; int w, h; boolean ready, gone, busy; long used, again; TextureResources texture;
        Pic(String id, boolean full) { this.id = id; this.full = full; at = Identifier.fromNamespaceAndPath("acecraft", "photo/" + id + (full ? "_full" : "")); }
        float shape() { return h / (float) w; }
    }
    private record Levels(NativeImage[] images) { void close() { for (NativeImage i : images) i.close(); } }

    private static final Path ALL = Places.DIR.resolve("all");
    private static final long MOST_BYTES = 300_000_000L, SECOND = 1_000_000_000L;
    private static final int MOST_SMALL = 90, MOST_FULL = 6, MAX_BYTES = 2_000_000;
    private static final ExecutorService WORK = Executors.newFixedThreadPool(3, r -> { Thread t = new Thread(r, "Acecraft photos"); t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY + 1); return t; });
    private static final Map<Identifier, Pic> pics = new HashMap<>();
    private static List<Places.Shot> list = List.of(); private static final Map<String, Places.Shot> byId = new HashMap<>();
    private static boolean sure, asking, failed, started; private static long asked, newest, ticks; private static final ArrayDeque<Runnable> bigOnes = new ArrayDeque<>();   // full photos read and waiting: one for each picture on the screen, so that nothing stutters

    static void register() {
        NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class, e -> e.getDispatcher().register(Commands.literal("photos").executes(c -> {
            Places.later(() -> Minecraft.getInstance().gui.setScreen(new PhotosScreen(null))); return 1; })));   // after the chat box has closed itself
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, e -> { Runnable r = bigOnes.poll(); if (r != null) r.run(); });
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> { if (++ticks % 20 == 0) tidy(); });
    }

    // ---- the list ----

    static List<Places.Shot> list() { start(); return list; }
    static Places.Shot shot(String id) { start(); return byId.get(id); }
    static boolean asking() { return asking; }
    static boolean failed() { return failed; }
    /** The newest photo; whoever asks keeps the list fresh, so that a new one shows up within two minutes. */
    static String newest() { newest = System.nanoTime(); start(); return list.isEmpty() ? "" : list.get(0).id; }
    /** Was it deleted from the page? Only when the page said so. */
    static boolean deleted(String id) { return sure && list.size() < 400 && !byId.containsKey(id); }

    private static void start() { if (started) return; started = true; Places.old(); ask(); }
    private static void ask() { if (asking) return; asking = true; asked = System.nanoTime(); Places.refresh(); }
    /** For opening the gallery. */
    static void look() { start(); if (System.nanoTime() - asked > 10 * SECOND) ask(); }
    static void list(List<Places.Shot> l, boolean fromPage) {
        if (!fromPage && sure) return;
        for (int i = 0; i < l.size(); i++) { Places.Shot was = byId.get(l.get(i).id); if (was != null) { Places.Shot n = l.get(i); if (!was.sending) { was.n = n.n; was.me = n.me; } was.title = n.title; was.by = n.by; l.set(i, was); } }   // the same objects, so a like being sent is not lost
        list = l; byId.clear(); for (Places.Shot s : l) byId.put(s.id, s);
        sure |= fromPage;
    }
    static void fresh() { asking = failed = false; }
    static void noList() { asking = false; failed = true; }

    // ---- the pictures ----

    /** The full one if it is wanted and there, else the small one; null while there is nothing to show yet. */
    static Pic best(String id, boolean full) {
        Pic small = get(id, false), big = full ? get(id, true) : pics.get(Identifier.fromNamespaceAndPath("acecraft", "photo/" + id + "_full"));
        if (big != null && big.ready) { big.used = System.nanoTime(); return big; }
        return small.ready ? small : null;
    }
    static boolean gone(String id) { Pic p = pics.get(Identifier.fromNamespaceAndPath("acecraft", "photo/" + id)); return deleted(id) || p != null && p.gone; }

    private static Pic get(String id, boolean full) {
        Pic p = pics.computeIfAbsent(Identifier.fromNamespaceAndPath("acecraft", "photo/" + id + (full ? "_full" : "")), k -> new Pic(id, full));
        p.used = System.nanoTime();
        if (!p.ready && !p.busy && !p.gone && p.used >= p.again) { p.busy = true; WORK.execute(() -> load(p)); }
        return p;
    }

    private static void load(Pic p) {
        Levels l = null; boolean gone = false;
        try {
            Path f = ALL.resolve(p.id + (p.full ? ".jpg" : "-s.jpg")); byte[] b;
            if (Files.exists(f)) { b = Files.readAllBytes(f); Files.setLastModifiedTime(f, FileTime.fromMillis(System.currentTimeMillis())); }
            else {
                var r = Places.ask("photo/" + f.getFileName(), null); b = r.body(); gone = r.statusCode() == 404;
                if (r.statusCode() != 200 || b.length > MAX_BYTES) throw new IllegalStateException("photo " + f.getFileName() + ": the page answered " + r.statusCode());
            }
            BufferedImage i = ImageIO.read(new ByteArrayInputStream(b));
            if (i == null || i.getWidth() > 4096 || i.getHeight() > 4096) { Files.deleteIfExists(f); throw new IllegalStateException("not a picture: " + f.getFileName()); }
            if (!Files.exists(f)) { Files.createDirectories(ALL); Path t = Files.createTempFile(ALL, "new", ".tmp"); Files.write(t, b); Files.move(t, f, StandardCopyOption.REPLACE_EXISTING); room(); }
            l = levels(i);
        } catch (Exception x) { Places.say(x); }
        Levels done = l; boolean no = gone; Places.later(() -> { if (p.full && done != null) bigOnes.add(() -> put(p, done, no)); else put(p, done, no); });
    }

    private static void put(Pic p, Levels l, boolean gone) {
        if (l == null) { p.busy = false; p.gone = gone; p.again = System.nanoTime() + 30 * SECOND; return; }
        p.busy = false; NativeImage[] m = l.images(); var device = RenderSystem.getDevice();
        var t = device.createTexture(() -> "Acecraft photo", 5, GpuFormat.RGBA8_UNORM, m[0].getWidth(), m[0].getHeight(), 1, m.length); var view = device.createTextureView(t);
        for (int i = 0; i < m.length; i++) m[i].writeToGpuTexture(device.createCommandEncoder(), t, i, 0, 0, 0);
        p.w = m[0].getWidth(); p.h = m[0].getHeight(); l.close();
        p.texture = new TextureResources(t, view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR, true));
        Minecraft.getInstance().getTextureManager().registerProvider(p.at, new ExternalTextureProvider(p.texture)); p.ready = true;
    }

    /** The picture and its smaller copies, each half the size: without them a photo far away glitters. */
    private static Levels levels(BufferedImage b) {
        List<NativeImage> l = new ArrayList<>();
        while (true) {
            int w = b.getWidth(), h = b.getHeight(); int[] row = new int[w]; NativeImage n = new NativeImage(w, h, false);
            for (int y = 0; y < h; y++) { b.getRGB(0, y, w, 1, row, 0, w); for (int x = 0; x < w; x++) n.setPixel(x, y, row[x] | 0xFF000000); }
            l.add(n);
            if (Math.min(w, h) < 32) return new Levels(l.toArray(NativeImage[]::new));
            BufferedImage s = new BufferedImage(w / 2, h / 2, BufferedImage.TYPE_INT_RGB); var g = s.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); g.drawImage(b, 0, 0, w / 2, h / 2, null); g.dispose(); b = s;
        }
    }

    private static void close(Pic p) { if (p.texture == null) return; Minecraft.getInstance().getTextureManager().release(p.at); p.texture.close(); p.texture = null; p.ready = false; }

    /** Once a second: photos nobody looked at for a while leave the graphics card. */
    private static void tidy() {
        long now = System.nanoTime();
        for (boolean full : new boolean[] { false, true }) {
            List<Pic> l = new ArrayList<>(pics.values().stream().filter(p -> p.full == full && p.ready).sorted(Comparator.comparingLong(p -> p.used)).toList());
            int over = l.size() - (full ? MOST_FULL : MOST_SMALL);
            for (Pic p : l) { long idle = now - p.used; if (idle > (full ? 10 : 60) * SECOND || over > 0 && idle > SECOND) { close(p); pics.remove(p.at); over--; } }
        }
        if (now - newest < 5 * SECOND && newest != 0 && now - asked > 120 * SECOND) ask();
    }

    /** The folder stays below its limit; what was not looked at for longest goes first. */
    private static synchronized void room() throws java.io.IOException {
        record F(Path p, long size, FileTime at) { }
        List<F> l = new ArrayList<>(); try (var d = Files.newDirectoryStream(ALL)) { for (Path f : d) try { l.add(new F(f, Files.size(f), Files.getLastModifiedTime(f))); } catch (NoSuchFileException x) { /* just renamed by another reader */ } }
        long all = l.stream().mapToLong(F::size).sum(); l.sort(Comparator.comparing(F::at));
        for (F f : l) { if (all <= MOST_BYTES) break; Files.deleteIfExists(f.p()); all -= f.size(); }
    }
}
