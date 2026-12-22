package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.lich.ichor.patch.Settings;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import net.minecraft.client.renderer.chunk.RenderChunk;
import dev.lich.ichor.v1_8_9.Sections;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.ViewFrustum;
import net.minecraft.entity.Entity;
import net.minecraft.util.EnumWorldBlockLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * The loops over the sections drawn get only the sections they have work in ({@link Sections}). Always Defer Chunk
 * Updates.
 */
@Mixin(RenderGlobal.class)
public abstract class RenderGlobalSectionsMixin {
    @Shadow
    private ViewFrustum viewFrustum;
    @Shadow
    private WorldClient theWorld;

    /** The entities' loop (the first of renderEntities' two over the sections). */
    @ModifyExpressionValue(method = "renderEntities", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/RenderGlobal;renderInfos:Ljava/util/List;", ordinal = 0))
    private List<?> ichor$entitySections(List<?> infos) {
        return Sections.withEntities(infos, viewFrustum, theWorld);
    }

    /** The block entities' loop. */
    @ModifyExpressionValue(method = "renderEntities", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/RenderGlobal;renderInfos:Ljava/util/List;", ordinal = 1))
    private List<?> ichor$blockEntitySections(List<?> infos) {
        return Sections.withBlockEntities(infos, viewFrustum);
    }

    /** The sections next to the camera, which the game builds at once in the frame: not with Always Defer Chunk Updates. */
    @ModifyReturnValue(method = "isPositionInRenderChunk", at = @At("RETURN"))
    private boolean ichor$buildNear(boolean near) {
        return Settings.buildNearNow(near);
    }

    @Inject(method = "renderBlockLayer(Lnet/minecraft/util/EnumWorldBlockLayer;DILnet/minecraft/entity/Entity;)I", at = @At("HEAD"))
    private void ichor$layerStarted(EnumWorldBlockLayer layer, double partialTicks, int pass, Entity view,
                                       CallbackInfoReturnable<Integer> cir) {
        Sections.layerStarted();
    }

    /** Translucent Blocks Fast: the nearest sections' translucent faces not re-sorted as the camera moves. */
    @WrapOperation(method = "renderBlockLayer(Lnet/minecraft/util/EnumWorldBlockLayer;DILnet/minecraft/entity/Entity;)I", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/chunk/ChunkRenderDispatcher;updateTransparencyLater(Lnet/minecraft/client/renderer/chunk/RenderChunk;)Z"))
    private boolean ichor$resort(ChunkRenderDispatcher dispatcher, RenderChunk chunk, Operation<Boolean> original) {
        return Settings.sortTranslucent(Minecraft.getMinecraft().gameSettings.fancyGraphics) && original.call(dispatcher, chunk);
    }

    /** Every read of the list in renderBlockLayer: the translucent sort's loop and the one that queues the sections. */
    @ModifyExpressionValue(method = "renderBlockLayer(Lnet/minecraft/util/EnumWorldBlockLayer;DILnet/minecraft/entity/Entity;)I",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/RenderGlobal;renderInfos:Ljava/util/List;"))
    private List<?> ichor$layerSections(List<?> infos, @Local(argsOnly = true) EnumWorldBlockLayer layer) {
        return Sections.withLayer(infos, viewFrustum, layer);
    }
}
