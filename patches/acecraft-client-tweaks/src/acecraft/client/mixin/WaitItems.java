package acecraft.client.mixin;

import acecraft.client.ShaderWait;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** JEI, one item or recipe at a time: often enough for a smooth bar. It costs next to nothing when no picture is due. */
@Pseudo
@Mixin(targets = { "mezz.jei.library.recipes.RecipeManagerInternal", "mezz.jei.library.ingredients.RegisteredIngredientIndex", "mezz.jei.common.search.LuceneSearchStorage" }, remap = false)
abstract class WaitItems {
    @Inject(method = { "addRecipes", "add(Lmezz/jei/api/ingredients/ITypedIngredient;Z)V", "put" }, at = @At("HEAD"), require = 0)
    private void acecraft$next(CallbackInfo ci) { ShaderWait.lists(); }
    @Inject(method = "addRecipe", at = @At("HEAD"), require = 0)
    private void acecraft$recipe(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<?> ci) { ShaderWait.lists(); }
}
