package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.patch.Settings;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLeavesBase;
import net.minecraft.world.IBlockAccess;

/**
 * Leaves: Smart on 1.7.10 ({@code BlockLeavesBaseMixin}): a leaf face towards another leaf block is left out when the
 * blocks behind that one are leaves (or solid) too, as deep as Smart Leaves Depth says, so a tree keeps its outer layers
 * of faces (two by default) and loses those deep inside, which only show through as many layers of holes.
 */
public final class SmartLeaves {
    private SmartLeaves() {
    }

    /** Whether the face {@code side} towards x, y, z (the neighbour's position) is hidden. */
    public static boolean hidden(IBlockAccess world, int x, int y, int z, int side) {
        if (!Settings.smartLeaves() || !(world.getBlock(x, y, z) instanceof BlockLeavesBase)) {
            return false;
        }
        int dx = side == 4 ? -1 : side == 5 ? 1 : 0;
        int dy = side == 0 ? -1 : side == 1 ? 1 : 0;
        int dz = side == 2 ? -1 : side == 3 ? 1 : 0;
        for (int k = 1, depth = Settings.smartLeavesDepth(); k < depth; k++) {
            Block beyond = world.getBlock(x + dx * k, y + dy * k, z + dz * k);
            if (!(beyond instanceof BlockLeavesBase) && !beyond.isOpaqueCube()) {
                return false;
            }
        }
        return true;
    }
}
