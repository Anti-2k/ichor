package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.v1_8_9.pack.Colors;
import dev.lich.ichor.v1_8_9.pack.Emissive;
import dev.lich.ichor.v1_8_9.pack.Items;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Resource packs' spawn egg colours and durability bar colours ({@link Colors}), items' emissive quads ({@link Emissive}),
 * and custom item textures and enchantment glints ({@link Items}).
 */
@Mixin(RenderItem.class)
public abstract class RenderItemMixin {
    private static final String RENDER_ITEM = "renderItem(Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/resources/model/IBakedModel;)V";

    /** The model drawn after the camera transforms of the game's: a custom item texture's. */
    @ModifyVariable(method = RENDER_ITEM, at = @At("HEAD"), argsOnly = true)
    private IBakedModel ichor$textureModel(IBakedModel model, @Local(argsOnly = true) ItemStack stack) {
        return Items.textureModel(stack, model);
    }

    @WrapWithCondition(method = RENDER_ITEM, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/RenderItem;renderEffect(Lnet/minecraft/client/resources/model/IBakedModel;)V"))
    private boolean ichor$glint(RenderItem self, IBakedModel model, @Local(argsOnly = true) ItemStack stack) {
        return !Items.glint(self, stack, model);
    }

    @Inject(method = "renderItemModelForEntity", at = @At("HEAD"))
    private void ichor$heldStarted(ItemStack stack, EntityLivingBase entity, ItemCameraTransforms.TransformType transform, CallbackInfo ci) {
        Items.entityStarted(stack, entity);
    }

    @Inject(method = "renderItemModelForEntity", at = @At("RETURN"))
    private void ichor$heldDone(ItemStack stack, EntityLivingBase entity, ItemCameraTransforms.TransformType transform, CallbackInfo ci) {
        Items.entityDone();
    }

    @WrapOperation(method = RENDER_ITEM, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/RenderItem;renderModel(Lnet/minecraft/client/resources/model/IBakedModel;Lnet/minecraft/item/ItemStack;)V"))
    private void ichor$emissive(RenderItem self, IBakedModel model, ItemStack stack, Operation<Void> original) {
        original.call(self, model, stack);
        Emissive.item(self, model, stack);
    }

    @WrapOperation(method = "renderQuads", at = @At(value = "INVOKE", target = "Lnet/minecraft/item/Item;getColorFromItemStack(Lnet/minecraft/item/ItemStack;I)I"))
    private int ichor$itemColor(Item item, ItemStack stack, int tint, Operation<Integer> original) {
        return Colors.itemColor(stack, tint, original.call(item, stack, tint));
    }

    /** The bar itself (the third draw), in the colour {@code durability.png} has for its green. */
    @WrapOperation(method = "renderItemOverlayIntoGUI", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/RenderItem;draw(Lnet/minecraft/client/renderer/WorldRenderer;IIIIIIII)V", ordinal = 2))
    private void ichor$durability(RenderItem self, WorldRenderer buffer, int x, int y, int width, int height, int r, int g, int b, int a,
                                     Operation<Void> original) {
        int color = Colors.durability(g);
        if (color >= 0) {
            original.call(self, buffer, x, y, width, height, color >> 16 & 255, color >> 8 & 255, color & 255, a);
        } else {
            original.call(self, buffer, x, y, width, height, r, g, b, a);
        }
    }
}
