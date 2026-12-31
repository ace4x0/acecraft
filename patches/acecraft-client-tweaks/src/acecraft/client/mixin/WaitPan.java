package acecraft.client.mixin;

import acecraft.client.ShaderWait;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.Panorama;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** How far the menu picture turns: no jump after a late picture, and at rest where the game cannot draw evenly. */
@Mixin(Panorama.class)
abstract class WaitPan {
    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/DeltaTracker;getRealtimeDeltaTicks()F"), require = 0)
    private float acecraft$even(float ticks) { return ShaderWait.pan(ticks); }
}
