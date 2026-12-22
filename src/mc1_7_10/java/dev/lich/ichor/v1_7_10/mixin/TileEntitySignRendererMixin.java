package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.v1_7_10.Signs;
import net.minecraft.client.renderer.tileentity.TileEntitySignRenderer;
import net.minecraft.tileentity.TileEntitySign;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sign Text Distance and Fast Sign Text: the loop over a sign's lines has none when {@link Signs} drew them or they're out of sight. */
@Mixin(TileEntitySignRenderer.class)
public abstract class TileEntitySignRendererMixin {
    @Inject(method = "renderTileEntityAt(Lnet/minecraft/tileentity/TileEntitySign;DDDF)V", at = @At("HEAD"))
    private void ichor$begin(CallbackInfo ci) {
        Signs.begin();
    }

    @Redirect(method = "renderTileEntityAt(Lnet/minecraft/tileentity/TileEntitySign;DDDF)V", at = @At(value = "FIELD",
            target = "Lnet/minecraft/tileentity/TileEntitySign;signText:[Ljava/lang/String;", args = "array=length", ordinal = 0))
    private int ichor$lines(String[] text, TileEntitySign sign, double x, double y, double z, float partialTicks) {
        return Signs.lines(text, sign, x, y, z);
    }
}
