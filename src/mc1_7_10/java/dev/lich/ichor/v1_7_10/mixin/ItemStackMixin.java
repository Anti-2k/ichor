package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.v1_7_10.pack.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A stack's icon ({@code getIconIndex}, what the GUI and dropped items draw), a custom item's ({@link Items}). */
@Mixin(ItemStack.class)
public abstract class ItemStackMixin {
    @Inject(method = "getIconIndex", at = @At("RETURN"), cancellable = true)
    private void ichor$icon(CallbackInfoReturnable<IIcon> cir) {
        IIcon icon = cir.getReturnValue();
        IIcon custom = Items.icon((ItemStack) (Object) this, 0, null, icon);
        if (custom != icon) {
            cir.setReturnValue(custom);
        }
    }
}
