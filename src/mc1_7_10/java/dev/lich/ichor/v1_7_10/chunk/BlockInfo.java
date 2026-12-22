package dev.lich.ichor.v1_7_10.chunk;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;

import java.util.Arrays;

/**
 * What the chunk builder and the mesher ask of a kind of block, worked out once per block id instead of for every
 * block and every neighbour's face (each answer is a virtual call, the renderer choice a few class lookups). One per
 * builder thread ({@link Tessellators.Worker}), so it needs no locking.
 * <p>
 * None of the answers take a position, so they're the same for every block of a kind, but some follow settings (leaves
 * are opaque cubes with Fast graphics): they're kept only for one generation of the sections, and every setting that
 * changes how blocks look rebuilds the sections ({@code RenderGlobal.loadRenderers}, a new
 * {@link ChunkBuilder#reset epoch}).
 */
final class BlockInfo {
    /** {@code isOpaqueCube}. */
    static final int OPAQUE = 1;
    /** {@code getCanBlockGrass}. */
    static final int BLOCKS_GRASS = 1 << 1;
    /** Its material is air: nothing to draw. */
    static final int AIR = 1 << 2;
    /** {@code isBlockContainer}: may have a tile entity with its own renderer. */
    static final int CONTAINER = 1 << 3;
    /** {@link CubeMesher} draws it. */
    static final int CUBE = 1 << 4;
    /** A builder thread may draw it ({@link ChunkBuilder}); otherwise the main thread does. */
    static final int WORKER = 1 << 5;
    /** Render type 0, the standard block renderer. */
    static final int STANDARD = 1 << 6;
    /** It decides which faces to draw as Block does ({@link CubeMesher}). */
    static final int PLAIN_SIDES = 1 << 7;
    /** {@code getUseNeighborBrightness}: its light is the brightest of its neighbours'. */
    static final int NEIGHBOR_LIGHT = 1 << 8;
    /** Render type 31, a log: a standard block whose textures turn with its axis. */
    static final int LOG = 1 << 9;
    /** Render type 39, a quartz pillar: the same with its own metadata. */
    static final int PILLAR = 1 << 10;
    /** Render type 4, a liquid ({@code RenderBlocks.renderBlockLiquid}). */
    static final int LIQUID = 1 << 11;
    /** A mod's render type, drawn by Forge's handler for it ({@link ModRenderers}). */
    static final int MOD = 1 << 12;
    /** It overrides Forge's {@code canRenderInPass} without side effects: asked on the builder thread ({@link RenderPasses#PURE}). */
    static final int PURE_PASSES = 1 << 13;
    /** It overrides {@code canRenderInPass} and may keep the pass: drawn on the main thread, asked there ({@link RenderPasses#STATEFUL}). */
    static final int STATEFUL_PASSES = 1 << 14;
    /** {@code getRenderBlockPass}, in bits 16 to 23. */
    private static final int PASS_SHIFT = 16;
    private static final int KNOWN = 1 << 30;

    private static final int IDS = 4096;
    private final Block[] blocks = new Block[IDS];
    private final int[] flags = new int[IDS];
    private final float[] ao = new float[IDS];
    private int epoch = Integer.MIN_VALUE;

    /** Forgets the answers of an earlier generation of sections. */
    void use(int epoch) {
        if (this.epoch != epoch) {
            this.epoch = epoch;
            Arrays.fill(flags, 0);
        }
    }

    /** {@code Block.getBlockById}. */
    Block block(int id) {
        Block block = blocks[id];
        if (block == null) {
            block = Block.getBlockById(id);
            blocks[id] = block;
        }
        return block;
    }

    /** The flags of the block with this id. */
    int flags(int id) {
        int value = flags[id];
        if (value == 0) {
            value = describe(block(id), id);
        }
        return value;
    }

    /** {@code getAmbientOcclusionLightValue} of the block with this id; after {@link #flags} for it. */
    float ao(int id) {
        return ao[id];
    }

    /** The id of a block, for {@link #flags} and {@link #ao}. */
    static int id(Block block) {
        return Block.getIdFromBlock(block) & (IDS - 1);
    }

    /** {@code getRenderBlockPass} from a block's flags. */
    static int pass(int flags) {
        return (byte) (flags >> PASS_SHIFT);
    }

    private int describe(Block block, int id) {
        int type = block.getRenderType();
        int passes = RenderPasses.kind(block);
        int value = KNOWN
                | (block.isOpaqueCube() ? OPAQUE : 0)
                | (block.getCanBlockGrass() ? BLOCKS_GRASS : 0)
                | (block.getMaterial() == Material.air ? AIR : 0)
                | (block.isBlockContainer ? CONTAINER : 0)
                | (CubeMesher.handles(block) ? CUBE : 0)
                | (passes != RenderPasses.STATEFUL && ChunkBuilder.onWorker(block, type) ? WORKER : 0)
                | (type == 0 ? STANDARD : 0)
                | (type == 31 ? LOG : 0)
                | (type == 39 ? PILLAR : 0)
                | (type == 4 ? LIQUID : 0)
                | (type > 41 ? MOD : 0)
                | (CubeMesher.plainSides(block) ? PLAIN_SIDES : 0)
                | (block.getUseNeighborBrightness() ? NEIGHBOR_LIGHT : 0)
                | (passes == RenderPasses.PURE ? PURE_PASSES : 0)
                | (passes == RenderPasses.STATEFUL ? STATEFUL_PASSES : 0)
                | (block.getRenderBlockPass() & 255) << PASS_SHIFT;
        ao[id] = block.getAmbientOcclusionLightValue();
        flags[id] = value;
        return value;
    }
}
