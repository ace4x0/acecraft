package acecraft.client;

import com.google.common.reflect.TypeToken;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ItemFrameRenderer;
import net.minecraft.client.renderer.entity.state.ItemFrameRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.renderstate.RegisterRenderStateModifiersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Draws the Photo Frames and opens the gallery on a right click. The item, the rules and who may change what are in the server add-on (PhotoFrames.java). */
final class Frames {
    record Set(int entity, String id, int w, int r) implements CustomPacketPayload {
        static final Type<Set> TYPE = new Type<>(Identifier.fromNamespaceAndPath("acecraft", "frame_set"));
        static final StreamCodec<FriendlyByteBuf, Set> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Set::entity, ByteBufCodecs.stringUtf8(40), Set::id, ByteBufCodecs.VAR_INT, Set::w, ByteBufCodecs.VAR_INT, Set::r, Set::new);
        @Override public Type<Set> type() { return TYPE; }
    }
    private record Look(double w, double h, Photos.Pic pic, String text) { }

    private static final ContextKey<Look> LOOK = new ContextKey<>(Identifier.fromNamespaceAndPath("acecraft", "photo"));
    private static final Identifier WOOD = Identifier.withDefaultNamespace("textures/block/dark_oak_planks.png"), PLAIN = Identifier.withDefaultNamespace("textures/block/white_concrete.png");
    private static final float EDGE = 0.05f, DEEP = 0.0625f, BACK = 0.035f;

    static void register(IEventBus bus) {
        bus.addListener(RegisterPayloadHandlersEvent.class, e -> e.registrar("1").optional().playToServer(Set.TYPE, Set.CODEC, (s, c) -> { }));
        bus.addListener(RegisterRenderStateModifiersEvent.class, e -> e.registerEntityModifier(new TypeToken<ItemFrameRenderer<ItemFrame>>() { }, (ItemFrame f, ItemFrameRenderState s) -> s.setRenderData(LOOK, look(f))));
        NeoForge.EVENT_BUS.addListener(RenderItemInFrameEvent.class, e -> { Look l = e.getItemFrameRenderState().getRenderData(LOOK); if (l == null) return; e.setCanceled(true); draw(l, e.getPoseStack(), e.getSubmitNodeCollector(), e.getItemFrameRenderState().lightCoords); });
        NeoForge.EVENT_BUS.addListener(PlayerInteractEvent.EntityInteract.class, e -> {
            if (!e.getLevel().isClientSide() || !(e.getTarget() instanceof ItemFrame f) || FrameData.of(f.getItem()) == null) return;
            e.setCanceled(true); e.setCancellationResult(InteractionResult.SUCCESS);
            Minecraft mc = Minecraft.getInstance(); if (e.getHand() == InteractionHand.MAIN_HAND && mc.gui.screen() == null) mc.gui.setScreen(new PhotosScreen(f));
        });
        NeoForge.EVENT_BUS.addListener(RenderHudEvent.Post.class, e -> name(e.getGuiGraphics()));
    }

    private static java.util.function.BooleanSupplier shaders;
    /** Without shaders the game darkens entities by the way they face, so a photo is drawn like a map instead, in its own colors. */
    private static boolean shaders() {
        if (shaders == null) try {
            Object iris = Class.forName("net.irisshaders.iris.api.v0.IrisApi").getMethod("getInstance").invoke(null); var on = Class.forName("net.irisshaders.iris.api.v0.IrisApi").getMethod("isShaderPackInUse");
            shaders = () -> { try { return (boolean) on.invoke(iris); } catch (ReflectiveOperationException x) { return false; } };
        } catch (ReflectiveOperationException x) { shaders = () -> false; }
        return shaders.getAsBoolean();
    }

    /** Which photo that is now: "newest" becomes the newest one. Empty: none. */
    static String photo(FrameData d) { return d.id().equals(FrameData.NEWEST) ? Photos.newest() : d.id(); }

    static void send(ItemFrame f, String id, int w) {
        Photos.Pic p = id.isEmpty() || id.equals(FrameData.NEWEST) ? null : Photos.best(id, false);
        if (!Minecraft.getInstance().getConnection().hasChannel(Set.TYPE)) { Snap.tell("Photo Frames only work on Acecraft, after its next update.", net.minecraft.ChatFormatting.RED); return; }
        ClientPacketDistributor.sendToServer(new Set(f.getId(), id, w, p == null ? 562 : Math.round(p.shape() * 1000)));
    }

    private static Look look(ItemFrame f) {
        FrameData d = FrameData.of(f.getItem()); if (d == null) return null;
        String id = photo(d); double w = d.wide(), h = d.high();
        if (id.isEmpty()) return new Look(w, h, null, d.id().isEmpty() ? "Right-click to\nchoose a photo" : Photos.failed() ? "The photos could\nnot be loaded" : "");
        if (Photos.gone(id)) return new Look(w, h, null, "This photo\nwas deleted");
        double far = Math.sqrt(f.distanceToSqr(Minecraft.getInstance().gameRenderer.mainCamera().position()));
        return new Look(w, h, Photos.best(id, w > 1.5 && far < w * 2.5), "");   // the full one only close by, where the small one would look blurry
    }

    /** Here x goes to the left as you look at it, y goes up, and the wall is at z = 0. */
    private static void draw(Look l, PoseStack pose, SubmitNodeCollector out, int light) {
        float x = (float) l.w / 2, y = (float) l.h / 2, ix = x - EDGE, iy = y - EDGE;
        out.submitCustomGeometry(pose, RenderTypes.entitySolid(WOOD), (p, b) -> {
            box(b, p, -x, iy, x, y, light); box(b, p, -x, -y, x, -iy, light); box(b, p, ix, -iy, x, iy, light); box(b, p, -x, -iy, -ix, iy, light);
        });
        out.submitCustomGeometry(pose, RenderTypes.entitySolid(PLAIN), (p, b) -> face(b, p, -ix, -iy, ix, iy, -BACK, 0, 1, 0, 1, 0xFF24262E, light));
        if (l.pic != null) {   // a frame for the newest photo keeps its shape; a photo of another shape is centered in it
            float s = l.pic.shape(), w = Math.min(ix, iy / s), h = w * s; if (Math.abs(w - ix) < 0.03f) w = ix; if (Math.abs(h - iy) < 0.03f) h = iy; float fw = w, fh = h;
            out.submitCustomGeometry(pose, shaders() ? RenderTypes.entitySolid(l.pic.at) : RenderTypes.text(l.pic.at), (p, b) -> face(b, p, -fw, -fh, fw, fh, -BACK - 0.004f, 0, 1, 0, 1, -1, light));
        }
        if (l.text.isEmpty()) return;
        Font font = Minecraft.getInstance().font; String[] lines = l.text.split("\n"); float s = Math.min(0.012f, (float) (l.w - 0.2) / 90);
        pose.pushPose(); pose.translate(0, 0, -BACK - 0.01f); pose.rotateDegrees(Axis.ZP, 180); pose.scale(s, s, s);
        for (int i = 0; i < lines.length; i++) out.submitText(pose, -font.width(lines[i]) / 2f, i * 10 - lines.length * 5, Component.literal(lines[i]).getVisualOrderText(), false, Font.DisplayMode.NORMAL, light, 0xFFE8E8E8, 0, 0);
        pose.popPose();
    }

    private static void v(VertexConsumer b, PoseStack.Pose p, float x, float y, float z, float u, float v, int color, int light, float nx, float ny, float nz) { b.addVertex(p, x, y, z).setColor(color).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, nx, ny, nz); }
    /** Toward the viewer. u goes from the viewer's left to right. */
    private static void face(VertexConsumer b, PoseStack.Pose p, float x0, float y0, float x1, float y1, float z, float u0, float u1, float v0, float v1, int color, int light) {
        v(b, p, x1, y0, z, u0, v1, color, light, 0, 0, -1); v(b, p, x0, y0, z, u1, v1, color, light, 0, 0, -1); v(b, p, x0, y1, z, u1, v0, color, light, 0, 0, -1); v(b, p, x1, y1, z, u0, v0, color, light, 0, 0, -1);
    }
    /** A piece of wood: the front and the four sides. */
    private static void box(VertexConsumer b, PoseStack.Pose p, float x0, float y0, float x1, float y1, int light) {
        float z = -DEEP; int c = -1;
        face(b, p, x0, y0, x1, y1, z, -x1, -x0, -y1, -y0, c, light);
        v(b, p, x0, y1, 0, x0, 0, c, light, 0, 1, 0); v(b, p, x1, y1, 0, x1, 0, c, light, 0, 1, 0); v(b, p, x1, y1, z, x1, DEEP, c, light, 0, 1, 0); v(b, p, x0, y1, z, x0, DEEP, c, light, 0, 1, 0);
        v(b, p, x0, y0, z, x0, 0, c, light, 0, -1, 0); v(b, p, x1, y0, z, x1, 0, c, light, 0, -1, 0); v(b, p, x1, y0, 0, x1, DEEP, c, light, 0, -1, 0); v(b, p, x0, y0, 0, x0, DEEP, c, light, 0, -1, 0);
        v(b, p, x1, y0, 0, 0, y0, c, light, 1, 0, 0); v(b, p, x1, y0, z, DEEP, y0, c, light, 1, 0, 0); v(b, p, x1, y1, z, DEEP, y1, c, light, 1, 0, 0); v(b, p, x1, y1, 0, 0, y1, c, light, 1, 0, 0);
        v(b, p, x0, y0, z, 0, y0, c, light, -1, 0, 0); v(b, p, x0, y0, 0, DEEP, y0, c, light, -1, 0, 0); v(b, p, x0, y1, 0, DEEP, y1, c, light, -1, 0, 0); v(b, p, x0, y1, z, 0, y1, c, light, -1, 0, 0);
    }

    /** Looking at a frame: the name of the photo and who took it, under the crosshair. */
    private static void name(net.minecraft.client.gui.GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null || mc.gui.hud.isHidden() || !(mc.crosshairPickEntity instanceof ItemFrame f)) return;
        FrameData d = FrameData.of(f.getItem()); if (d == null) return;
        String id = photo(d); if (id.isEmpty()) return; Places.Shot s = Photos.shot(id); if (s == null) return;
        String by = (d.id().equals(FrameData.NEWEST) ? "Newest photo, by " : "by ") + s.by; int x = g.guiWidth() / 2, y = g.guiHeight() / 2 + 14, w = Math.max(mc.font.width(s.title), mc.font.width(by)) / 2 + 5;
        g.fill(x - w, y - 4, x + w, y + 23, 0x90000000);
        g.centeredText(mc.font, s.title, x, y, 0xFFFFFFFF); g.centeredText(mc.font, by, x, y + 11, 0xFFC8C8C8);
    }
}
