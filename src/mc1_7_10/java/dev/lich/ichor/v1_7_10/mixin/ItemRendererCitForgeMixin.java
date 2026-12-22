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

/**
 * A held item's custom glint ({@link Items}), where Forge draws its own ({@code hasEffect(pass)}): in its
 * {@code renderItem} with one more parameter, which takes the body over and keeps its source name.
 */
@Mixin(ItemRenderer.class)
public abstract class ItemRendererCitForgeMixin {
    @WrapOperation(method = "renderItem", remap = false, at = @At(value = "INVOKE", target = "Lnet/minecraft/item/ItemStack;hasEffect(I)Z"))
    private boolean ichor$glint(ItemStack stack, int pass, Operation<Boolean> original, @Local IIcon icon) {
        return original.call(stack, pass) && !Items.glint2D(stack, icon);
    }
}
