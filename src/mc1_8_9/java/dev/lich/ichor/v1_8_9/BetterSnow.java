package dev.lich.ichor.v1_8_9;

import dev.lich.ichor.options.Options;
import net.minecraft.block.BlockBush;
import net.minecraft.block.BlockFence;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.BlockFlowerPot;
import net.minecraft.block.BlockPane;
import net.minecraft.block.BlockReed;
import net.minecraft.block.BlockWall;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.init.Blocks;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.world.IBlockAccess;

/**
 * Better Snow on 1.8.9: a layer of snow under fences, walls, panes, plants and flower pots that stand on solid ground
 * next to snow, drawn before the block itself and into the same layer of the chunk ({@code BlockRendererDispatcherMixin},
 * at the start of {@code renderBlock}). Snow can't lie in the block's own space, so the game leaves a bare patch there.
 */
public final class BetterSnow {
    private static final ClassValue<Boolean> SNOWABLE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return BlockBush.class.isAssignableFrom(type) || BlockFence.class.isAssignableFrom(type)
                    || BlockFenceGate.class.isAssignableFrom(type) || BlockWall.class.isAssignableFrom(type)
                    || BlockPane.class.isAssignableFrom(type) || BlockReed.class.isAssignableFrom(type)
                    || BlockFlowerPot.class.isAssignableFrom(type);
        }
    };
    private static final EnumFacing[] HORIZONTALS = EnumFacing.Plane.HORIZONTAL.facings();

    private BetterSnow() {
    }

    public static void draw(BlockRendererDispatcher dispatcher, IBlockState state, BlockPos pos, IBlockAccess world,
                            WorldRenderer buffer) {
        if (!Options.BETTER_SNOW.on() || !SNOWABLE.get(state.getBlock().getClass())
                || !world.getBlockState(pos.down()).getBlock().isOpaqueCube()) {
            return;
        }
        for (EnumFacing facing : HORIZONTALS) {
            if (world.getBlockState(pos.offset(facing)).getBlock() == Blocks.snow_layer) {
                // The lowest snow layer's model, through the renderModel that doesn't call setBlockBoundsBasedOnState
                // (which would read the block here as snow).
                IBlockState snow = Blocks.snow_layer.getDefaultState();
                dispatcher.getBlockModelRenderer().renderModel(world,
                        dispatcher.getBlockModelShapes().getModelForState(snow), snow, pos, buffer, true);
                return;
            }
        }
    }
}
