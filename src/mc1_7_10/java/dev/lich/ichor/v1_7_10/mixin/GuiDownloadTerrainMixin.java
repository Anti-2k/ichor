package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.v1_7_10.pack.Loading;
import net.minecraft.client.gui.GuiDownloadTerrain;
import net.minecraft.client.gui.GuiScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Resource packs' loading screen backgrounds ({@link Loading}) while the terrain downloads. */
@Mixin(GuiDownloadTerrain.class)
public abstract class GuiDownloadTerrainMixin extends GuiScreen {
    @WrapOperation(method = "drawScreen", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiDownloadTerrain;drawBackground(I)V"))
    private void ichor$background(GuiDownloadTerrain screen, int tint, Operation<Void> original) {
        if (!Loading.draw(width, height)) {
            original.call(screen, tint);
        }
    }
}
