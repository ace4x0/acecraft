package acecraft.client.mixin;

import acecraft.client.ShaderWait;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "mezz.jei.library.load.PluginCaller", remap = false)
abstract class WaitLists {
    @Inject(method = "callOnPlugins", at = @At(value = "INVOKE", target = "Ljava/util/function/Consumer;accept(Ljava/lang/Object;)V"), require = 0)
    private static void acecraft$next(CallbackInfo ci) { ShaderWait.lists(); }
}
