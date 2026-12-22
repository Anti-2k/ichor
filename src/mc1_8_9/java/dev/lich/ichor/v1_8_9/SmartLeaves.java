package dev.lich.ichor.v1_8_9;

import dev.lich.ichor.patch.Settings;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLeavesBase;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.world.IBlockAccess;

/**
 * Leaves: Smart on 1.8.9 ({@code BlockLeavesBaseMixin}): a leaf face towards another leaf block is left out when the
 * blocks behind that one are leaves (or solid) too, as deep as Smart Leaves Depth says, so a tree keeps its outer layers
 * of faces (two by default) and loses those deep inside, which only show through as many layers of holes.
 */
public final class SmartLeaves {
    private SmartLeaves() {
    }

    /** Whether the face {@code side} towards {@code pos} (the neighbour's position) is hidden. */
    public static boolean hidden(IBlockAccess world, BlockPos pos, EnumFacing side) {
        if (!Settings.smartLeaves() || !(world.getBlockState(pos).getBlock() instanceof BlockLeavesBase)) {
            return false;
        }
        for (int k = 1, depth = Settings.smartLeavesDepth(); k < depth; k++) {
            Block beyond = world.getBlockState(pos.offset(side, k)).getBlock();
            if (!(beyond instanceof BlockLeavesBase) && !beyond.isOpaqueCube()) {
                return false;
            }
        }
        return true;
    }
}
