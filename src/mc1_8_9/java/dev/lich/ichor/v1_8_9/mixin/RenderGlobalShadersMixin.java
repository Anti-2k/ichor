package dev.lich.ichor.v1_8_9.mixin;

import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.patch.ShaderWorld;
import dev.lich.ichor.v1_8_9.Shadows;
import net.minecraft.client.renderer.RenderGlobal;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A shader pack in the entities and the sky ({@link ShaderWorld}): what is drawn when, the horizon its sky program draws, and the chunk sections its shadow map needs. */
@Mixin(RenderGlobal.class)
public abstract class RenderGlobalShadersMixin {
    @ModifyArg(method = "renderEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/profiler/Profiler;endStartSection(Ljava/lang/String;)V"))
    private String ichor$section(String name) {
        ShaderWorld.section(name);
        return name;
    }

    /** The shadow map's time isn't the sections' ({@link Shadows#finishTime}). */
    @ModifyVariable(method = "updateChunks", at = @At("HEAD"), argsOnly = true)
    private long ichor$finishTime(long finish) {
        return Shadows.finishTime(finish);
    }

    /** The sections only the light sees are built after the camera's. */
    @Inject(method = "updateChunks", at = @At("RETURN"))
    private void ichor$shadowSections(long finish, CallbackInfo ci) {
        Shadows.build((RenderGlobal) (Object) this);
    }

    @Inject(method = "loadRenderers", at = @At("HEAD"))
    private void ichor$forgetSections(CallbackInfo ci) {
        Shadows.forget();
    }

    /** The sky's plane is about to be drawn, its colour and fog set. */
    @Inject(method = "renderSky(FI)V", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD, ordinal = 0,
            target = "Lnet/minecraft/client/renderer/RenderGlobal;vboEnabled:Z"))
    private void ichor$horizon(float partialTicks, int pass, CallbackInfo ci) {
        if (Settings.drawSkyPart(true)) {
            ShaderWorld.horizon();
        }
    }
}
