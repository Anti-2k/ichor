package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.v1_8_9.pack.Panorama;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Resource packs' panoramas ({@link Panorama}): the menu's background and its gradients. */
@Mixin(GuiMainMenu.class)
public abstract class GuiMainMenuMixin extends GuiScreen {
    @Shadow
    private int panoramaTimer;

    @Shadow
    private ResourceLocation backgroundTexture;

    @Inject(method = "renderSkybox", at = @At("HEAD"), cancellable = true)
    private void ichor$panorama(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        if (Panorama.renderSkybox((GuiMainMenu) (Object) this, zLevel, panoramaTimer, backgroundTexture, partialTicks)) {
            ci.cancel();
        }
    }

    @WrapOperation(method = "drawScreen", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiMainMenu;drawGradientRect(IIIIII)V"))
    private void ichor$overlay(GuiMainMenu menu, int left, int top, int right, int bottom, int colorTop, int colorBottom,
                                  Operation<Void> original) {
        int[] colors = Panorama.gradient(colorTop, colorBottom);
        if (colors != null) {
            original.call(menu, left, top, right, bottom, colors[0], colors[1]);
        }
    }
}
