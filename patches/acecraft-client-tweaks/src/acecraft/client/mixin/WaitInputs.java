package acecraft.client.mixin;

import acecraft.client.ShaderStore;
import acecraft.client.ShaderWait;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.Map;
import org.spongepowered.asm.mixin.*;

/** The shaders' text once more, for each kind of thing that is drawn with them. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.transform.WorldShaderTransformer", remap = false)
abstract class WaitInputs {
    @WrapMethod(method = "patchMatrices", require = 0)
    private static Map<?, ?> acecraft$matrices(Map<?, ?> in, boolean b, Operation<Map<?, ?>> work) { return ShaderWait.away(() -> ShaderStore.keep("matrices", new Object[] { in, b }, null, () -> work.call(in, b))); }
    @WrapMethod(method = "patchDhUniforms", require = 0)
    private static Map<?, ?> acecraft$far(Map<?, ?> in, boolean b, Operation<Map<?, ?>> work) { return ShaderWait.away(() -> ShaderStore.keep("far", new Object[] { in, b }, null, () -> work.call(in, b))); }
    @WrapMethod(method = "vertexInputs", require = 0)
    private static Map<?, ?> acecraft$inputs(Map<?, ?> in, Map<?, ?> formats, Operation<Map<?, ?>> work) { return ShaderWait.away(() -> ShaderStore.keep("inputs", new Object[] { in, formats }, null, () -> work.call(in, formats))); }
}
