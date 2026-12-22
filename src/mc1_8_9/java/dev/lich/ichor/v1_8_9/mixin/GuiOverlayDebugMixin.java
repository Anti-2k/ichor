package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.lich.ichor.patch.SteadyDebug;
import net.minecraft.client.gui.GuiOverlayDebug;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * F3 Update Interval ({@link SteadyDebug}): F3's two lists kept between the times they're worked out. Forge's F3
 * (its subclass) asks the same two methods.
 */
@Mixin(GuiOverlayDebug.class)
public abstract class GuiOverlayDebugMixin {
    @Inject(method = "call", at = @At("HEAD"), cancellable = true)
    private void ichor$keptLeft(CallbackInfoReturnable<List<String>> cir) {
        List<String> kept = SteadyDebug.left();
        if (kept != null) {
            cir.setReturnValue(kept);
        }
    }

    @ModifyReturnValue(method = "call", at = @At("RETURN"))
    private List<String> ichor$left(List<String> made) {
        return SteadyDebug.left(made);
    }

    @Inject(method = "getDebugInfoRight", at = @At("HEAD"), cancellable = true)
    private void ichor$keptRight(CallbackInfoReturnable<List<String>> cir) {
        List<String> kept = SteadyDebug.right();
        if (kept != null) {
            cir.setReturnValue(kept);
        }
    }

    @ModifyReturnValue(method = "getDebugInfoRight", at = @At("RETURN"))
    private List<String> ichor$right(List<String> made) {
        return SteadyDebug.right(made);
    }
}
