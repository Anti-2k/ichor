package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.lich.ichor.patch.Borderless;
import dev.lich.ichor.patch.FrameLimit;
import dev.lich.ichor.patch.Frames;
import dev.lich.ichor.v1_7_10.Lights;
import dev.lich.ichor.v1_7_10.gui.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.EntityRenderer;
import org.lwjgl.LWJGLException;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Opens the mod's video settings wherever the game (or a mod) opens its own ({@link Screens}); collects Dynamic Lights'
 * sources after each client tick ({@link Lights}); ends the renderer's frame where the window didn't swap ({@link Frames});
 * leaves out the frames the frame limits don't let through ({@link FrameLimit}), and doesn't count them in F3; and makes
 * the game's fullscreen a borderless window ({@link Borderless}).
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Shadow
    private int fpsCounter;

    @ModifyVariable(method = "displayGuiScreen", at = @At("HEAD"), argsOnly = true)
    private GuiScreen ichor$replaceScreen(GuiScreen screen) {
        return Screens.replace(screen);
    }

    @Inject(method = "func_147120_f", at = @At("TAIL"))
    private void ichor$frameEnd(CallbackInfo ci) {
        Frames.displayUpdated();
    }

    @WrapWithCondition(method = "runGameLoop", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/EntityRenderer;updateCameraAndRender(F)V"))
    private boolean ichor$drawFrame(EntityRenderer renderer, float partialTicks) {
        return FrameLimit.drawing();
    }

    @WrapWithCondition(method = "runGameLoop", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;func_147120_f()V"))
    private boolean ichor$showFrame(Minecraft minecraft) {
        return FrameLimit.display();
    }

    @Redirect(method = "runGameLoop", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;fpsCounter:I",
            opcode = Opcodes.PUTFIELD, ordinal = 0))
    private void ichor$countFrame(Minecraft minecraft, int value) {
        if (FrameLimit.drawing()) {
            fpsCounter = value;
        }
    }

    @Inject(method = "runGameLoop", at = @At("TAIL"))
    private void ichor$frameLimit(CallbackInfo ci) {
        FrameLimit.loopEnded();
    }

    /** Started with --fullscreen: the display mode is set before the game makes its window. */
    @Inject(method = "startGame", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/Display;setFullscreen(Z)V", remap = false))
    private void ichor$startBorderless(CallbackInfo ci) throws LWJGLException {
        Borderless.enter();
    }

    @Inject(method = "updateDisplayMode", at = @At("HEAD"), cancellable = true)
    private void ichor$enterBorderless(CallbackInfo ci) throws LWJGLException {
        if (Borderless.enter()) {
            ci.cancel();
        }
    }

    @Inject(method = "toggleFullscreen", at = @At("HEAD"))
    private void ichor$leaveBorderless(CallbackInfo ci) {
        Borderless.leave();
    }

    @Inject(method = "toggleFullscreen", at = @At("TAIL"))
    private void ichor$fullscreenToggled(CallbackInfo ci) {
        Borderless.toggled();
    }

    /** The game takes a fullscreen window's size as given; a borderless one can come out smaller (a window manager's panels). */
    @ModifyExpressionValue(method = "func_147120_f", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;fullscreen:Z"))
    private boolean ichor$borderlessResized(boolean fullscreen) {
        return fullscreen && !Borderless.active();
    }

    /** The game leaves fullscreen when the window loses the focus; a borderless window has no need to. */
    @ModifyExpressionValue(method = "runGameLoop", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/Display;isActive()Z", remap = false))
    private boolean ichor$stayBorderless(boolean focused) {
        return focused || Borderless.active();
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void ichor$dynamicLights(CallbackInfo ci) {
        Lights.tick((Minecraft) (Object) this);
    }
}
