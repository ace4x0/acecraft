package acecraft.client.mixin;

import acecraft.client.ShaderWait;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The last part of building: many small steps, one for each shader. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.programs.ExtendedShader", remap = false)
abstract class WaitPrepare {
    @Inject(method = { "prepare(Ljava/util/List;)V", "preparePipelines" }, at = @At("HEAD"), require = 0)
    private void acecraft$step(CallbackInfo ci) { ShaderWait.step(); }
}
