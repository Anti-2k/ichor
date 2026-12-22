package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.options.Options;
import net.minecraft.block.Block;
import net.minecraft.block.BlockBush;
import net.minecraft.block.BlockFence;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.BlockFlowerPot;
import net.minecraft.block.BlockPane;
import net.minecraft.block.BlockReed;
import net.minecraft.block.BlockWall;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.init.Blocks;
import net.minecraft.world.IBlockAccess;

/**
 * Better Snow on 1.7.10: a layer of snow under fences, walls, panes, plants and flower pots that stand on solid ground
 * next to snow, drawn before the block itself ({@code RenderBlocksMixin}, at the start of
 * {@code renderBlockByRenderType}). Snow can't lie in the block's own space, so the game leaves a bare patch there.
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

    private BetterSnow() {
    }

    public static void draw(RenderBlocks renderer, Block block, int x, int y, int z) {
        IBlockAccess world = renderer.blockAccess;
        if (!Options.BETTER_SNOW.on() || world == null || renderer.hasOverrideBlockTexture() || !SNOWABLE.get(block.getClass())
                || !world.getBlock(x, y - 1, z).isOpaqueCube()) {
            return;
        }
        if (world.getBlock(x - 1, y, z) == Blocks.snow_layer || world.getBlock(x + 1, y, z) == Blocks.snow_layer
                || world.getBlock(x, y, z - 1) == Blocks.snow_layer || world.getBlock(x, y, z + 1) == Blocks.snow_layer) {
            // The lowest snow layer, without setBlockBoundsBasedOnState: that would read the block here as snow, and
            // its bounds are shared with the chunk builder's other threads. renderBlockByRenderType sets the block's
            // own bounds again afterwards.
            renderer.setRenderBounds(0.0, 0.0, 0.0, 1.0, 0.125, 1.0);
            renderer.renderStandardBlock(Blocks.snow_layer, x, y, z);
        }
    }
}
