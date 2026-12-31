package acecraft.client.mixin;

import acecraft.client.ShaderWait;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Iris waits for the shaders that other threads are still building. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.vulkan.VulkanShaderCache", remap = false)
abstract class WaitCompile {
    @Shadow @Final private Set<CompletableFuture<?>> pending;
    @Inject(method = "finishCompilation", at = @At("HEAD"), require = 0)
    private void acecraft$wait(CallbackInfo ci) { ShaderWait.waitFor(CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new))); }
}
