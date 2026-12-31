package acecraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;

/** F7: where mobs can spawn. F8: auto torch. F9: the settings of both. F10: the photos. The keys can be changed under Options, Controls, Key Binds, Acecraft. */
final class Keys {
    private static final KeyMapping.Category OURS = new KeyMapping.Category(Identifier.fromNamespaceAndPath("acecraft_client", "main"));
    static final KeyMapping SETTINGS = new KeyMapping("key.acecraft_client.settings", InputConstants.KEY_F9, OURS);

    static void register(IEventBus bus) {
        bus.addListener(FMLClientSetupEvent.class, e -> e.enqueueWork(Settings::load));
        KeyMapping light = new KeyMapping("key.acecraft_client.light", InputConstants.KEY_F7, OURS), torch = new KeyMapping("key.acecraft_client.torch", InputConstants.KEY_F8, OURS), photos = new KeyMapping("key.acecraft_client.photos", InputConstants.KEY_F10, OURS);
        bus.addListener(RegisterKeyMappingsEvent.class, e -> { e.registerCategory(OURS); e.register(light); e.register(torch); e.register(photos); e.register(SETTINGS); });
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> {
            while (light.consumeClick()) LightOverlay.next();
            while (torch.consumeClick()) AutoTorch.toggle();
            Minecraft mc = Minecraft.getInstance();
            while (SETTINGS.consumeClick()) if (mc.gui.screen() == null) mc.gui.setScreen(new SettingsScreen(null));
            while (photos.consumeClick()) if (mc.gui.screen() == null) mc.gui.setScreen(new PhotosScreen(null));
            LightOverlay.tick(mc);
            AutoTorch.tick(mc);
        });
    }
}
