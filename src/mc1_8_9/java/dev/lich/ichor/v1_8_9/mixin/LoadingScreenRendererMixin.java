package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.v1_8_9.pack.Loading;
import net.minecraft.client.LoadingScreenRenderer;
import net.minecraft.client.renderer.Tessellator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Resource packs' loading screen backgrounds ({@link Loading}) in place of the loading progress screen's dirt. */
@Mixin(LoadingScreenRenderer.class)
public abstract class LoadingScreenRendererMixin {
    @WrapOperation(method = "setLoadingProgress", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/Tessellator;draw()V", ordinal = 0))
    private void ichor$background(Tessellator tessellator, Operation<Void> original) {
        if (Loading.progress(tessellator)) {
            original.call(tessellator);
        }
    }
}
