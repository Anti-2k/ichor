package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.patch.ShaderWorld;
import net.minecraft.client.renderer.RenderGlobal;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A shader pack in the entities and the sky ({@link ShaderWorld}): what is drawn when, and the horizon its sky program draws. */
@Mixin(RenderGlobal.class)
public abstract class RenderGlobalShadersMixin {
    @ModifyArg(method = "renderEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/profiler/Profiler;endStartSection(Ljava/lang/String;)V"))
    private String ichor$section(String name) {
        ShaderWorld.section(name);
        return name;
    }

    /** The sky's plane is about to be drawn, its colour and fog set. */
    @Inject(method = "renderSky(F)V", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD, ordinal = 0,
            target = "Lnet/minecraft/client/renderer/RenderGlobal;glSkyList:I"))
    private void ichor$horizon(float partialTicks, CallbackInfo ci) {
        if (Settings.drawSkyPart(true)) {
            ShaderWorld.horizon();
        }
    }
}
