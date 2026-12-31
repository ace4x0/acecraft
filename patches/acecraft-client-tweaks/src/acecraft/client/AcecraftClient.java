package acecraft.client;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

@net.neoforged.fml.common.Mod(value = "acecraft_client", dist = Dist.CLIENT)
public class AcecraftClient {
    public AcecraftClient(IEventBus bus, ModContainer mod) {
        Snap.register(bus); Keys.register(bus); StewStacks.register(bus); ShaderWait.register(); Places.register(bus); Photos.register(); Frames.register(bus);
        mod.registerExtensionPoint(IConfigScreenFactory.class, (IConfigScreenFactory) (m, last) -> new SettingsScreen(last));
    }
}
