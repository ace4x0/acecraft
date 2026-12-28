package acecraft.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.commands.Commands;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * /snap [name]: takes a picture of the view without the HUD (shaders included), shows it, asks for a name and posts it on the server's web page.
 * The server gives a ticket that says who and where; without a server that knows /snap nothing is sent anywhere.
 */
public final class Snap {
    record Ask() implements CustomPacketPayload {
        static final Type<Ask> TYPE = new Type<>(Identifier.fromNamespaceAndPath("acecraft", "snap_ask"));
        static final StreamCodec<FriendlyByteBuf, Ask> CODEC = StreamCodec.unit(new Ask());
        @Override public Type<Ask> type() { return TYPE; }
    }
    /** An empty ticket means no, and url then holds the reason. */
    record Ticket(String url, String ticket) implements CustomPacketPayload {
        static final Type<Ticket> TYPE = new Type<>(Identifier.fromNamespaceAndPath("acecraft", "snap_ticket"));
        static final StreamCodec<FriendlyByteBuf, Ticket> CODEC = StreamCodec.composite(ByteBufCodecs.STRING_UTF8, Ticket::url, ByteBufCodecs.STRING_UTF8, Ticket::ticket, Ticket::new);
        @Override public Type<Ticket> type() { return TYPE; }
    }

    /** Frames to draw without the HUD before the picture is taken, so nothing of it is left. */
    private static final int CLEAN_FRAMES = 4;
    private static int wait = -1;
    private static boolean hidByUs, want;
    private static String name = "";
    static volatile Ticket ticket;

    static void register(IEventBus bus) {
        bus.addListener(RegisterPayloadHandlersEvent.class, e -> {
            var r = e.registrar("1").optional();
            r.playToServer(Ask.TYPE, Ask.CODEC, (a, c) -> { });
            r.playToClient(Ticket.TYPE, Ticket.CODEC);
        });
        bus.addListener(RegisterClientPayloadHandlersEvent.class, e -> e.register(Ticket.TYPE, (t, c) -> ticket = t));
        NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class, e -> e.getDispatcher().register(Commands.literal("snap")
                .executes(c -> start(""))
                .then(Commands.argument("name", StringArgumentType.greedyString()).executes(c -> start(StringArgumentType.getString(c, "name"))))));
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, e -> frame());
    }

    static void tell(String s, ChatFormatting color) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendSystemMessage(Component.literal(s).withStyle(color));
    }

    private static int start(String title) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null || !mc.getConnection().hasChannel(Ask.TYPE)) { tell("/snap only works on Acecraft, after its next update.", ChatFormatting.RED); return 0; }
        if (wait >= 0) return 0;
        name = title;
        ticket = null;
        ClientPacketDistributor.sendToServer(new Ask());   // now, so the place is where the picture is taken
        wait = 0;
        return 1;
    }

    private static void frame() {
        if (wait < 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) { done(mc); return; }
        if (mc.gui.screen() != null) { if (++wait > 200) done(mc); return; }   // the chat box is still closing
        if (!mc.gui.hud.isHidden()) { mc.gui.hud.toggle(); hidByUs = true; wait = 0; return; }
        if (want) { take(); return; }   // the usual moment did not come (another mod changed the drawing): then after the whole frame
        if (!hidByUs && wait > CLEAN_FRAMES) wait = 0;
        if (++wait >= CLEAN_FRAMES) want = true;
    }

    /** Called by BeforeGui between drawing the world and drawing the interface. */
    public static void take() {
        if (!want) return;
        Minecraft mc = Minecraft.getInstance();
        String title = name;
        want = false;
        Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), img -> mc.execute(() -> {
            if (mc.level == null) { img.close(); return; }
            mc.gui.setScreen(new SnapScreen(img, title));
        }));
        done(mc);
    }

    private static void done(Minecraft mc) {
        if (hidByUs && mc.gui.hud.isHidden()) mc.gui.hud.toggle();
        hidByUs = want = false;
        wait = -1;
    }
}
