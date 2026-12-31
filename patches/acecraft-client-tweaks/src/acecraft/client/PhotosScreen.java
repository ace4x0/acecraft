package acecraft.client;

import java.util.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.decoration.ItemFrame;

/** All cool places as pictures, newest first. Click one to see it big. For a Photo Frame: click the one it should show, and set its size. */
final class PhotosScreen extends Screen {
    private static final int TOP = 32, GAP = 8, LINE = 24;
    private final ItemFrame frame;   // null: just looking
    private String chosen = ""; private int size = 1; private boolean changed;
    private String big; private double scroll; private String note = ""; private long noteAt;
    private Button like, before, after, smaller, larger;
    private int cols, tw, th;

    PhotosScreen(ItemFrame frame) {
        super(Component.literal(frame == null ? "Cool Places" : "Choose a photo for this frame")); this.frame = frame;
        FrameData d = frame == null ? null : FrameData.of(frame.getItem());
        if (d != null) { chosen = d.id(); size = d.id().isEmpty() ? 2 : d.w(); }
        Photos.look();
    }

    private int bottom() { return height - (frame == null ? 8 : 34); }

    @Override protected void init() {
        cols = Math.max(2, (width - 20 + GAP) / (120 + GAP)); tw = (width - 24 - (cols - 1) * GAP) / cols; th = tw * 9 / 16; like = before = after = smaller = larger = null;
        if (big != null) {
            int y = height - 26;
            before = addRenderableWidget(Button.builder(Component.literal("<"), b -> step(-1)).bounds(8, y, 24, 20).build());
            after = addRenderableWidget(Button.builder(Component.literal(">"), b -> step(1)).bounds(36, y, 24, 20).build());
            addRenderableWidget(Button.builder(Component.literal("All Photos"), b -> show(null)).bounds(width - 88, y, 80, 20).build());
            like = addRenderableWidget(Button.builder(Component.literal("Like"), b -> { Places.Shot s = Photos.shot(big); if (s != null) { note = ""; Places.like(s, () -> { note = "Your like could not be saved. Try again."; noteAt = System.nanoTime(); }); } }).bounds(width - 88 - 84, y, 80, 20).build());
        } else if (frame == null) {
            addRenderableWidget(Button.builder(Component.literal("Take a Picture"), b -> { onClose(); Snap.start(""); }).bounds(width - 110, 6, 100, 20).build());
        } else {
            int y = height - 26, x = 12;
            smaller = addRenderableWidget(Button.builder(Component.literal("-"), b -> size(-1)).bounds(x, y, 20, 20).build());
            larger = addRenderableWidget(Button.builder(Component.literal("+"), b -> size(1)).bounds(x + 22 + 92, y, 20, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Done"), b -> { if (changed) Frames.send(frame, chosen, size); onClose(); }).bounds(width - 172, y, 78, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose()).bounds(width - 90, y, 78, 20).build());
        }
        update();
    }

    private void size(int by) { size = Math.clamp(size + by, 1, FrameData.WIDEST); changed = !chosen.isEmpty(); update(); }
    private void show(String id) { big = id; note = ""; rebuildWidgets(); }
    private void step(int by) { List<Places.Shot> l = Photos.list(); int i = at() + by; if (big != null && i >= 0 && i < l.size()) { big = l.get(i).id; note = ""; update(); } }
    private int at() { List<Places.Shot> l = Photos.list(); for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(big)) return i; return -1; }

    private void update() {
        if (smaller != null) { smaller.active = size > 1; larger.active = size < FrameData.WIDEST; }
        if (before != null) { int i = at(); before.active = i > 0; after.active = i >= 0 && i < Photos.list().size() - 1; }
        if (like != null) { Places.Shot s = Photos.shot(big); like.active = s != null; if (s != null) like.setMessage(Component.literal((s.me ? "Liked" : "Like") + (s.n > 0 ? " (" + s.n + ")" : ""))); }
    }

    // ---- the tiles: for a frame the first one is "the newest, always" ----

    private int extra() { return frame == null ? 0 : 1; }
    private int count() { int n = Photos.list().size(); return n == 0 ? 0 : n + extra(); }
    private int rowHigh() { return th + LINE + GAP; }
    private double most() { return Math.max(0, (count() + cols - 1) / cols * rowHigh() - (bottom() - TOP)); }
    private int tile(double mx, double my) {
        if (big != null || my < TOP || my >= bottom()) return -1;
        double x = mx - 12, y = my - TOP + scroll; int c = (int) Math.floor(x / (tw + GAP)), r = (int) Math.floor(y / rowHigh());
        if (x < 0 || c >= cols || x - c * (tw + GAP) >= tw || y - r * rowHigh() >= th + LINE) return -1;
        int i = r * cols + c; return i < count() ? i : -1;
    }

    @Override public boolean mouseClicked(MouseButtonEvent e, boolean twice) {
        if (super.mouseClicked(e, twice)) return true;
        if (!e.isLeftMouse()) return false;
        int i = tile(e.x(), e.y()); if (i < 0) return false;
        String id = i < extra() ? FrameData.NEWEST : Photos.list().get(i - extra()).id;
        if (frame == null) show(id); else { chosen = id; changed = true; }
        minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK));
        return true;
    }

    @Override public boolean mouseScrolled(double x, double y, double sx, double sy) {
        if (big != null) step(sy < 0 ? 1 : -1); else scroll = Math.clamp(scroll - sy * rowHigh() / 2, 0, most());
        return true;
    }

    @Override public boolean keyPressed(KeyEvent e) {
        if (big != null && e.isLeft()) { step(-1); return true; }
        if (big != null && e.isRight()) { step(1); return true; }
        if (big != null && e.isEscape()) { show(null); return true; }
        return super.keyPressed(e);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() { if (frame != null && frame.isRemoved()) { onClose(); return; } update(); }

    private String cut(String t, int room) { return font.width(t) <= room ? t : font.plainSubstrByWidth(t, room - font.width("...")) + "..."; }
    private static String likes(Places.Shot s) { return s.n == 0 ? "" : s.n == 1 ? "1 like" : s.n + " likes"; }

    @Override public void extractRenderState(GuiGraphicsExtractor g) {
        super.extractRenderState(g); if (big != null) one(g); else all(g);
    }

    private void picture(GuiGraphicsExtractor g, String id, boolean full, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xFF24262E); Photos.Pic p = Photos.best(id, full);
        if (p == null) { g.centeredText(font, Photos.gone(id) ? "Deleted" : "Loading...", x + w / 2, y + h / 2 - 4, 0xFF9A9A9A); return; }
        float s = Math.min(w / (float) p.w, h / (float) p.h); int pw = Math.round(p.w * s), ph = Math.round(p.h * s), px = x + (w - pw) / 2, py = y + (h - ph) / 2;
        g.blit(p.at, px, py, px + pw, py + ph, 0, 1, 0, 1);
    }

    private void one(GuiGraphicsExtractor g) {
        Places.Shot s = Photos.shot(big); if (s == null) { g.centeredText(font, "This photo was deleted.", width / 2, height / 2, 0xFFFFFFFF); return; }
        picture(g, big, true, 8, 8, width - 16, height - 8 - 34);
        boolean bad = !note.isEmpty() && System.nanoTime() - noteAt < 4_000_000_000L; int room = width - 88 - 84 - 68 - 12;
        g.text(font, cut(s.title, room), 68, height - 26, 0xFFFFFFFF);
        g.text(font, cut(bad ? note : "by " + s.by + "   " + (at() + 1) + " of " + Photos.list().size(), room), 68, height - 15, bad ? 0xFFFF7070 : 0xFFC8C8C8);
        int i = at(); List<Places.Shot> l = Photos.list(); if (i + 1 < l.size()) Photos.best(l.get(i + 1).id, true);   // the next one is there before you ask for it
    }

    private void all(GuiGraphicsExtractor g) {
        if (frame == null) g.text(font, getTitle(), 12, 12, 0xFFFFFFFF); else g.centeredText(font, getTitle(), width / 2, 12, 0xFFFFFFFF);
        int n = count(); scroll = Math.clamp(scroll, 0, most());
        if (n == 0) { g.centeredText(font, Photos.asking() ? "Loading the photos..." : Photos.failed() ? "The photos could not be loaded. Join Acecraft and try again." : "No photos yet. Type /snap to take the first one.", width / 2, height / 2, 0xFFFFFFFF); return; }
        var win = minecraft.getWindow(); double mx = minecraft.mouseHandler.getScaledXPos(win), my = minecraft.mouseHandler.getScaledYPos(win); int over = tile(mx, my);
        g.enableScissor(0, TOP, width, bottom());
        for (int i = (int) (scroll / rowHigh()) * cols; i < n; i++) {
            int x = 12 + i % cols * (tw + GAP), y = (int) (TOP + 2 - scroll + i / cols * rowHigh()); if (y > bottom()) break;
            boolean always = i < extra(); Places.Shot s = Photos.list().get(always ? 0 : i - extra()); boolean on = frame != null && chosen.equals(always ? FrameData.NEWEST : s.id);
            if (on || i == over) g.fill(x - 2, y - 2, x + tw + 2, y + th + 2, on ? 0xFF6BE06B : 0xFFFFFFFF);
            picture(g, s.id, false, x, y, tw, th);
            String right = always ? "" : likes(s); int room = tw - font.width(right) - 6;
            g.text(font, cut(always ? "Newest Photo" : s.title, tw), x, y + th + 3, always ? 0xFFFFE27A : 0xFFFFFFFF);
            g.text(font, cut(always ? "Always the latest" : "by " + s.by, always ? tw : room), x, y + th + 13, 0xFFB0B0B0); g.text(font, right, x + tw - font.width(right), y + th + 13, 0xFFB0B0B0);
        }
        g.disableScissor();
        double most = most(); if (most > 0) { int h = bottom() - TOP, bar = Math.max(20, (int) (h * h / (h + most))), y = TOP + (int) ((h - bar) * scroll / most); g.fill(width - 6, TOP, width - 3, bottom(), 0x50000000); g.fill(width - 6, y, width - 3, y + bar, 0xFFB0B0B0); }
        if (frame != null) g.centeredText(font, size == 1 ? "1 block" : size + " blocks", 12 + 22 + 45, height - 20, 0xFFFFFFFF);
    }
}
