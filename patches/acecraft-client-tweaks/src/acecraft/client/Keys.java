package acecraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;

/** F7: where mobs can spawn. F8: auto torch. Both can be changed under Options, Controls, Key Binds, Acecraft. */
final class Keys {
    static void register(IEventBus bus) {
        KeyMapping.Category ours = new KeyMapping.Category(Identifier.fromNamespaceAndPath("acecraft_client", "main"));
        KeyMapping light = new KeyMapping("key.acecraft_client.light", InputConstants.KEY_F7, ours), torch = new KeyMapping("key.acecraft_client.torch", InputConstants.KEY_F8, ours);
        bus.addListener(RegisterKeyMappingsEvent.class, e -> { e.registerCategory(ours); e.register(light); e.register(torch); });
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> {
            while (light.consumeClick()) LightOverlay.next();
            while (torch.consumeClick()) AutoTorch.toggle();
            Minecraft mc = Minecraft.getInstance();
            LightOverlay.tick(mc);
            AutoTorch.tick(mc);
        });
    }
}
