package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.patch.ShaderWorld;
import dev.lich.ichor.v1_8_9.ShaderPacks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.profiler.Profiler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A shader pack in the world renderer ({@link ShaderPacks}): each part of the world announced by its profiler section,
 * the hand drawn before the weather and the water, so that the pack's passes see it, and what covers the view after
 * them, where the game draws both.
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererShadersMixin {
    @Shadow
    private Minecraft mc;
    @Shadow
    private boolean renderHand;

    @Shadow
    protected abstract void renderHand(float partialTicks, int pass);

    @WrapOperation(method = "renderWorldPass", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/profiler/Profiler;endStartSection(Ljava/lang/String;)V"))
    private void ichor$section(Profiler profiler, String name, Operation<Void> original, @Local(argsOnly = true) float partialTicks,
                                  @Local(argsOnly = true) int pass) {
        if (ShaderPacks.handBefore(name) && renderHand) {
            ShaderPacks.beginHand();
            renderHand(partialTicks, pass);
            ShaderPacks.endHand();
        }
        ShaderPacks.section(mc, name, partialTicks);
        original.call(profiler, name);
    }

    @Inject(method = "renderHand(FI)V", at = @At(value = "INVOKE", target = "Lorg/lwjgl/util/glu/Project;gluPerspective(FFFF)V", remap = false))
    private void ichor$handProjection(float partialTicks, int pass, CallbackInfo ci) {
        ShaderWorld.handProjection();
    }

    @WrapWithCondition(method = "renderHand(FI)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemRenderer;renderItemInFirstPerson(F)V"))
    private boolean ichor$handItem(ItemRenderer renderer, float partialTicks) {
        return ShaderWorld.drawHandItem();
    }

    @WrapWithCondition(method = "renderHand(FI)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemRenderer;renderOverlays(F)V"))
    private boolean ichor$overlays(ItemRenderer renderer, float partialTicks) {
        return ShaderWorld.drawOverlays();
    }

    @WrapOperation(method = "renderCloudsCheck", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/RenderGlobal;renderClouds(FI)V"))
    private void ichor$clouds(RenderGlobal renderer, float partialTicks, int pass, Operation<Void> original) {
        if (ShaderWorld.beginClouds()) {
            original.call(renderer, partialTicks, pass);
            ShaderWorld.endClouds();
        }
    }
}
