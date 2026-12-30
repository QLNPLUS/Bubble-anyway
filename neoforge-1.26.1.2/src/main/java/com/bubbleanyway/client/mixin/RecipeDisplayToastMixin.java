package com.bubbleanyway.client.mixin;

import com.bubbleanyway.client.BubbleToastIntegration;
import net.minecraft.client.gui.components.toasts.RecipeToast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RecipeToast.class)
abstract class RecipeDisplayToastMixin {
    @Inject(method = "addOrUpdate", at = @At("HEAD"), cancellable = true)
    private static void bubble$recipeDisplay(ToastManager manager,
                                             RecipeDisplay display, CallbackInfo callback) {
        if (BubbleToastIntegration.handleRecipeDisplay(manager, display)) callback.cancel();
    }
}
