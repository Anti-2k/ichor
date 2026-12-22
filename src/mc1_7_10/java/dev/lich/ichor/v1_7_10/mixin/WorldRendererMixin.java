package dev.lich.ichor.v1_7_10.mixin;

import dev.lich.ichor.gl.Terrain;
import dev.lich.ichor.v1_7_10.chunk.ChunkBuilder;
import dev.lich.ichor.v1_7_10.chunk.Culling;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A section that moves drops its queued build ({@link ChunkBuilder#moved}); one the game builds itself gets its faces'
 * visibility for the culling ({@link Culling#beforeBuild}); a section's display list is compiled in the compact terrain
 * format ({@link Terrain}).
 */
@Mixin(WorldRenderer.class)
public abstract class WorldRendererMixin {
    @Inject(method = "setPosition", at = @At("HEAD"))
    private void ichor$moved(int x, int y, int z, CallbackInfo ci) {
        ChunkBuilder.moved((WorldRenderer) (Object) this, x, y, z);
    }

    @Inject(method = "postRenderBlocks", at = @At("HEAD"))
    private void ichor$terrain(int pass, EntityLivingBase view, CallbackInfo ci) {
        Terrain.begin();
    }

    @Inject(method = "postRenderBlocks", at = @At("RETURN"))
    private void ichor$terrainEnd(int pass, EntityLivingBase view, CallbackInfo ci) {
        Terrain.end();
    }

    @Inject(method = "updateRenderer", at = @At("HEAD"))
    private void ichor$visibility(EntityLivingBase view, CallbackInfo ci) {
        Culling.beforeBuild((WorldRenderer) (Object) this);
    }
}
