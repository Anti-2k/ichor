package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.v1_7_10.chunk.Tessellators;
import net.minecraft.client.renderer.Tessellator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.nio.Buffer;
import java.nio.ByteBuffer;

/** A chunk builder thread's Tessellator leaves the buffer it draws from alone ({@link Tessellators#clear}). */
@Mixin(Tessellator.class)
public abstract class TessellatorMixin {
    @Redirect(method = "reset", at = @At(value = "INVOKE", target = "Ljava/nio/ByteBuffer;clear()Ljava/nio/Buffer;", remap = false))
    private Buffer ichor$clear(ByteBuffer buffer) {
        return Tessellators.clear(buffer);
    }
}
