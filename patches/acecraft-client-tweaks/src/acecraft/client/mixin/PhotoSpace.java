package acecraft.client.mixin;

import acecraft.client.FrameData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A Photo Frame is as big as its picture: for clicking it, and for the check whether it is in view. */
@Mixin(ItemFrame.class)
abstract class PhotoSpace {
    @Inject(method = "calculateBoundingBox", at = @At("HEAD"), cancellable = true, require = 0)
    private void acecraft$box(BlockPos at, Direction to, CallbackInfoReturnable<AABB> ci) { FrameData d = FrameData.of(((ItemFrame) (Object) this).getItem()); if (d != null) ci.setReturnValue(d.box(at, to)); }
}
