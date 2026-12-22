package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.v1_8_9.pack.Items;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.client.renderer.entity.layers.LayerArmorBase;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Custom armor textures and armor glints ({@link Items}). The game's and Forge's armor layers bind the same way. */
@Mixin(LayerArmorBase.class)
public abstract class LayerArmorBaseMixin {
    private static final String BIND = "Lnet/minecraft/client/renderer/entity/RendererLivingEntity;bindTexture(Lnet/minecraft/util/ResourceLocation;)V";

    @WrapOperation(method = "renderLayer", at = @At(value = "INVOKE", target = BIND, ordinal = 0))
    private void ichor$armor(RendererLivingEntity<?> renderer, ResourceLocation texture, Operation<Void> original,
                                @Local(argsOnly = true) EntityLivingBase entity, @Local(argsOnly = true) int slot) {
        original.call(renderer, Items.armorTexture(entity, slot, false, texture));
    }

    @WrapOperation(method = "renderLayer", at = @At(value = "INVOKE", target = BIND, ordinal = 1))
    private void ichor$armorOverlay(RendererLivingEntity<?> renderer, ResourceLocation texture, Operation<Void> original,
                                       @Local(argsOnly = true) EntityLivingBase entity, @Local(argsOnly = true) int slot) {
        original.call(renderer, Items.armorTexture(entity, slot, true, texture));
    }

    @WrapWithCondition(method = "renderLayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/layers/LayerArmorBase;renderGlint(Lnet/minecraft/entity/EntityLivingBase;Lnet/minecraft/client/model/ModelBase;FFFFFFF)V"))
    private boolean ichor$glint(LayerArmorBase<?> self, EntityLivingBase entity, ModelBase model, float limbSwing, float limbAmount,
                                   float partialTicks, float age, float yaw, float pitch, float scale, @Local(argsOnly = true) int slot) {
        return !Items.armorGlint(entity, slot, model, limbSwing, limbAmount, age, yaw, pitch, scale);
    }
}
