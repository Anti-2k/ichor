package dev.lich.ichor.v1_8_9.mixin;

import dev.lich.ichor.v1_8_9.pack.Items;
import net.minecraft.client.renderer.ItemModelMesher;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A custom item's model ({@code model=}, {@link Items}) wherever the game asks for a stack's model. */
@Mixin(ItemModelMesher.class)
public abstract class ItemModelMesherMixin {
    @Inject(method = "getItemModel(Lnet/minecraft/item/ItemStack;)Lnet/minecraft/client/resources/model/IBakedModel;", at = @At("RETURN"), cancellable = true)
    private void ichor$customModel(ItemStack stack, CallbackInfoReturnable<IBakedModel> cir) {
        IBakedModel model = cir.getReturnValue();
        IBakedModel custom = Items.fullModel(stack, model);
        if (custom != model) {
            cir.setReturnValue(custom);
        }
    }
}
