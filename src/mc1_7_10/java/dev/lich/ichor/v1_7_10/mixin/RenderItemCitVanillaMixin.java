package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.v1_7_10.pack.Items;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Custom items ({@link Items}) where the game's {@code RenderItem} draws an item's render passes (Forge draws them
 * with its own calls, {@code RenderItemCitForgeMixin}) and a dropped item's glint.
 */
@Mixin(RenderItem.class)
public abstract class RenderItemCitVanillaMixin {
    private static final String PASS_ICON = "Lnet/minecraft/item/Item;getIconFromDamageForRenderPass(II)Lnet/minecraft/util/IIcon;";

    @WrapOperation(method = "doRender(Lnet/minecraft/entity/item/EntityItem;DDDFF)V", at = @At(value = "INVOKE", target = PASS_ICON))
    private IIcon ichor$droppedIcon(Item item, int damage, int pass, Operation<IIcon> original, @Local(argsOnly = true) EntityItem entity) {
        return Items.icon(entity.getEntityItem(), pass, null, original.call(item, damage, pass));
    }

    @WrapOperation(method = "renderItemIntoGUI", at = @At(value = "INVOKE", target = PASS_ICON))
    private IIcon ichor$guiIcon(Item item, int damage, int pass, Operation<IIcon> original, @Local(argsOnly = true) ItemStack stack) {
        return Items.icon(stack, pass, null, original.call(item, damage, pass));
    }

    @WrapOperation(method = "func_77020_a", remap = false, at = @At(value = "INVOKE", target = "Lnet/minecraft/item/ItemStack;hasEffect()Z", remap = true))
    private boolean ichor$droppedGlint(ItemStack stack, Operation<Boolean> original, @Local(argsOnly = true) IIcon icon) {
        return original.call(stack) && !Items.glint2D(stack, icon);
    }
}
