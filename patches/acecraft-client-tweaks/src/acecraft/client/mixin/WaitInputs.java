package acecraft.client.mixin;

import acecraft.client.ShaderWait;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.Map;
import org.spongepowered.asm.mixin.*;

/** The shaders' text once more, for each kind of thing that is drawn with them. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.transform.WorldShaderTransformer", remap = false)
abstract class WaitInputs {
    @WrapMethod(method = { "patchMatrices", "patchDhUniforms" }, require = 0)
    private static Map<?, ?> acecraft$text(Map<?, ?> in, boolean b, Operation<Map<?, ?>> work) { return ShaderWait.away(() -> work.call(in, b)); }
    @WrapMethod(method = "vertexInputs", require = 0)
    private static Map<?, ?> acecraft$inputs(Map<?, ?> in, Map<?, ?> formats, Operation<Map<?, ?>> work) { return ShaderWait.away(() -> work.call(in, formats)); }
}
