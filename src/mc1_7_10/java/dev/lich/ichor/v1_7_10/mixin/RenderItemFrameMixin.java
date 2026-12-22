package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.lich.ichor.v1_7_10.ItemFrames;
import net.minecraft.client.gui.MapItemRenderer;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.tileentity.RenderItemFrame;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityItemFrame;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;
import net.minecraft.world.storage.MapData;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fast Item Frames ({@link ItemFrames}): the box from a display list, one item entity for all frames, maps drawn together. */
@Mixin(RenderItemFrame.class)
public abstract class RenderItemFrameMixin {
    @Shadow
    @Final
    private RenderBlocks field_147916_f;
    @Shadow
    private IIcon field_94147_f;

    @Inject(method = "func_147915_b", at = @At("HEAD"), cancellable = true)
    private void ichor$mapBox(EntityItemFrame frame, CallbackInfo ci) {
        if (ItemFrames.box(frame, field_147916_f, field_94147_f, true)) {
            ci.cancel();
        }
    }

    @Inject(method = "renderFrameItemAsBlock", at = @At("HEAD"), cancellable = true)
    private void ichor$box(EntityItemFrame frame, CallbackInfo ci) {
        if (ItemFrames.box(frame, field_147916_f, field_94147_f, false)) {
            ci.cancel();
        }
    }

    @WrapWithCondition(method = "func_82402_b", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/MapItemRenderer;func_148250_a(Lnet/minecraft/world/storage/MapData;Z)V"))
    private boolean ichor$map(MapItemRenderer renderer, MapData data, boolean inFrame) {
        return !ItemFrames.map(renderer, data);
    }

    @Redirect(method = "func_82402_b", at = @At(value = "NEW",
            target = "(Lnet/minecraft/world/World;DDDLnet/minecraft/item/ItemStack;)Lnet/minecraft/entity/item/EntityItem;"))
    private EntityItem ichor$item(World world, double x, double y, double z, ItemStack stack) {
        return ItemFrames.item(world, stack);
    }
}
