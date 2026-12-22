package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.v1_7_10.pack.Items;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A held item's custom glint ({@link Items}), where the game draws its own (the first pass only). */
@Mixin(ItemRenderer.class)
public abstract class ItemRendererCitVanillaMixin {
    @WrapOperation(method = "renderItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/item/ItemStack;hasEffect()Z"))
    private boolean ichor$glint(ItemStack stack, Operation<Boolean> original, @Local(argsOnly = true) int pass, @Local IIcon icon) {
        return original.call(stack) && !(pass == 0 && Items.glint2D(stack, icon));
    }
}
