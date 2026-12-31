package acecraft.client.mixin;

import acecraft.client.ShaderStore;
import acecraft.client.ShaderWait;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.Map;
import java.util.function.Function;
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
    private static Map<?, ?> acecraft$transform(String name, Map<?, ?> in, Parameters p, Operation<Map<?, ?>> work) { return ShaderWait.away(() -> ShaderStore.keep("rewrite", new Object[] { name, in, ShaderStore.settings(p) }, null, () -> work.call(name, in, p))); }
    @WrapMethod(method = "patchProgram", require = 0)
    private static PatchedShader acecraft$program(String name, Map<?, ?> in, ProgramSamplers s, DrawUniforms u, ColorAttachmentPlan.Program t, Operation<PatchedShader> work) { return ShaderWait.away(() -> work.call(name, in, s, u, t)); }
    /** Iris keeps these for as long as the game runs. Not in there: maybe from an earlier time. */
    @WrapOperation(method = "patchProgram", at = @At(value = "INVOKE", target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"), require = 0)
    private static Object acecraft$kept(Map<Object, Object> notes, Object key, Function<Object, Object> make, Operation<Object> work) { return work.call(notes, key, (Function<Object, Object>) k -> ShaderStore.keep("program", k, ShaderStore.part(k, "samplers"), () -> make.apply(k))); }
    @WrapMethod(method = "patchDepth", require = 0)
    private static String acecraft$depth(String text, ShaderType type, Operation<String> work) { return ShaderWait.away(() -> ShaderStore.keep("depth", new Object[] { text, type }, null, () -> work.call(text, type))); }
}
