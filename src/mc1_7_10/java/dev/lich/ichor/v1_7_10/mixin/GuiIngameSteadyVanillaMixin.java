package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.patch.SteadyDebug;
import net.minecraft.client.gui.GuiIngame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Slice;

/**
 * F3 Update Interval on vanilla's HUD ({@link SteadyDebug}): F3's lines, which it makes where it draws them (and
 * measures, for the right-hand ones), swapped for the last ones worked out. Forge draws F3 in a method of its own.
 */
@Mixin(GuiIngame.class)
public abstract class GuiIngameSteadyVanillaMixin {
    private static final String METHOD = "renderGameOverlay";

    @ModifyArg(method = METHOD, slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=debug"),
            to = @At(value = "CONSTANT", args = "stringValue=overlayMessage")), at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/FontRenderer;drawStringWithShadow(Ljava/lang/String;III)I"), index = 0, require = 5)
    private String ichor$leftLine(String line) {
        return SteadyDebug.line(line);
    }

    @ModifyArg(method = METHOD, slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=debug"),
            to = @At(value = "CONSTANT", args = "stringValue=overlayMessage")), at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/FontRenderer;getStringWidth(Ljava/lang/String;)I"), index = 0, require = 2)
    private String ichor$measured(String line) {
        return SteadyDebug.line(line);
    }

    @ModifyArg(method = METHOD, slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=debug"),
            to = @At(value = "CONSTANT", args = "stringValue=overlayMessage")), at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiIngame;drawString(Lnet/minecraft/client/gui/FontRenderer;Ljava/lang/String;III)V"),
            index = 1, require = 8)
    private String ichor$line(String line) {
        return SteadyDebug.line(line);
    }
}
