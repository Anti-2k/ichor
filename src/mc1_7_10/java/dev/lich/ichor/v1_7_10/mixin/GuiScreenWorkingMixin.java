package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lich.ichor.v1_7_10.pack.Loading;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiScreenWorking;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Resource packs' loading screen backgrounds ({@link Loading}) on the working screen, while no world is loaded. */
@Mixin(GuiScreenWorking.class)
public abstract class GuiScreenWorkingMixin extends GuiScreen {
    @WrapOperation(method = "drawScreen", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiScreenWorking;drawDefaultBackground()V"))
    private void ichor$background(GuiScreenWorking screen, Operation<Void> original) {
        if (mc.theWorld != null || !Loading.draw(width, height)) {
            original.call(screen);
        }
    }
}
