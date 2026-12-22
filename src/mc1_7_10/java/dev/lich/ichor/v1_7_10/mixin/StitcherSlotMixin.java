package dev.lich.ichor.v1_7_10.mixin;

import net.minecraft.client.renderer.texture.Stitcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A part of an atlas that had no room for a sprite says so at once for every later one at least as large: room only ever
 * gets less, so the answer would be the same. The game looks through every place taken already for each sprite, so an
 * atlas took time by the square of its sprites (a modpack's 15000 several seconds). The layout is the game's.
 */
@Mixin(Stitcher.Slot.class)
public abstract class StitcherSlotMixin {
    @Unique
    private int ichor$refusedWidth = Integer.MAX_VALUE;
    @Unique
    private int ichor$refusedHeight = Integer.MAX_VALUE;

    @Inject(method = "addSlot", at = @At("HEAD"), cancellable = true)
    private void ichor$refuse(Stitcher.Holder holder, CallbackInfoReturnable<Boolean> cir) {
        if (holder.getWidth() >= ichor$refusedWidth && holder.getHeight() >= ichor$refusedHeight) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "addSlot", at = @At("RETURN"))
    private void ichor$refused(Stitcher.Holder holder, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ()) {
            ichor$refusedWidth = holder.getWidth();
            ichor$refusedHeight = holder.getHeight();
        }
    }
}
