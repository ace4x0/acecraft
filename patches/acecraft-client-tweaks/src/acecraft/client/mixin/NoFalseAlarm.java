package acecraft.client.mixin;

import net.minecraft.server.packs.PackResources;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sodium 0.9.4 warns at every start that a resource pack does not work with it. The "pack" is NeoForge itself, which brings its
 * own copy of a terrain shader that Sodium does not use. Real resource packs are still checked.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.checks.ResourcePackScanner", remap = false)
abstract class NoFalseAlarm {
    @Inject(method = "isExternalResourcePack", at = @At("HEAD"), cancellable = true, require = 0)
    private static void acecraft$neoforge(PackResources pack, CallbackInfoReturnable<Boolean> cir) { if (pack.packId().equals("mod/neoforge")) cir.setReturnValue(false); }
}
