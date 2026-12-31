package acecraft.client.mixin;

import acecraft.client.ShaderStore;
import acecraft.client.ShaderWait;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.Map;
import java.util.function.Function;
import net.irisshaders.iris.pipeline.transform.PatchedShader;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;

/** Iris reads every shader once more to see what it uses. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.transform.vulkan.VulkanShaderPatcher", remap = false)
abstract class WaitShaderMore {
    @WrapMethod(method = "discover", require = 0)
    private static PatchedShader acecraft$discover(Map<?, ?> in, Operation<PatchedShader> work) { return ShaderWait.away(() -> work.call(in)); }
    @WrapOperation(method = "discover", at = @At(value = "INVOKE", target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"), require = 0)
    private static Object acecraft$kept(Map<Object, Object> notes, Object key, Function<Object, Object> make, Operation<Object> work) { return work.call(notes, key, (Function<Object, Object>) k -> ShaderStore.keep("look", k, null, () -> make.apply(k))); }
}
