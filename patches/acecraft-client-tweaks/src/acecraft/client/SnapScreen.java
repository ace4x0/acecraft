package acecraft.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;
import javax.imageio.*;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.network.chat.Component;

/** The picture, a name for it, and Post or Cancel. Nothing leaves the PC before Post. */
final class SnapScreen extends Screen {
    private static final int WIDE = 1920, SMALL = 480, MAX_BYTES = 1_400_000;
    private final BufferedImage picture;
    private TextureResources texture;
    private EditBox box;
    private Button post;
    private String title, note = "";
    private boolean sending;

    SnapScreen(NativeImage full, String title) {
        super(Component.literal("Share on the Acecraft page"));
        this.title = title.length() > 60 ? title.substring(0, 60) : title;
        int w = full.getWidth(), h = full.getHeight();
        BufferedImage b = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        b.setRGB(0, 0, w, h, full.getPixels(), 0, w);
        this.picture = shrink(b, WIDE);
        this.texture = TextureResources.from2dImage(() -> "Acecraft snap", full, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
        full.close();
    }

    @Override protected void init() {
        int w = Math.min(320, width - 20), x = (width - w) / 2, y = height - 52;
        box = addRenderableWidget(new EditBox(font, x, y, w, 20, Component.literal("Name")));
        box.setMaxLength(60);
        box.setValue(title);
        box.setResponder(s -> { title = s; update(); });
        post = addRenderableWidget(Button.builder(Component.literal("Post"), b -> send()).bounds(x, y + 26, w / 2 - 3, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose()).bounds(x + w / 2 + 3, y + 26, w / 2 - 3, 20).build());
        update();
    }

    @Override protected void setInitialFocus() { setInitialFocus(box); }

    private void update() { if (post != null) { post.active = !sending && !title.isBlank(); post.setMessage(Component.literal(sending ? "Posting..." : "Post")); } }

    @Override public boolean keyPressed(KeyEvent e) {
        if (e.isConfirmation() && getFocused() == box) { if (post.active) send(); return true; }
        return super.keyPressed(e);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void extractRenderState(GuiGraphicsExtractor g) {
        super.extractRenderState(g);
        g.centeredText(font, getTitle(), width / 2, 8, 0xFFFFFFFF);
        int roomW = width - 20, roomH = height - 52 - 22 - 16;
        float s = Math.min(roomW / (float) picture.getWidth(), roomH / (float) picture.getHeight());
        int w = Math.round(picture.getWidth() * s), h = Math.round(picture.getHeight() * s), x = (width - w) / 2, y = 22 + (roomH - h) / 2;
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFFFFFFFF);
        if (texture != null) g.blit(texture.textureView(), texture.sampler(), x, y, x + w, y + h, 0f, 1f, 0f, 1f);
        g.centeredText(font, note.isEmpty() ? "Give it a name:" : note, width / 2, height - 64, note.isEmpty() ? 0xFFFFFFFF : 0xFFFF7070);
    }

    private void send() {
        Snap.Ticket t = Snap.ticket;
        if (sending) return;
        if (t == null) { note = "The server has not answered yet. Try again in a moment."; return; }
        if (t.ticket().isEmpty()) { note = t.url(); return; }
        URI to;
        try { to = URI.create(t.url()); } catch (IllegalArgumentException e) { note = "The server gave a wrong address."; return; }
        if (!"https".equals(to.getScheme()) && !"127.0.0.1".equals(to.getHost())) { note = "The server gave an unsafe address."; return; }
        sending = true;
        note = "";
        update();
        String name = title.strip();
        CompletableFuture.supplyAsync(() -> upload(to, t.ticket(), name)).thenAccept(error -> minecraft.execute(() -> {
            sending = false;
            if (error == null) {
                Places.refresh();   // a frame set to the newest photo shows it at once
                Snap.tell("Posted \"" + name + "\". It is on the Acecraft page, under Stats, Cool places. Type /photos to see them all.", ChatFormatting.GREEN);
                if (minecraft.gui.screen() == this) onClose();
            } else if (minecraft.gui.screen() == this) { note = error; update(); }
            else Snap.tell("\"" + name + "\" was not posted: " + error, ChatFormatting.RED);
        }));
    }

    /** null = posted, otherwise what went wrong. */
    private String upload(URI to, String ticket, String name) {
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build()) {
            byte[] big = jpeg(picture, .88f);
            for (float q = .8f; big.length > MAX_BYTES && q > .3f; q -= .1f) big = jpeg(picture, q);
            JsonObject o = new JsonObject();
            o.addProperty("ticket", ticket);
            o.addProperty("title", name);
            o.addProperty("img", Base64.getEncoder().encodeToString(big));
            o.addProperty("small", Base64.getEncoder().encodeToString(jpeg(shrink(picture, SMALL), .82f)));
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(to).timeout(Duration.ofSeconds(60)).header("content-type", "application/json").POST(HttpRequest.BodyPublishers.ofString(o.toString())).build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() == 200) return null;
            try { return JsonParser.parseString(r.body()).getAsJsonObject().get("error").getAsString(); } catch (RuntimeException e) { return "The page answered " + r.statusCode() + ". Try again."; }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "It was interrupted. Try again.";
        } catch (Exception e) {
            System.out.println("[Acecraft snap] " + e);
            return "The page could not be reached. Try again.";
        }
    }

    /** Halves it as often as it can first, so small details do not flicker away. */
    private static BufferedImage shrink(BufferedImage b, int wide) {
        while (b.getWidth() > wide) {
            int w = Math.max(wide, (b.getWidth() + 1) / 2), h = Math.max(1, Math.round(b.getHeight() * (w / (float) b.getWidth())));
            BufferedImage n = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            var g = n.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(b, 0, 0, w, h, null);
            g.dispose();
            b = n;
        }
        return b;
    }

    private static byte[] jpeg(BufferedImage b, float quality) throws java.io.IOException {
        ImageWriter w = ImageIO.getImageWritersByFormatName("jpg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (var s = new MemoryCacheImageOutputStream(out)) {
            ImageWriteParam p = w.getDefaultWriteParam();
            p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            p.setCompressionQuality(quality);
            w.setOutput(s);
            w.write(null, new IIOImage(b, null, null), p);
        } finally { w.dispose(); }
        return out.toByteArray();
    }

    @Override public void removed() { if (texture != null) { texture.close(); texture = null; } super.removed(); }
}
