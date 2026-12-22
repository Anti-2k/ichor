package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.v1_7_10.Particles;
import net.minecraft.client.particle.EffectRenderer;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.renderer.Tessellator;

/**
 * The particle settings: a particle of a kind that is off is never added, and a layer keeps at most Particle Limit of
 * them. Particles out of view aren't drawn ({@link Particles}).
 */
@Mixin(EffectRenderer.class)
public abstract class EffectRendererMixin {
    @Inject(method = "addEffect", at = @At("HEAD"), cancellable = true)
    private void ichor$particle(EntityFX effect, CallbackInfo ci) {
        if (!Settings.particle(effect.getClass())) {
            ci.cancel();
        }
    }

    @ModifyConstant(method = "addEffect", constant = @Constant(intValue = 4000))
    private int ichor$limit(int limit) {
        return Settings.particleLimit(limit);
    }

    @Inject(method = "renderParticles", at = @At("HEAD"))
    private void ichor$begin(Entity view, float partialTicks, CallbackInfo ci) {
        Particles.begin();
    }

    @WrapWithCondition(method = "renderParticles", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/EntityFX;renderParticle(Lnet/minecraft/client/renderer/Tessellator;FFFFFF)V"))
    private boolean ichor$inView(EntityFX particle, Tessellator tessellator, float partialTicks, float x, float xz, float z, float yz, float xy) {
        return Particles.visible(particle, partialTicks);
    }

    @WrapOperation(method = "renderParticles", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/EntityFX;getBrightnessForRender(F)I"))
    private int ichor$light(EntityFX particle, float partialTicks, Operation<Integer> original) {
        return Particles.visible(particle, partialTicks) ? original.call(particle, partialTicks) : 0;
    }
}
