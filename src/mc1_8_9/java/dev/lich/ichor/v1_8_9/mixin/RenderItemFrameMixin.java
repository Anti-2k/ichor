package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.v1_8_9.ItemFrames;
import net.minecraft.client.gui.MapItemRenderer;
import net.minecraft.client.renderer.BlockModelRenderer;
import net.minecraft.client.renderer.tileentity.RenderItemFrame;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraft.world.storage.MapData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Fast Item Frames ({@link ItemFrames}): the model from a display list, one item entity for all frames, maps drawn together. */
@Mixin(RenderItemFrame.class)
public abstract class RenderItemFrameMixin {
    @WrapOperation(method = "doRender(Lnet/minecraft/entity/item/EntityItemFrame;DDDFF)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/BlockModelRenderer;renderModelBrightnessColor(Lnet/minecraft/client/resources/model/IBakedModel;FFFF)V"))
    private void ichor$model(BlockModelRenderer renderer, IBakedModel model, float brightness, float red, float green, float blue, Operation<Void> original) {
        ItemFrames.model(model, () -> original.call(renderer, model, brightness, red, green, blue));
    }

    @WrapWithCondition(method = "renderItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/MapItemRenderer;renderMap(Lnet/minecraft/world/storage/MapData;Z)V"))
    private boolean ichor$map(MapItemRenderer renderer, MapData data, boolean inFrame) {
        return !ItemFrames.map(renderer, data);
    }

    @Redirect(method = "renderItem", at = @At(value = "NEW",
            target = "(Lnet/minecraft/world/World;DDDLnet/minecraft/item/ItemStack;)Lnet/minecraft/entity/item/EntityItem;"))
    private EntityItem ichor$item(World world, double x, double y, double z, ItemStack stack) {
        return ItemFrames.item(world, stack);
    }
}
