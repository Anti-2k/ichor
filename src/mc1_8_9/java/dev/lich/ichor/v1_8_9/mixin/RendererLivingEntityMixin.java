package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.lich.ichor.patch.Settings;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.v1_8_9.pack.Cem;
import dev.lich.ichor.v1_8_9.pack.Emissive;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.client.renderer.entity.layers.LayerRenderer;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Emissive textures ({@link Emissive}): a living entity's model and each of its layers drawn twice where they have
 * some. Custom entity models ({@link Cem}): what the model is drawn with, for their animations, and the eyes layers.
 * Name Tag Distance.
 */
@Mixin(RendererLivingEntity.class)
public abstract class RendererLivingEntityMixin {
    /** A living entity's name tag's range test: the Name Tag Distance setting. */
    @ModifyExpressionValue(method = "renderName(Lnet/minecraft/entity/EntityLivingBase;DDD)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/EntityLivingBase;getDistanceSqToEntity(Lnet/minecraft/entity/Entity;)D"))
    private double ichor$nameTagRange(double distanceSq) {
        return Settings.nameTagDistanceSq(distanceSq);
    }

    @WrapOperation(method = "doRender(Lnet/minecraft/entity/EntityLivingBase;DDDFF)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/RendererLivingEntity;renderModel(Lnet/minecraft/entity/EntityLivingBase;FFFFFF)V"))
    private void ichor$model(RendererLivingEntity<?> renderer, EntityLivingBase entity, float limbSwing, float limbAmount, float age,
                                float yaw, float pitch, float scale, Operation<Void> original,
                                @Local(argsOnly = true, ordinal = 1) float partialTicks) {
        Cem.living(entity, limbSwing, limbAmount, age, yaw, pitch, scale, partialTicks);
        Emissive.twice(() -> original.call(renderer, entity, limbSwing, limbAmount, age, yaw, pitch, scale));
    }

    @Inject(method = "doRender(Lnet/minecraft/entity/EntityLivingBase;DDDFF)V", at = @At("RETURN"))
    private void ichor$drawn(CallbackInfo ci) {
        Cem.livingDone();
    }

    @WrapOperation(method = "renderLayers", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/layers/LayerRenderer;doRenderLayer(Lnet/minecraft/entity/EntityLivingBase;FFFFFFF)V"))
    private void ichor$layer(LayerRenderer<?> layer, EntityLivingBase entity, float limbSwing, float limbAmount, float partialTicks,
                                float age, float yaw, float pitch, float scale, Operation<Void> original) {
        boolean eyes = Cem.eyesLayer(layer);
        if (eyes) {
            Cem.eyes(true);
        }
        try {
            Emissive.twice(() -> original.call(layer, entity, limbSwing, limbAmount, partialTicks, age, yaw, pitch, scale));
        } finally {
            if (eyes) {
                Cem.eyes(false);
            }
        }
    }
}
