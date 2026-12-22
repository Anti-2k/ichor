package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.lich.ichor.v1_7_10.Clouds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.RenderGlobal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Clouds below the camera drawn before the water pass, not after it ({@link Clouds#early}): the water pass writes no
 * depth, so the game's clouds showed through glass and water in front of them.
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererCloudsMixin {
    @Shadow
    private Minecraft mc;

    @Shadow
    protected abstract void renderCloudsCheck(RenderGlobal renderGlobal, float partialTicks);

    @Shadow
    protected abstract void setupFog(int startCoords, float partialTicks);

    @Inject(method = "renderWorld(FJ)V", at = @At(value = "INVOKE_STRING",
            target = "Lnet/minecraft/profiler/Profiler;endStartSection(Ljava/lang/String;)V", args = "ldc=water"))
    private void ichor$cloudsBeforeWater(float partialTicks, long finishTime, CallbackInfo ci) {
        if (Clouds.early(mc)) {
            renderCloudsCheck(mc.renderGlobal, partialTicks);
            Clouds.afterEarly();
            setupFog(0, partialTicks);
            Clouds.translucentState(mc);
        }
    }

    @WrapWithCondition(method = "renderWorld(FJ)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/EntityRenderer;renderCloudsCheck(Lnet/minecraft/client/renderer/RenderGlobal;F)V"))
    private boolean ichor$cloudsAfterWater(EntityRenderer self, RenderGlobal renderGlobal, float partialTicks) {
        return Clouds.late();
    }
}
