package dev.lich.ichor.v1_8_9.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lich.ichor.v1_8_9.pack.Colors;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BlockFluidRenderer;
import net.minecraft.util.BlockPos;
import net.minecraft.world.IBlockAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Resource packs' water colours (and per-block colour maps of liquids), {@link Colors#fluid}. */
@Mixin(BlockFluidRenderer.class)
public abstract class BlockFluidRendererMixin {
    @WrapOperation(method = "renderFluid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/block/BlockLiquid;colorMultiplier(Lnet/minecraft/world/IBlockAccess;Lnet/minecraft/util/BlockPos;)I"))
    private int ichor$fluidColor(BlockLiquid block, IBlockAccess world, BlockPos pos, Operation<Integer> original,
                                    @Local(argsOnly = true) IBlockState state) {
        return Colors.fluid(original.call(block, world, pos), world, state, pos);
    }
}
