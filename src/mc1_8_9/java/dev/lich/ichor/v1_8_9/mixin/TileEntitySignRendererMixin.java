package dev.lich.ichor.v1_8_9.mixin;

import dev.lich.ichor.v1_8_9.Signs;
import dev.lich.ichor.v1_8_9.pack.Colors;
import net.minecraft.client.renderer.tileentity.TileEntitySignRenderer;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.util.IChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Resource packs' sign text colour ({@code text.sign}). Sign Text Distance and Fast Sign Text: the loop over a sign's lines has
 * none when {@link Signs} drew them or they're out of sight.
 */
@Mixin(TileEntitySignRenderer.class)
public abstract class TileEntitySignRendererMixin {
    @ModifyArg(method = "renderTileEntityAt(Lnet/minecraft/tileentity/TileEntitySign;DDDFI)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/FontRenderer;drawString(Ljava/lang/String;III)I"), index = 3)
    private int ichor$signText(int color) {
        return Colors.signText(color);
    }

    @Inject(method = "renderTileEntityAt(Lnet/minecraft/tileentity/TileEntitySign;DDDFI)V", at = @At("HEAD"))
    private void ichor$begin(CallbackInfo ci) {
        Signs.begin();
    }

    @Redirect(method = "renderTileEntityAt(Lnet/minecraft/tileentity/TileEntitySign;DDDFI)V", at = @At(value = "FIELD",
            target = "Lnet/minecraft/tileentity/TileEntitySign;signText:[Lnet/minecraft/util/IChatComponent;", args = "array=length", ordinal = 0))
    private int ichor$lines(IChatComponent[] text, TileEntitySign sign, double x, double y, double z, float partialTicks, int destroyStage) {
        return Signs.lines(text, sign, x, y, z);
    }
}
