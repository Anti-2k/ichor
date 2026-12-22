package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.v1_7_10.pack.Items;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Custom items ({@link Items}) where Forge's {@code RenderItem} draws an item's render passes ({@code Item.getIcon})
 * and a dropped item's glint ({@code ItemStack.hasEffect(pass)}, in its {@code renderDroppedItem}).
 */
@Mixin(RenderItem.class)
public abstract class RenderItemCitForgeMixin {
    private static final String PASS_ICON = "Lnet/minecraft/item/Item;getIcon(Lnet/minecraft/item/ItemStack;I)Lnet/minecraft/util/IIcon;";

    @WrapOperation(method = "doRender(Lnet/minecraft/entity/item/EntityItem;DDDFF)V", at = @At(value = "INVOKE", target = PASS_ICON, remap = false))
    private IIcon ichor$droppedIcon(Item item, ItemStack stack, int pass, Operation<IIcon> original) {
        return Items.icon(stack, pass, null, original.call(item, stack, pass));
    }

    /** Forge's {@code renderItemIntoGUI} with one more parameter, which takes the body over and keeps its source name. */
    @WrapOperation(method = "renderItemIntoGUI", remap = false, at = @At(value = "INVOKE", target = PASS_ICON))
    private IIcon ichor$guiIcon(Item item, ItemStack stack, int pass, Operation<IIcon> original) {
        return Items.icon(stack, pass, null, original.call(item, stack, pass));
    }

    @WrapOperation(method = "renderDroppedItem", remap = false, at = @At(value = "INVOKE", target = "Lnet/minecraft/item/ItemStack;hasEffect(I)Z"))
    private boolean ichor$droppedGlint(ItemStack stack, int pass, Operation<Boolean> original, @Local(argsOnly = true) IIcon icon) {
        return original.call(stack, pass) && !Items.glint2D(stack, icon);
    }
}
