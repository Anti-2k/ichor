package dev.lich.ichor.v1_7_10.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.lich.ichor.v1_7_10.chunk.ChunkBuilder;
import dev.lich.ichor.v1_7_10.chunk.Culling;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import dev.lich.ichor.patch.Settings;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Chunk sections built and their translucent faces re-sorted on worker threads ({@link ChunkBuilder}): queued where the
 * game builds or sorts them, compiled when done.
 * The sections drawn are the ones the camera can see into ({@link Culling}), in place of the game's frustum test.
 */
@Mixin(RenderGlobal.class)
public abstract class RenderGlobalChunksMixin {
    @Shadow
    private List<WorldRenderer> worldRenderersToUpdate;

    /** Display lists and occlusion queries for Render Distance 32: the game makes them for 16 chunks ({@link Settings#sectionsAcross}). */
    @ModifyConstant(method = "<init>", constant = @Constant(intValue = 34))
    private int ichor$sectionsAcross(int game) {
        return Settings.sectionsAcross(game);
    }

    @Inject(method = "updateRenderers", at = @At("HEAD"), cancellable = true)
    private void ichor$update(EntityLivingBase view, boolean all, CallbackInfoReturnable<Boolean> cir) {
        if (ChunkBuilder.threaded()) {
            cir.setReturnValue(ChunkBuilder.updateRenderers(worldRenderersToUpdate, view));
        }
    }

    @Redirect(method = "updateRenderers", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/WorldRenderer;updateRenderer(Lnet/minecraft/entity/EntityLivingBase;)V"))
    private void ichor$build(WorldRenderer renderer, EntityLivingBase view) {
        ChunkBuilder.update(renderer, view);
    }

    @Redirect(method = "sortAndRender", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/WorldRenderer;updateRendererSort(Lnet/minecraft/entity/EntityLivingBase;)V"))
    private void ichor$resort(WorldRenderer renderer, EntityLivingBase view) {
        ChunkBuilder.resort(renderer, view);
    }

    @Inject(method = "loadRenderers", at = @At("HEAD"))
    private void ichor$reset(CallbackInfo ci) {
        ChunkBuilder.reset();
    }

    @Inject(method = "loadRenderers", at = @At("TAIL"))
    private void ichor$resetCulling(CallbackInfo ci) {
        Culling.reset((RenderGlobal) (Object) this);
    }

    @Inject(method = "clipRenderersByFrustum", at = @At("HEAD"), cancellable = true)
    private void ichor$clip(ICamera camera, float partialTicks, CallbackInfo ci) {
        if (Culling.clip((RenderGlobal) (Object) this, camera, partialTicks)) {
            ci.cancel();
        }
    }

    @Inject(method = "renderSortedRenderers", at = @At("HEAD"), cancellable = true)
    private void ichor$render(int start, int end, int pass, double partialTicks, CallbackInfoReturnable<Integer> cir) {
        int drawn = Culling.render((RenderGlobal) (Object) this, pass, partialTicks);
        if (drawn >= 0) {
            cir.setReturnValue(drawn);
        }
    }

    @ModifyExpressionValue(method = "sortAndRender", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/RenderGlobal;occlusionEnabled:Z"))
    private boolean ichor$occlusionQueries(boolean enabled) {
        return Culling.vanillaOcclusion(enabled);
    }
}
