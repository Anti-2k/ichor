package dev.lich.ichor.v1_8_9.mixin;

import dev.lich.ichor.v1_8_9.pack.Emissive;
import net.minecraft.client.renderer.OpenGlHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The lightmap coordinates last set, which emissive textures' full-light pass puts back ({@link Emissive}). */
@Mixin(OpenGlHelper.class)
public abstract class OpenGlHelperMixin {
    @Inject(method = "setLightmapTextureCoords", at = @At("HEAD"))
    private static void ichor$lightmap(int unit, float x, float y, CallbackInfo ci) {
        Emissive.lightmap(unit, x, y);
    }
}
