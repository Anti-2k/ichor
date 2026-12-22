package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.v1_7_10.pack.Loading;
import net.minecraft.client.LoadingScreenRenderer;
import net.minecraft.client.renderer.Tessellator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Resource packs' loading screen backgrounds ({@link Loading}) in place of the loading progress screen's dirt. */
@Mixin(LoadingScreenRenderer.class)
public abstract class LoadingScreenRendererMixin {
    @WrapOperation(method = "setLoadingProgress", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/Tessellator;draw()I", ordinal = 0))
    private int ichor$background(Tessellator tessellator, Operation<Integer> original) {
        return Loading.progress(tessellator) ? original.call(tessellator) : 0;
    }
}
