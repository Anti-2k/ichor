package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.lich.ichor.v1_8_9.BakedChests;
import net.minecraft.tileentity.TileEntity;
import dev.lich.ichor.v1_8_9.Sections;
import dev.lich.ichor.v1_8_9.chunk.Builds;
import dev.lich.ichor.v1_8_9.pack.Overlays;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.chunk.ChunkCompileTaskGenerator;
import net.minecraft.client.renderer.chunk.CompiledChunk;
import net.minecraft.util.EnumWorldBlockLayer;
import net.minecraft.client.renderer.chunk.RenderChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.util.BlockPos;
import net.minecraft.world.IBlockAccess;

/**
 * The time a chunk section takes to build, for {@code ichor.debug.statsEvery} ({@link Builds}), and connected
 * textures' overlays drawn after each block ({@link Overlays}); a section's build replaced, for {@link Sections}; the
 * quads of its opaque layers put in order of the way they face, for face culling ({@link Builds#group}).
 */
@Mixin(RenderChunk.class)
public abstract class RenderChunkMixin {
    @Inject(method = "rebuildChunk", at = @At("HEAD"))
    private void ichor$started(float x, float y, float z, ChunkCompileTaskGenerator task, CallbackInfo ci) {
        Builds.started();
    }

    @WrapOperation(method = "rebuildChunk", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/BlockRendererDispatcher;renderBlock(Lnet/minecraft/block/state/IBlockState;Lnet/minecraft/util/BlockPos;Lnet/minecraft/world/IBlockAccess;Lnet/minecraft/client/renderer/WorldRenderer;)Z"))
    private boolean ichor$overlays(BlockRendererDispatcher dispatcher, IBlockState state, BlockPos pos, IBlockAccess world,
                                      WorldRenderer buffer, Operation<Boolean> original,
                                      @Local(argsOnly = true) ChunkCompileTaskGenerator task) {
        return Overlays.renderBlock(original, dispatcher, state, pos, world, buffer, (RenderChunk) (Object) this, task);
    }

    /**
     * Fast Chests: the section's region, kept as a block entity is looked up in it (the game's bytecode has no local
     * variable table, and the region's local, an IBlockAccess there, is set inside a try block: it can't be captured).
     */
    @WrapOperation(method = "rebuildChunk", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/IBlockAccess;getTileEntity(Lnet/minecraft/util/BlockPos;)Lnet/minecraft/tileentity/TileEntity;"))
    private TileEntity ichor$region(IBlockAccess region, BlockPos pos, Operation<TileEntity> original) {
        BakedChests.region(region);
        return original.call(region, pos);
    }

    /** Fast Chests: a closed chest is left out of the section's block entities, its quads drawn with its block. */
    @WrapWithCondition(method = "rebuildChunk", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/chunk/CompiledChunk;addTileEntity(Lnet/minecraft/tileentity/TileEntity;)V"))
    private boolean ichor$bakedChest(CompiledChunk compiled, TileEntity entity) {
        return !BakedChests.take(entity);
    }

    @Inject(method = {"setCompiledChunk", "stopCompileTask"}, at = @At("HEAD"))
    private void ichor$compiled(CallbackInfo ci) {
        Sections.built();
    }

    @Inject(method = "postRenderBlocks", at = @At("RETURN"))
    private void ichor$faces(EnumWorldBlockLayer layer, float x, float y, float z, WorldRenderer buffer, CompiledChunk compiled,
                                CallbackInfo ci) {
        Builds.group(layer, buffer);
    }

    @Inject(method = "rebuildChunk", at = @At("RETURN"))
    private void ichor$finished(float x, float y, float z, ChunkCompileTaskGenerator task, CallbackInfo ci) {
        Builds.finished();
    }
}
