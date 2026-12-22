package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.patch.ShaderWorld;
import dev.lich.ichor.v1_7_10.ShaderPacks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.profiler.Profiler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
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
    @Unique
    private static final String SECTION = "Lnet/minecraft/profiler/Profiler;endStartSection(Ljava/lang/String;)V";

    @Shadow
    private Minecraft mc;
    @Shadow
    private double cameraZoom;

    @Shadow
    protected abstract void renderHand(float partialTicks, int pass);

    /**
     * Every section but "pick" and "center", before the world is drawn, and "frustrum" and "litParticles"
     * ({@link #ichor$frustrum}): LiteLoader's transformer, which runs after the Mixins, finds its places for its
     * mods' world drawing (VoxelMap's waypoints) by those calls right after their names, so they can't be wrapped.
     */
    @WrapOperation(method = "renderWorld(FJ)V", at = {
            @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=clear"),
            @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=camera"),
            @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=sky"),
            @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=culling"),
            @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=updatechunks"),
            @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=prepareterrain"),
            @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=terrain"),
            @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=entities"),
            @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=outline"),
            @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=destroyProgress"),
            @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=particles"),
            @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=weather"),
            @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=water"),
            @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=aboveClouds"),
            @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=hand"),
            @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=clouds")})
    private void ichor$section(Profiler profiler, String name, Operation<Void> original, @Local(argsOnly = true) float partialTicks) {
        if (ShaderPacks.handBefore(name) && cameraZoom == 1) {
            ShaderPacks.beginHand();
            renderHand(partialTicks, 0);
            ShaderPacks.endHand();
        }
        ShaderPacks.section(mc, name, partialTicks);
        original.call(profiler, name);
    }

    /** After the call, so nothing comes between it and its name (see {@link #ichor$section}). */
    @Inject(method = "renderWorld(FJ)V", at = @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=frustrum", shift = At.Shift.AFTER))
    private void ichor$frustrum(float partialTicks, long time, CallbackInfo ci) {
        ShaderPacks.section(mc, "frustrum", partialTicks);
    }

    @Inject(method = "renderWorld(FJ)V", at = @At(value = "INVOKE_STRING", target = SECTION, args = "ldc=litParticles", shift = At.Shift.AFTER))
    private void ichor$litParticles(float partialTicks, long time, CallbackInfo ci) {
        ShaderPacks.section(mc, "litParticles", partialTicks);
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
            target = "Lnet/minecraft/client/renderer/RenderGlobal;renderClouds(F)V"))
    private void ichor$clouds(RenderGlobal renderer, float partialTicks, Operation<Void> original) {
        if (ShaderWorld.beginClouds()) {
            original.call(renderer, partialTicks);
            ShaderWorld.endClouds();
        }
    }
}
