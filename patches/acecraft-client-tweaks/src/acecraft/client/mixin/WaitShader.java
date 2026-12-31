package acecraft.client.mixin;

import acecraft.client.ShaderWait;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.Map;
import net.irisshaders.iris.gl.shader.ShaderType;
import net.irisshaders.iris.pipeline.transform.PatchedShader;
import net.irisshaders.iris.pipeline.transform.parameter.Parameters;
import net.irisshaders.iris.samplers.ProgramSamplers;
import net.irisshaders.iris.targets.ColorAttachmentPlan;
import net.irisshaders.iris.uniforms.buffer.DrawUniforms;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** The three places where Iris rewrites a shader's text, up to a few seconds for one: done on another thread while this one keeps drawing. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.transform.TransformPatcher", remap = false)
abstract class WaitShader {
    @Inject(method = { "transform", "transformCompute", "patchProgram", "patchDepth" }, at = @At("HEAD"), require = 0)
    private static void acecraft$step(CallbackInfoReturnable<?> cir) { ShaderWait.step(); }

    @WrapMethod(method = "transformInternal", require = 0)
    private static Map<?, ?> acecraft$transform(String name, Map<?, ?> in, Parameters p, Operation<Map<?, ?>> work) { return ShaderWait.away(() -> work.call(name, in, p)); }
    @WrapMethod(method = "patchProgram", require = 0)
    private static PatchedShader acecraft$program(String name, Map<?, ?> in, ProgramSamplers s, DrawUniforms u, ColorAttachmentPlan.Program t, Operation<PatchedShader> work) { return ShaderWait.away(() -> work.call(name, in, s, u, t)); }
    @WrapMethod(method = "patchDepth", require = 0)
    private static String acecraft$depth(String text, ShaderType type, Operation<String> work) { return ShaderWait.away(() -> work.call(text, type)); }
}
