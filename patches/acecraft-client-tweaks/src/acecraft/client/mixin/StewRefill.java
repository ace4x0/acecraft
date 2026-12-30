package acecraft.client.mixin;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Inventory Profiles Next 2.3.9 should swap in the next stew when an eaten one leaves its bowl, but it compares the bowl's
 * holder with the bowl itself, which is never equal. This answers yes in that one case; the mod does the rest.
 * Can go once the mod does it by itself.
 */
@Pseudo
@Mixin(targets = "org.anti_ad.mc.ipnext.event.autorefill.AutoRefillHandler$ItemSlotMonitor", remap = false)
public class StewRefill {
    @Inject(method = "shouldHandleItem", at = @At("HEAD"), cancellable = true, require = 0)
    private void acecraft$bowl(CallbackInfoReturnable<Boolean> cir) {
        try {
            if (acecraft$item("getCurrentItem") != Items.BOWL) return;
            Item before = acecraft$item("getStoredItem");
            var left = before.components().get(DataComponents.USE_REMAINDER);
            if (before.components().has(DataComponents.FOOD) && left != null && left.convertInto().item().value() == Items.BOWL) cir.setReturnValue(true);
        } catch (ReflectiveOperationException | RuntimeException e) { /* another version of the mod: leave it alone */ }
    }

    private Item acecraft$item(String which) throws ReflectiveOperationException {
        Object stack = getClass().getMethod(which).invoke(this), type = stack.getClass().getMethod("getItemType").invoke(stack);
        return (Item) type.getClass().getMethod("getItem").invoke(type);
    }
}
