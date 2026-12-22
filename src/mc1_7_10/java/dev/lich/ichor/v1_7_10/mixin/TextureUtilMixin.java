package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.patch.Mipmaps;
import dev.lich.ichor.v1_7_10.TextureFrames;
import net.minecraft.client.renderer.texture.TextureUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** An animated sprite's frame the renderer keeps is copied by the GPU instead of uploaded ({@link TextureFrames}); mipmap levels made faster ({@link Mipmaps}). */
@Mixin(TextureUtil.class)
public abstract class TextureUtilMixin {
    @Inject(method = "uploadTextureMipmap", at = @At("HEAD"), cancellable = true)
    private static void ichor$frame(int[][] levels, int width, int height, int x, int y, boolean blur, boolean clamp, CallbackInfo ci) {
        if (TextureFrames.upload(levels, x, y, blur, clamp)) {
            ci.cancel();
        }
    }

    @Inject(method = "generateMipmapData", at = @At("HEAD"), cancellable = true)
    private static void ichor$mipmaps(int count, int width, int[][] given, CallbackInfoReturnable<int[][]> cir) {
        cir.setReturnValue(Mipmaps.generate(count, width, given));
    }
}
