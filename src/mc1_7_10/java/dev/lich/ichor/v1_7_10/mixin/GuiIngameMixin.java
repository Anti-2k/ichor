package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.patch.HudCache;
import dev.lich.ichor.patch.Settings;
import net.minecraft.client.gui.GuiIngame;
import net.minecraft.client.renderer.OpenGlHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The Vignette setting (vanilla's HUD and Forge's both call {@code renderVignette}), and HUD Frame Rate, which draws
 * it in every frame instead of into the HUD's image (it darkens what's under it).
 */
@Mixin(GuiIngame.class)
public abstract class GuiIngameMixin {
    @Inject(method = "renderVignette", at = @At("HEAD"), cancellable = true)
    private void ichor$vignette(float brightness, int width, int height, CallbackInfo ci) {
        if (!Settings.vignette()) {
            ci.cancel();
        } else if (HudCache.deferVignette()) {
            // The blend the vignette leaves behind, which the rest of the HUD draws with.
            OpenGlHelper.glBlendFunc(770, 771, 1, 0);
            ci.cancel();
        }
    }
}
