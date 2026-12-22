package dev.lich.ichor.v1_8_9.mixin;

import dev.lich.ichor.gl.Terrain;
import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.v1_8_9.chunk.Builds;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * The Chunk Builder Threads setting: the game's 2 worker threads, and the 5 vertex buffers they share. A section's
 * display list is compiled in the compact terrain format ({@link Terrain}), with its quads' faces as the builder grouped
 * them.
 */
@Mixin(ChunkRenderDispatcher.class)
public abstract class ChunkRenderDispatcherMixin {
    @ModifyConstant(method = "<init>", constant = @Constant(intValue = 2))
    private int ichor$threads(int game) {
        return Settings.builderThreads(game);
    }

    @Inject(method = "uploadDisplayList", at = @At("HEAD"))
    private void ichor$terrain(WorldRenderer buffer, int list, RenderChunk chunk, CallbackInfo ci) {
        Terrain.begin();
        Terrain.faces(Builds.faces(buffer));
    }

    @Inject(method = "uploadDisplayList", at = @At("RETURN"))
    private void ichor$terrainEnd(WorldRenderer buffer, int list, RenderChunk chunk, CallbackInfo ci) {
        Terrain.end();
    }

    @ModifyConstant(method = "<init>", constant = @Constant(intValue = 5))
    private int ichor$buffers(int game) {
        return Settings.builderBuffers(game);
    }
}
