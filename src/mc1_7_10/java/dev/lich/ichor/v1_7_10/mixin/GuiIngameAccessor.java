package dev.lich.ichor.v1_7_10.mixin;

import net.minecraft.client.gui.GuiIngame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The HUD's vignette (private), drawn in every frame while HUD Frame Rate shows the HUD's image. */
@Mixin(GuiIngame.class)
public interface GuiIngameAccessor {
    @Invoker("renderVignette")
    void ichor$renderVignette(float brightness, int width, int height);
}
