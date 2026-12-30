package acecraft.client;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;

@net.neoforged.fml.common.Mod(value = "acecraft_client", dist = Dist.CLIENT)
public class AcecraftClient {
    public AcecraftClient(IEventBus bus) { Snap.register(bus); Keys.register(bus); }
}
