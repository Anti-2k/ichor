package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.v1_7_10.pack.Items;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A held item's icon ({@code getItemIcon}, a player's with the bow's and rod's states), a custom item's
 * ({@link Items}). Drawing only: the icon is asked for by the renderers.
 */
@Mixin({EntityLivingBase.class, EntityPlayer.class})
public abstract class ItemIconMixin {
    @Inject(method = "getItemIcon", at = @At("RETURN"), cancellable = true)
    private void ichor$icon(ItemStack stack, int pass, CallbackInfoReturnable<IIcon> cir) {
        IIcon icon = cir.getReturnValue();
        IIcon custom = Items.icon(stack, pass, (EntityLivingBase) (Object) this, icon);
        if (custom != icon) {
            cir.setReturnValue(custom);
        }
    }
}
