package dev.lich.ichor.v1_8_9.chunk;

import net.minecraft.block.Block;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.world.IBlockAccess;

import java.util.Arrays;

/**
 * What {@link ModelMesher} asks of a kind of block, worked out once per block id instead of for every corner of every
 * quad. One per mesher (so per builder thread), with no locking. Some answers follow settings (leaves are opaque cubes
 * with Fast graphics), so they're kept for one generation of the sections only: every setting that changes how blocks
 * look reloads the renderers ({@code RenderGlobal.loadRenderers}, a new {@link Builds#epoch}).
 */
final class BlockKinds {
    private static final int KNOWN = 1;
    /** {@code isTranslucent}. */
    static final int TRANSLUCENT = 1 << 1;
    /** {@code isOpaqueCube}. */
    static final int OPAQUE = 1 << 2;
    /** {@code isFullCube}. */
    static final int FULL_CUBE = 1 << 3;
    /** Its class takes its brightness as Block does. */
    static final int PLAIN_BRIGHTNESS = 1 << 4;
    /** Its class decides which sides to draw as Block does. */
    static final int PLAIN_SIDES = 1 << 5;
    /** The block's id, in the flags' upper bits: what {@link #ao} looks it up by. */
    private static final int ID_SHIFT = 18;
    private static final int IDS = 4096;

    /** Whether a block class takes its brightness as Block does ({@code getMixedBrightnessForBlock}). */
    private static final ClassValue<Boolean> BRIGHTNESS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                // SRG name of getMixedBrightnessForBlock, which is what the game runs with.
                return type.getMethod("func_176207_c", IBlockAccess.class, BlockPos.class).getDeclaringClass() == Block.class;
            } catch (NoSuchMethodException e) {
                return false;
            }
        }
    };

    /** Whether a block class decides which sides to draw as Block does ({@code shouldSideBeRendered}). */
    private static final ClassValue<Boolean> SIDES = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("func_176225_a", IBlockAccess.class, BlockPos.class, EnumFacing.class).getDeclaringClass() == Block.class;
            } catch (NoSuchMethodException e) {
                return false;
            }
        }
    };

    private final int[] flags = new int[IDS];
    private final float[] values = new float[IDS];
    private int epoch = Integer.MIN_VALUE;

    /** Forgets the answers of an earlier generation of sections. */
    void use(int epoch) {
        if (this.epoch != epoch) {
            this.epoch = epoch;
            Arrays.fill(flags, 0);
        }
    }

    /** The flags of block {@code block}, whose id is {@code id}, with its ambient occlusion value for {@link #ao}. */
    int flags(int id, Block block) {
        id &= IDS - 1;
        int value = flags[id];
        if (value == 0) {
            values[id] = block.getAmbientOcclusionLightValue();
            value = KNOWN
                    | (block.isTranslucent() ? TRANSLUCENT : 0)
                    | (block.isOpaqueCube() ? OPAQUE : 0)
                    | (block.isFullCube() ? FULL_CUBE : 0)
                    | (BRIGHTNESS.get(block.getClass()) ? PLAIN_BRIGHTNESS : 0)
                    | (SIDES.get(block.getClass()) ? PLAIN_SIDES : 0)
                    | id << ID_SHIFT;
            flags[id] = value;
        }
        return value;
    }

    /** {@code getAmbientOcclusionLightValue} of the block whose flags these are. */
    float ao(int flags) {
        return values[flags >>> ID_SHIFT & (IDS - 1)];
    }
}
