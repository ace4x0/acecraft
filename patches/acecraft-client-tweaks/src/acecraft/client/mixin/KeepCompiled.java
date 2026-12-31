package acecraft.client.mixin;

import acecraft.client.ShaderStore;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.nio.ByteBuffer;
import net.irisshaders.iris.pipeline.transform.PatchShaderType;
import org.spongepowered.asm.mixin.*;

/** From text to the form that graphics cards read. Iris still checks the result against this graphics card. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.vulkan.VulkanShaderCompiler", remap = false)
abstract class KeepCompiled {
    @WrapMethod(method = "compile", require = 0)
    private ByteBuffer acecraft$compile(String name, PatchShaderType stage, String text, Operation<ByteBuffer> work) { return ShaderStore.keepBytes("compile", new Object[] { stage, text }, () -> work.call(name, stage, text)); }
}
