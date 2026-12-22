package dev.lich.ichor.v1_8_9.mixin;

import dev.lich.ichor.patch.HudCache;
import dev.lich.ichor.patch.Settings;
import net.minecraft.client.renderer.GlStateManager;
import dev.lich.ichor.v1_8_9.pack.Colors;
import net.minecraft.client.gui.GuiIngame;
import net.minecraft.client.gui.ScaledResolution;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The Vignette setting (vanilla's HUD and Forge's both call {@code renderVignette}), HUD Frame Rate, which draws it in
 * every frame instead of into the HUD's image (it darkens what's under it), and the XP level's colour.
 */
@Mixin(GuiIngame.class)
public abstract class GuiIngameMixin {
    /** The XP level number's colour ({@code text.xpbar}; Forge's HUD draws its own). */
    @ModifyConstant(method = "renderExpBar", constant = @Constant(intValue = 8453920))
    private int ichor$xpBarColor(int color) {
        return Colors.xpBar(color);
    }

    @Inject(method = "renderVignette", at = @At("HEAD"), cancellable = true)
    private void ichor$vignette(float brightness, ScaledResolution resolution, CallbackInfo ci) {
        if (!Settings.vignette()) {
            ci.cancel();
        } else if (HudCache.deferVignette()) {
            // The blend the vignette leaves behind, which the rest of the HUD draws with.
            GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
            ci.cancel();
        }
    }
}
