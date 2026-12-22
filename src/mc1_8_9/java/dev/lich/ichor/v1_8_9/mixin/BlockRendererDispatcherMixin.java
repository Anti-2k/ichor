package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.v1_8_9.BetterGrass;
import dev.lich.ichor.v1_8_9.BetterSnow;
import dev.lich.ichor.v1_8_9.chunk.Builds;
import dev.lich.ichor.v1_8_9.pack.Colors;
import dev.lich.ichor.v1_8_9.pack.ConnectedTextures;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BlockFluidRenderer;
import net.minecraft.client.renderer.BlockModelRenderer;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.util.BlockPos;
import net.minecraft.world.IBlockAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Better Grass ({@link BetterGrass}), connected textures ({@link ConnectedTextures}), resource packs' block colours
 * ({@link Colors}) and Better Snow ({@link BetterSnow}) for the blocks of the chunks, the mod's mesher for their
 * models ({@link Builds}), and liquids under the surface skipped ({@link Builds#liquidShows}).
 */
@Mixin(BlockRendererDispatcher.class)
public abstract class BlockRendererDispatcherMixin {
    @Inject(method = "renderBlock", at = @At("HEAD"))
    private void ichor$betterSnow(IBlockState state, BlockPos pos, IBlockAccess world, WorldRenderer buffer,
                                     CallbackInfoReturnable<Boolean> cir) {
        BetterSnow.draw((BlockRendererDispatcher) (Object) this, state, pos, world, buffer);
    }

    @ModifyExpressionValue(method = "renderBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/BlockRendererDispatcher;getModelFromBlockState(Lnet/minecraft/block/state/IBlockState;Lnet/minecraft/world/IBlockAccess;Lnet/minecraft/util/BlockPos;)Lnet/minecraft/client/resources/model/IBakedModel;"))
    private IBakedModel ichor$betterGrass(IBakedModel model, @Local(argsOnly = true) IBlockState state,
                                             @Local(argsOnly = true) BlockPos pos, @Local(argsOnly = true) IBlockAccess world) {
        return Colors.model(ConnectedTextures.model(BetterGrass.model(model, state, pos, world), state, pos, world), state, pos, world);
    }

    @WrapOperation(method = "renderBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/BlockModelRenderer;renderModel(Lnet/minecraft/world/IBlockAccess;Lnet/minecraft/client/resources/model/IBakedModel;Lnet/minecraft/block/state/IBlockState;Lnet/minecraft/util/BlockPos;Lnet/minecraft/client/renderer/WorldRenderer;)Z"))
    private boolean ichor$mesher(BlockModelRenderer renderer, IBlockAccess world, IBakedModel model, IBlockState state, BlockPos pos,
                                    WorldRenderer buffer, Operation<Boolean> original) {
        return Builds.renderModel(original, renderer, world, model, state, pos, buffer);
    }

    @WrapOperation(method = "renderBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/BlockFluidRenderer;renderFluid(Lnet/minecraft/world/IBlockAccess;Lnet/minecraft/block/state/IBlockState;Lnet/minecraft/util/BlockPos;Lnet/minecraft/client/renderer/WorldRenderer;)Z"))
    private boolean ichor$liquid(BlockFluidRenderer renderer, IBlockAccess world, IBlockState state, BlockPos pos, WorldRenderer buffer,
                                    Operation<Boolean> original) {
        return Builds.liquidShows(world, state, pos) && original.call(renderer, world, state, pos, buffer);
    }
}
