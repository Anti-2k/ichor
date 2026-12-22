package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.v1_8_9.pack.Colors;
import net.minecraft.client.renderer.entity.layers.LayerWolfCollar;
import net.minecraft.entity.passive.EntitySheep;
import net.minecraft.item.EnumDyeColor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Resource packs' wolf collar colours ({@code collar.<dye>}). */
@Mixin(LayerWolfCollar.class)
public abstract class LayerWolfCollarMixin {
    @WrapOperation(method = "doRenderLayer(Lnet/minecraft/entity/passive/EntityWolf;FFFFFFF)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/passive/EntitySheep;getDyeRgb(Lnet/minecraft/item/EnumDyeColor;)[F"))
    private float[] ichor$collarColor(EnumDyeColor dye, Operation<float[]> original) {
        return Colors.collar(dye, original.call(dye));
    }
}
