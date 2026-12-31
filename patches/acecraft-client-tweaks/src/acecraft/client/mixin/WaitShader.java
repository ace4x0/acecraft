package acecraft.client.mixin;

import acecraft.client.ShaderWait;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** Between two shaders. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.transform.TransformPatcher", remap = false)
abstract class WaitShader {
    @Inject(method = { "transform", "transformCompute", "patchProgram", "patchDepth" }, at = @At("HEAD"), require = 0)
    private static void acecraft$step(CallbackInfoReturnable<?> cir) { ShaderWait.step(); }
}
