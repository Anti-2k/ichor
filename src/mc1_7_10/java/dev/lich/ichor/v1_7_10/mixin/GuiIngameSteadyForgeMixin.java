package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.patch.SteadyDebug;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * F3 Update Interval on Forge's HUD ({@link SteadyDebug}): F3's lines, as {@code GuiIngameForge.renderHUDText} adds
 * them to its lists (before mods see them in the text event), swapped for the last ones worked out.
 */
@Pseudo
@Mixin(targets = "net.minecraftforge.client.GuiIngameForge", remap = false)
public abstract class GuiIngameSteadyForgeMixin {
    @ModifyArg(method = "renderHUDText(II)V", at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;add(Ljava/lang/Object;)Z"), index = 0)
    private Object ichor$line(Object line) {
        return line instanceof String text ? SteadyDebug.line(text) : line;
    }
}
