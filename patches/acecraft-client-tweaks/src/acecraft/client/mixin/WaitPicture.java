package acecraft.client.mixin;

import acecraft.client.Places;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A cool place instead of the usual background while loading. */
@Mixin({ Screen.class, LevelLoadingScreen.class })
abstract class WaitPicture {
    @Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true, require = 0)
    private void acecraft$picture(GuiGraphicsExtractor g, CallbackInfo ci) { if (Places.background((Screen) (Object) this, g)) ci.cancel(); }
}
