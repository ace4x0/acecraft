package acecraft.client.mixin;

import acecraft.client.ShaderWait;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.Map;
import net.irisshaders.iris.pipeline.transform.PatchedShader;
import org.spongepowered.asm.mixin.*;

/** Iris reads every shader once more to see what it uses. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.transform.vulkan.VulkanShaderPatcher", remap = false)
abstract class WaitShaderMore {
    @WrapMethod(method = "discover", require = 0)
    private static PatchedShader acecraft$discover(Map<?, ?> in, Operation<PatchedShader> work) { return ShaderWait.away(() -> work.call(in)); }
}
