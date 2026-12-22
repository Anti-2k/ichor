package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.patch.HudCache;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** HUD Frame Rate: a rectangle that blends with what's under it (the crosshair) left out of the HUD's image. */
@Mixin(Gui.class)
public abstract class GuiMixin {
    @Inject(method = "drawTexturedModalRect(IIIIII)V", at = @At("HEAD"), cancellable = true)
    private void ichor$deferRect(int x, int y, int u, int v, int width, int height, CallbackInfo ci) {
        if (HudCache.defer(this, x, y, u, v, width, height)) {
            ci.cancel();
        }
    }
}
