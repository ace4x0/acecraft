package acecraft.client.mixin;

import acecraft.client.ShaderWait;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Iris builds its shaders at the start of setLevel. Lower priority number = this comes first there. */
@Mixin(value = Minecraft.class, priority = 500)
abstract class WaitJoin {
    @Inject(method = "setLevel", at = @At("HEAD"), require = 0)
    private void acecraft$begin(CallbackInfo ci) { ShaderWait.begin(); }
    @Inject(method = "setLevel", at = @At("RETURN"), require = 0)
    private void acecraft$end(CallbackInfo ci) { ShaderWait.end(); }
}
