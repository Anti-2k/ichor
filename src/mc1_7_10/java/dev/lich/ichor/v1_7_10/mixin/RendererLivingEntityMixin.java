package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.lich.ichor.patch.Settings;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.v1_7_10.pack.Items;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Custom armor glints ({@link Items}): an enchanted armor pass whose glint is a rule's is told to the game as not
 * enchanted, and the rule's glint is drawn after the pass's model (the first draw, or the second after the overlay).
 * Name Tag Distance.
 */
@Mixin(RendererLivingEntity.class)
public abstract class RendererLivingEntityMixin {
    /** A living entity's name tag's range test: the Name Tag Distance setting. */
    @ModifyExpressionValue(method = "passSpecialRender", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/EntityLivingBase;getDistanceSqToEntity(Lnet/minecraft/entity/Entity;)D"))
    private double ichor$nameTagRange(double distanceSq) {
        return Settings.nameTagDistanceSq(distanceSq);
    }

    private static final String DO_RENDER = "doRender(Lnet/minecraft/entity/EntityLivingBase;DDDFF)V";
    private static final String RENDER = "Lnet/minecraft/client/model/ModelBase;render(Lnet/minecraft/entity/Entity;FFFFFF)V";

    @WrapOperation(method = DO_RENDER, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/RendererLivingEntity;shouldRenderPass(Lnet/minecraft/entity/EntityLivingBase;IF)I"))
    private int ichor$armorPass(RendererLivingEntity self, EntityLivingBase entity, int pass, float partialTicks, Operation<Integer> original) {
        return Items.armorPass(entity, pass, original.call(self, entity, pass, partialTicks));
    }

    @WrapOperation(method = DO_RENDER, at = @At(value = "INVOKE", target = RENDER, ordinal = 0))
    private void ichor$armorDrawn(ModelBase model, Entity entity, float limbSwing, float limbAmount, float age, float yaw, float pitch,
                                     float scale, Operation<Void> original) {
        original.call(model, entity, limbSwing, limbAmount, age, yaw, pitch, scale);
        Items.armorDrawn(model, entity, false, limbSwing, limbAmount, age, yaw, pitch, scale);
    }

    @WrapOperation(method = DO_RENDER, at = @At(value = "INVOKE", target = RENDER, ordinal = 1))
    private void ichor$overlayDrawn(ModelBase model, Entity entity, float limbSwing, float limbAmount, float age, float yaw, float pitch,
                                       float scale, Operation<Void> original) {
        original.call(model, entity, limbSwing, limbAmount, age, yaw, pitch, scale);
        Items.armorDrawn(model, entity, true, limbSwing, limbAmount, age, yaw, pitch, scale);
    }
}
