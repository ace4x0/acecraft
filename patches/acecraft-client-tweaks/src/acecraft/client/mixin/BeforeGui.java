package acecraft.client.mixin;

import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The world, shaders included, is drawn; the HUD, toasts and F3 text are not yet. That is when /snap takes its picture. */
@Mixin(GameRenderer.class)
abstract class BeforeGui {
    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V"), require = 0)
    private void acecraft$snap(CallbackInfo ci) { acecraft.client.Snap.take(); }
}
