package com.bubbleanyway.client.mixin;

//? if >=1.21 {
/*import net.minecraft.advancement.AdvancementEntry;
*///?} else {
import net.minecraft.advancement.Advancement;
//?}
import net.minecraft.client.toast.AdvancementToast;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AdvancementToast.class)
public interface AdvancementToastAccessor {
    @Accessor("advancement")
    //? if >=1.21 {
    /*AdvancementEntry bubbleAnyway$getAdvancement();
    *///?} else {
    Advancement bubbleAnyway$getAdvancement();
    //?}
}
