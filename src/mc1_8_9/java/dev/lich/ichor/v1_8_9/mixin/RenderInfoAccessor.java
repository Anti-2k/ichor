package dev.lich.ichor.v1_8_9.mixin;

import net.minecraft.client.renderer.chunk.RenderChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The section of one of {@code RenderGlobal}'s drawn sections ({@code renderInfos}), whose class isn't public. */
@Mixin(targets = "net.minecraft.client.renderer.RenderGlobal$ContainerLocalRenderInformation")
public interface RenderInfoAccessor {
    @Accessor("renderChunk")
    RenderChunk ichor$renderChunk();
}
