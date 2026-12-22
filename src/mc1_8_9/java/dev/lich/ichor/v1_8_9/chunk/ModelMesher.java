package dev.lich.ichor.v1_8_9.chunk;

import net.minecraft.block.Block;
import net.minecraft.block.BlockSlab;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.WorldType;
import net.minecraft.world.biome.BiomeGenBase;

import java.util.Arrays;
import java.util.List;

/**
 * The mod's own mesher for 1.8.9's block models, used by the chunk builder in place of
 * {@code BlockModelRenderer.renderModel} when Chunk Mesher is Ichor.
 * <p>
 * It makes the same vertices, bit for bit, as the game's model renderer: the smooth-lighting path
 * ({@code renderModelAmbientOcclusion}, with its {@code AmbientOcclusionFace}) and the flat one
 * ({@code renderModelStandard}) are followed step by step, with the same float arithmetic in the same order, and the
 * vertices go into the {@code WorldRenderer} through the same calls. What it saves is the asking: the game finds every
 * neighbour of every corner of every quad as a new {@code BlockPos} (some forty per quad) and asks the region for its
 * state and light each time; here the block states come from the section's copy ({@link SectionCopy}) as arrays,
 * each position's brightness is worked out once, and what the corners ask of a kind of block (ambient occlusion, translucent, opaque) is
 * looked up by block id.
 * <p>
 * One per thread that builds sections; {@link #begin} points it at a section's {@code RegionRenderCache}. It is also
 * the world the blocks' own methods are given (colours, sides of other shapes): the region's, with the block states
 * from the copy's arrays, and its biomes and colour blends.
 */
final class ModelMesher implements IBlockAccess {
    /** The region a {@code RegionRenderCache} keeps: the section and two blocks around it. */
    private static final int SIZE = 20;
    private static final int[] DX = {0, 0, 0, 0, -1, 1};
    private static final int[] DY = {-1, 1, 0, 0, 0, 0};
    private static final int[] DZ = {0, 0, -1, 1, 0, 0};
    private static final EnumFacing[] FACES = EnumFacing.values();

    // BlockModelRenderer.EnumNeighborInfo, Orientation and VertexTranslations as numbers: faces by EnumFacing index,
    // orientations as their index into the quad's bounds (a face's index, plus 6 for its flipped value).
    /** {@code EnumNeighborInfo.field_178276_g}: the four faces towards a face's corners. */
    private static final int[][] CORNERS = {{4, 5, 2, 3}, {5, 4, 2, 3}, {1, 0, 5, 4}, {4, 5, 0, 1}, {1, 0, 2, 3}, {0, 1, 2, 3}};
    /** {@code EnumNeighborInfo.field_178289_i}: whether a face of less than the whole block gets weighted corners. */
    private static final boolean[] WEIGHTED = {false, false, true, true, true, true};
    /** {@code EnumNeighborInfo.field_178286_j}, {@code _k}, {@code _l}, {@code _m}: each vertex's weights. */
    private static final int[][][] WEIGHTS = {
            {{}, {}, {}, {}},
            {{}, {}, {}, {}},
            {{1, 10, 1, 4, 7, 4, 7, 10}, {1, 11, 1, 5, 7, 5, 7, 11}, {0, 11, 0, 5, 6, 5, 6, 11}, {0, 10, 0, 4, 6, 4, 6, 10}},
            {{1, 10, 7, 10, 7, 4, 1, 4}, {0, 10, 6, 10, 6, 4, 0, 4}, {0, 11, 6, 11, 6, 5, 0, 5}, {1, 11, 7, 11, 7, 5, 1, 5}},
            {{1, 3, 1, 9, 7, 9, 7, 3}, {1, 2, 1, 8, 7, 8, 7, 2}, {0, 2, 0, 8, 6, 8, 6, 2}, {0, 3, 0, 9, 6, 9, 6, 3}},
            {{6, 3, 6, 9, 0, 9, 0, 3}, {6, 2, 6, 8, 0, 8, 0, 2}, {7, 2, 7, 8, 1, 8, 1, 2}, {7, 3, 7, 9, 1, 9, 1, 3}}
    };
    /** {@code VertexTranslations}: which vertex each of the four corners' results go to. */
    private static final int[][] TRANSLATIONS = {{0, 1, 2, 3}, {2, 3, 0, 1}, {3, 0, 1, 2}, {0, 1, 2, 3}, {3, 0, 1, 2}, {1, 2, 3, 0}};

    /** The section's RegionRenderCache: light comes from it, as it keeps what it has worked out. */
    private IBlockAccess world;
    private int ox;
    private int oy;
    private int oz;
    private SectionCopy copy;
    /** The copy's block states. */
    private IBlockState[] states;
    /** The block id of each position. */
    private short[] ids;
    /** {@link BlockKinds} flags of the block being drawn. */
    private int drawing;
    /** {@code Block.getMixedBrightnessForBlock} of each position, -1 until asked. */
    private final int[] mixed = new int[SIZE * SIZE * SIZE];
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private final BlockKinds kinds = new BlockKinds();

    // fillQuadBounds' results: the bounds and their complements, and the two bits.
    private final float[] bounds = new float[12];
    private boolean onFace;
    private boolean partial;
    // AmbientOcclusionFace's results.
    private final float[] vertexColorMultiplier = new float[4];
    private final int[] vertexBrightness = new int[4];

    /**
     * Points the mesher at the region of the section at x, y, z (its lowest corner): {@code world}, a section's
     * RegionRenderCache, and the block states and ids of its copy ({@link SectionCopy}).
     */
    void begin(ChunkCache world, int x, int y, int z, int epoch) {
        this.world = world;
        ox = x - 2;
        oy = y - 2;
        oz = z - 2;
        kinds.use(epoch);
        Arrays.fill(mixed, -1);
        copy = ((Region) world).ichor$copy();
        copy.fill();
        states = copy.states;
        ids = copy.ids;
    }

    /** The copy of the region it reads. */
    SectionCopy copy() {
        return copy;
    }

    /** Whether it reads this region for the block at pos. */
    boolean covers(IBlockAccess world, BlockPos pos) {
        int x = pos.getX() - ox;
        int y = pos.getY() - oy;
        int z = pos.getZ() - oz;
        return world == this.world && x >= 2 && y >= 2 && z >= 2 && x < 18 && y < 18 && z < 18;
    }

    /** The index of a position in the region, as RegionRenderCache's, or -1 outside it. */
    private int index(int x, int y, int z) {
        x -= ox;
        y -= oy;
        z -= oz;
        if (x < 0 || y < 0 || z < 0 || x >= SIZE || y >= SIZE || z >= SIZE) {
            return -1;
        }
        return x * 400 + z * 20 + y;
    }

    private Block block(int x, int y, int z) {
        int i = index(x, y, z);
        return (i >= 0 ? states[i] : world.getBlockState(cursor.set(x, y, z))).getBlock();
    }

    /** The {@link BlockKinds} flags of the block at x, y, z. */
    private int kind(int x, int y, int z) {
        int i = index(x, y, z);
        if (i >= 0) {
            return kinds.flags(ids[i], states[i].getBlock());
        }
        Block block = world.getBlockState(cursor.set(x, y, z)).getBlock();
        return kinds.flags(Block.getIdFromBlock(block), block);
    }

    private float ao(int x, int y, int z) {
        return kinds.ao(kind(x, y, z));
    }

    private boolean translucent(int x, int y, int z) {
        return (kind(x, y, z) & BlockKinds.TRANSLUCENT) != 0;
    }

    private boolean opaque(int x, int y, int z) {
        return (kind(x, y, z) & BlockKinds.OPAQUE) != 0;
    }

    /** {@code block.getMixedBrightnessForBlock(world, x y z)}: Block's own, from the region, unless the block has another. */
    private int brightness(Block block, int x, int y, int z) {
        if ((drawing & BlockKinds.PLAIN_BRIGHTNESS) == 0) {
            return block.getMixedBrightnessForBlock(this, new BlockPos(x, y, z));
        }
        int i = index(x, y, z);
        if (i < 0) {
            return mixed(x, y, z);
        }
        int value = mixed[i];
        if (value == -1) {
            value = mixed(x, y, z);
            mixed[i] = value;
        }
        return value;
    }

    /** {@code Block.getMixedBrightnessForBlock}. */
    private int mixed(int x, int y, int z) {
        Block block = block(x, y, z);
        int light = world.getCombinedLight(cursor.set(x, y, z), block.getLightValue());
        if (light == 0 && block instanceof BlockSlab) {
            Block below = block(x, y - 1, z);
            return world.getCombinedLight(cursor.set(x, y - 1, z), below.getLightValue());
        }
        return light;
    }

    /** {@code renderModel(world, model, state, pos, buffer)}, the one with its block's bounds set and sides checked. */
    boolean render(IBakedModel model, IBlockState state, BlockPos pos, WorldRenderer buffer) {
        Block block = state.getBlock();
        drawing = kind(pos.getX(), pos.getY(), pos.getZ());
        block.setBlockBoundsBasedOnState(this, pos);
        boolean smooth = Minecraft.isAmbientOcclusionEnabled() && block.getLightValue() == 0 && model.isAmbientOcclusion();
        return smooth ? renderSmooth(model, block, pos, buffer) : renderFlat(model, block, pos, buffer);
    }

    /**
     * {@code block.shouldSideBeRendered(world, pos + face, face)}: Block's own is whether its bounds stop short of
     * that side, or else whether the block there isn't an opaque cube; other classes are asked.
     */
    private boolean side(Block block, int x, int y, int z, int face) {
        int nx = x + DX[face];
        int ny = y + DY[face];
        int nz = z + DZ[face];
        if ((drawing & BlockKinds.PLAIN_SIDES) == 0) {
            return block.shouldSideBeRendered(this, new BlockPos(nx, ny, nz), FACES[face]);
        }
        return face == 0 && block.getBlockBoundsMinY() > 0.0D || face == 1 && block.getBlockBoundsMaxY() < 1.0D
                || face == 2 && block.getBlockBoundsMinZ() > 0.0D || face == 3 && block.getBlockBoundsMaxZ() < 1.0D
                || face == 4 && block.getBlockBoundsMinX() > 0.0D || face == 5 && block.getBlockBoundsMaxX() < 1.0D
                || !opaque(nx, ny, nz);
    }

    /** {@code renderModelAmbientOcclusion}. */
    private boolean renderSmooth(IBakedModel model, Block block, BlockPos pos, WorldRenderer buffer) {
        boolean drawn = false;
        int x = pos.getX();
        int y = pos.getY();
        int z = pos.getZ();
        for (int face = 0; face < 6; face++) {
            List<BakedQuad> quads = model.getFaceQuads(FACES[face]);
            if (!quads.isEmpty() && side(block, x, y, z, face)) {
                smoothQuads(block, pos, x, y, z, buffer, quads);
                drawn = true;
            }
        }
        List<BakedQuad> general = model.getGeneralQuads();
        if (general.size() > 0) {
            smoothQuads(block, pos, x, y, z, buffer, general);
            drawn = true;
        }
        return drawn;
    }

    /** {@code renderModelStandard}. */
    private boolean renderFlat(IBakedModel model, Block block, BlockPos pos, WorldRenderer buffer) {
        boolean drawn = false;
        int x = pos.getX();
        int y = pos.getY();
        int z = pos.getZ();
        for (int face = 0; face < 6; face++) {
            List<BakedQuad> quads = model.getFaceQuads(FACES[face]);
            if (!quads.isEmpty() && side(block, x, y, z, face)) {
                int light = brightness(block, x + DX[face], y + DY[face], z + DZ[face]);
                flatQuads(block, pos, x, y, z, light, false, buffer, quads);
                drawn = true;
            }
        }
        List<BakedQuad> general = model.getGeneralQuads();
        if (general.size() > 0) {
            flatQuads(block, pos, x, y, z, -1, true, buffer, general);
            drawn = true;
        }
        return drawn;
    }

    /** {@code renderModelAmbientOcclusionQuads}. */
    private void smoothQuads(Block block, BlockPos pos, int x, int y, int z, WorldRenderer buffer, List<BakedQuad> quads) {
        double px = x;
        double py = y;
        double pz = z;
        Block.EnumOffsetType offset = block.getOffsetType();
        if (offset != Block.EnumOffsetType.NONE) {
            long random = MathHelper.getPositionRandom(pos);
            px += ((double) ((float) (random >> 16 & 15L) / 15.0F) - 0.5D) * 0.5D;
            pz += ((double) ((float) (random >> 24 & 15L) / 15.0F) - 0.5D) * 0.5D;
            if (offset == Block.EnumOffsetType.XYZ) {
                py += ((double) ((float) (random >> 20 & 15L) / 15.0F) - 1.0D) * 0.2D;
            }
        }
        for (int q = 0, n = quads.size(); q < n; q++) {
            BakedQuad quad = quads.get(q);
            int face = quad.getFace().getIndex();
            fillQuadBounds(block, quad.getVertexData(), face, true);
            vertexBrightness(block, x, y, z, face);
            buffer.addVertexData(quad.getVertexData());
            buffer.putBrightness4(vertexBrightness[0], vertexBrightness[1], vertexBrightness[2], vertexBrightness[3]);
            float[] m = vertexColorMultiplier;
            if (quad.hasTintIndex()) {
                int color = block.colorMultiplier(this, pos, quad.getTintIndex());
                if (EntityRenderer.anaglyphEnable) {
                    color = TextureUtil.anaglyphColor(color);
                }
                float r = (float) (color >> 16 & 255) / 255.0F;
                float g = (float) (color >> 8 & 255) / 255.0F;
                float b = (float) (color & 255) / 255.0F;
                buffer.putColorMultiplier(m[0] * r, m[0] * g, m[0] * b, 4);
                buffer.putColorMultiplier(m[1] * r, m[1] * g, m[1] * b, 3);
                buffer.putColorMultiplier(m[2] * r, m[2] * g, m[2] * b, 2);
                buffer.putColorMultiplier(m[3] * r, m[3] * g, m[3] * b, 1);
            } else {
                buffer.putColorMultiplier(m[0], m[0], m[0], 4);
                buffer.putColorMultiplier(m[1], m[1], m[1], 3);
                buffer.putColorMultiplier(m[2], m[2], m[2], 2);
                buffer.putColorMultiplier(m[3], m[3], m[3], 1);
            }
            buffer.putPosition(px, py, pz);
        }
    }

    /** {@code renderModelStandardQuads}. */
    private void flatQuads(Block block, BlockPos pos, int x, int y, int z, int light, boolean general, WorldRenderer buffer,
                           List<BakedQuad> quads) {
        double px = x;
        double py = y;
        double pz = z;
        Block.EnumOffsetType offset = block.getOffsetType();
        if (offset != Block.EnumOffsetType.NONE) {
            long random = (long) (x * 3129871) ^ (long) z * 116129781L;
            random = random * random * 42317861L + random * 11L;
            px += ((double) ((float) (random >> 16 & 15L) / 15.0F) - 0.5D) * 0.5D;
            pz += ((double) ((float) (random >> 24 & 15L) / 15.0F) - 0.5D) * 0.5D;
            if (offset == Block.EnumOffsetType.XYZ) {
                py += ((double) ((float) (random >> 20 & 15L) / 15.0F) - 1.0D) * 0.2D;
            }
        }
        for (int q = 0, n = quads.size(); q < n; q++) {
            BakedQuad quad = quads.get(q);
            if (general) {
                int face = quad.getFace().getIndex();
                fillQuadBounds(block, quad.getVertexData(), face, false);
                light = onFace ? brightness(block, x + DX[face], y + DY[face], z + DZ[face]) : brightness(block, x, y, z);
            }
            buffer.addVertexData(quad.getVertexData());
            buffer.putBrightness4(light, light, light, light);
            if (quad.hasTintIndex()) {
                int color = block.colorMultiplier(this, pos, quad.getTintIndex());
                if (EntityRenderer.anaglyphEnable) {
                    color = TextureUtil.anaglyphColor(color);
                }
                float r = (float) (color >> 16 & 255) / 255.0F;
                float g = (float) (color >> 8 & 255) / 255.0F;
                float b = (float) (color & 255) / 255.0F;
                buffer.putColorMultiplier(r, g, b, 4);
                buffer.putColorMultiplier(r, g, b, 3);
                buffer.putColorMultiplier(r, g, b, 2);
                buffer.putColorMultiplier(r, g, b, 1);
            }
            buffer.putPosition(px, py, pz);
        }
    }

    /** {@code fillQuadBounds}: the quad's bounds (with {@code withBounds}), whether it lies on its face and whether it's partial. */
    private void fillQuadBounds(Block block, int[] data, int face, boolean withBounds) {
        float minX = 32.0F;
        float minY = 32.0F;
        float minZ = 32.0F;
        float maxX = -32.0F;
        float maxY = -32.0F;
        float maxZ = -32.0F;
        for (int i = 0; i < 4; i++) {
            float vx = Float.intBitsToFloat(data[i * 7]);
            float vy = Float.intBitsToFloat(data[i * 7 + 1]);
            float vz = Float.intBitsToFloat(data[i * 7 + 2]);
            minX = Math.min(minX, vx);
            minY = Math.min(minY, vy);
            minZ = Math.min(minZ, vz);
            maxX = Math.max(maxX, vx);
            maxY = Math.max(maxY, vy);
            maxZ = Math.max(maxZ, vz);
        }
        if (withBounds) {
            float[] b = bounds;
            b[4] = minX;
            b[5] = maxX;
            b[0] = minY;
            b[1] = maxY;
            b[2] = minZ;
            b[3] = maxZ;
            b[4 + 6] = 1.0F - minX;
            b[5 + 6] = 1.0F - maxX;
            b[6] = 1.0F - minY;
            b[1 + 6] = 1.0F - maxY;
            b[2 + 6] = 1.0F - minZ;
            b[3 + 6] = 1.0F - maxZ;
        }
        switch (face) {
            case 0 -> {
                partial = minX >= 1.0E-4F || minZ >= 1.0E-4F || maxX <= 0.9999F || maxZ <= 0.9999F;
                onFace = (minY < 1.0E-4F || (drawing & BlockKinds.FULL_CUBE) != 0) && minY == maxY;
            }
            case 1 -> {
                partial = minX >= 1.0E-4F || minZ >= 1.0E-4F || maxX <= 0.9999F || maxZ <= 0.9999F;
                onFace = (maxY > 0.9999F || (drawing & BlockKinds.FULL_CUBE) != 0) && minY == maxY;
            }
            case 2 -> {
                partial = minX >= 1.0E-4F || minY >= 1.0E-4F || maxX <= 0.9999F || maxY <= 0.9999F;
                onFace = (minZ < 1.0E-4F || (drawing & BlockKinds.FULL_CUBE) != 0) && minZ == maxZ;
            }
            case 3 -> {
                partial = minX >= 1.0E-4F || minY >= 1.0E-4F || maxX <= 0.9999F || maxY <= 0.9999F;
                onFace = (maxZ > 0.9999F || (drawing & BlockKinds.FULL_CUBE) != 0) && minZ == maxZ;
            }
            case 4 -> {
                partial = minY >= 1.0E-4F || minZ >= 1.0E-4F || maxY <= 0.9999F || maxZ <= 0.9999F;
                onFace = (minX < 1.0E-4F || (drawing & BlockKinds.FULL_CUBE) != 0) && minX == maxX;
            }
            default -> {
                partial = minY >= 1.0E-4F || minZ >= 1.0E-4F || maxY <= 0.9999F || maxZ <= 0.9999F;
                onFace = (maxX > 0.9999F || (drawing & BlockKinds.FULL_CUBE) != 0) && minX == maxX;
            }
        }
    }

    /** {@code AmbientOcclusionFace.updateVertexBrightness} for the block at x, y, z and a quad facing {@code face}. */
    private void vertexBrightness(Block block, int x, int y, int z, int face) {
        // The position the corners are around: the block, or the one in front of a quad that lies on the face.
        int cx = onFace ? x + DX[face] : x;
        int cy = onFace ? y + DY[face] : y;
        int cz = onFace ? z + DZ[face] : z;
        int[] corners = CORNERS[face];
        int c0 = corners[0];
        int c1 = corners[1];
        int c2 = corners[2];
        int c3 = corners[3];
        int x8 = cx + DX[c0];
        int y8 = cy + DY[c0];
        int z8 = cz + DZ[c0];
        int x9 = cx + DX[c1];
        int y9 = cy + DY[c1];
        int z9 = cz + DZ[c1];
        int x10 = cx + DX[c2];
        int y10 = cy + DY[c2];
        int z10 = cz + DZ[c2];
        int x11 = cx + DX[c3];
        int y11 = cy + DY[c3];
        int z11 = cz + DZ[c3];
        int b12 = brightness(block, x8, y8, z8);
        int b13 = brightness(block, x9, y9, z9);
        int b14 = brightness(block, x10, y10, z10);
        int b15 = brightness(block, x11, y11, z11);
        float a16 = ao(x8, y8, z8);
        float a17 = ao(x9, y9, z9);
        float a18 = ao(x10, y10, z10);
        float a19 = ao(x11, y11, z11);
        int fx = DX[face];
        int fy = DY[face];
        int fz = DZ[face];
        boolean t20 = translucent(x8 + fx, y8 + fy, z8 + fz);
        boolean t21 = translucent(x9 + fx, y9 + fy, z9 + fz);
        boolean t22 = translucent(x10 + fx, y10 + fy, z10 + fz);
        boolean t23 = translucent(x11 + fx, y11 + fy, z11 + fz);
        float a24;
        int b28;
        if (!t22 && !t20) {
            a24 = a16;
            b28 = b12;
        } else {
            a24 = ao(x8 + DX[c2], y8 + DY[c2], z8 + DZ[c2]);
            b28 = brightness(block, x8 + DX[c2], y8 + DY[c2], z8 + DZ[c2]);
        }
        float a25;
        int b29;
        if (!t23 && !t20) {
            a25 = a16;
            b29 = b12;
        } else {
            a25 = ao(x8 + DX[c3], y8 + DY[c3], z8 + DZ[c3]);
            b29 = brightness(block, x8 + DX[c3], y8 + DY[c3], z8 + DZ[c3]);
        }
        float a26;
        int b30;
        if (!t22 && !t21) {
            a26 = a17;
            b30 = b13;
        } else {
            a26 = ao(x9 + DX[c2], y9 + DY[c2], z9 + DZ[c2]);
            b30 = brightness(block, x9 + DX[c2], y9 + DY[c2], z9 + DZ[c2]);
        }
        float a27;
        int b31;
        if (!t23 && !t21) {
            a27 = a17;
            b31 = b13;
        } else {
            a27 = ao(x9 + DX[c3], y9 + DY[c3], z9 + DZ[c3]);
            b31 = brightness(block, x9 + DX[c3], y9 + DY[c3], z9 + DZ[c3]);
        }
        int b59 = brightness(block, x, y, z);
        if (onFace || !opaque(x + fx, y + fy, z + fz)) {
            b59 = brightness(block, x + fx, y + fy, z + fz);
        }
        float a33 = onFace ? ao(cx, cy, cz) : ao(x, y, z);
        int[] t = TRANSLATIONS[face];
        float a35 = (a19 + a16 + a25 + a33) * 0.25F;
        float a36 = (a18 + a16 + a24 + a33) * 0.25F;
        float a37 = (a18 + a17 + a26 + a33) * 0.25F;
        float a38 = (a19 + a17 + a27 + a33) * 0.25F;
        if (partial && WEIGHTED[face]) {
            float[] b = bounds;
            int[][] w = WEIGHTS[face];
            float w39 = b[w[0][0]] * b[w[0][1]];
            float w40 = b[w[0][2]] * b[w[0][3]];
            float w41 = b[w[0][4]] * b[w[0][5]];
            float w42 = b[w[0][6]] * b[w[0][7]];
            float w43 = b[w[1][0]] * b[w[1][1]];
            float w44 = b[w[1][2]] * b[w[1][3]];
            float w45 = b[w[1][4]] * b[w[1][5]];
            float w46 = b[w[1][6]] * b[w[1][7]];
            float w47 = b[w[2][0]] * b[w[2][1]];
            float w48 = b[w[2][2]] * b[w[2][3]];
            float w49 = b[w[2][4]] * b[w[2][5]];
            float w50 = b[w[2][6]] * b[w[2][7]];
            float w51 = b[w[3][0]] * b[w[3][1]];
            float w52 = b[w[3][2]] * b[w[3][3]];
            float w53 = b[w[3][4]] * b[w[3][5]];
            float w54 = b[w[3][6]] * b[w[3][7]];
            vertexColorMultiplier[t[0]] = a35 * w39 + a36 * w40 + a37 * w41 + a38 * w42;
            vertexColorMultiplier[t[1]] = a35 * w43 + a36 * w44 + a37 * w45 + a38 * w46;
            vertexColorMultiplier[t[2]] = a35 * w47 + a36 * w48 + a37 * w49 + a38 * w50;
            vertexColorMultiplier[t[3]] = a35 * w51 + a36 * w52 + a37 * w53 + a38 * w54;
            int b55 = aoBrightness(b15, b12, b29, b59);
            int b56 = aoBrightness(b14, b12, b28, b59);
            int b57 = aoBrightness(b14, b13, b30, b59);
            int b58 = aoBrightness(b15, b13, b31, b59);
            vertexBrightness[t[0]] = vertexBrightness(b55, b56, b57, b58, w39, w40, w41, w42);
            vertexBrightness[t[1]] = vertexBrightness(b55, b56, b57, b58, w43, w44, w45, w46);
            vertexBrightness[t[2]] = vertexBrightness(b55, b56, b57, b58, w47, w48, w49, w50);
            vertexBrightness[t[3]] = vertexBrightness(b55, b56, b57, b58, w51, w52, w53, w54);
        } else {
            vertexBrightness[t[0]] = aoBrightness(b15, b12, b29, b59);
            vertexBrightness[t[1]] = aoBrightness(b14, b12, b28, b59);
            vertexBrightness[t[2]] = aoBrightness(b14, b13, b30, b59);
            vertexBrightness[t[3]] = aoBrightness(b15, b13, b31, b59);
            vertexColorMultiplier[t[0]] = a35;
            vertexColorMultiplier[t[1]] = a36;
            vertexColorMultiplier[t[2]] = a37;
            vertexColorMultiplier[t[3]] = a38;
        }
    }

    // IBlockAccess: the region's, with block states from the copy's arrays.

    @Override
    public TileEntity getTileEntity(BlockPos pos) {
        return world.getTileEntity(pos);
    }

    @Override
    public int getCombinedLight(BlockPos pos, int lightValue) {
        return world.getCombinedLight(pos, lightValue);
    }

    @Override
    public IBlockState getBlockState(BlockPos pos) {
        int i = index(pos.getX(), pos.getY(), pos.getZ());
        return i >= 0 ? states[i] : world.getBlockState(pos);
    }

    @Override
    public boolean isAirBlock(BlockPos pos) {
        return getBlockState(pos).getBlock().getMaterial() == net.minecraft.block.material.Material.air;
    }

    @Override
    public BiomeGenBase getBiomeGenForCoords(BlockPos pos) {
        return copy.biome(pos);
    }

    @Override
    public boolean extendedLevelsInChunkCache() {
        return world.extendedLevelsInChunkCache();
    }

    @Override
    public int getStrongPower(BlockPos pos, EnumFacing direction) {
        return world.getStrongPower(pos, direction);
    }

    @Override
    public WorldType getWorldType() {
        return world.getWorldType();
    }

    /** {@code AmbientOcclusionFace.getAoBrightness}. */
    private static int aoBrightness(int a, int b, int c, int center) {
        if (a == 0) {
            a = center;
        }
        if (b == 0) {
            b = center;
        }
        if (c == 0) {
            c = center;
        }
        return a + b + c + center >> 2 & 16711935;
    }

    /** {@code AmbientOcclusionFace.getVertexBrightness}. */
    private static int vertexBrightness(int a, int b, int c, int d, float wa, float wb, float wc, float wd) {
        int sky = (int) ((float) (a >> 16 & 255) * wa + (float) (b >> 16 & 255) * wb + (float) (c >> 16 & 255) * wc
                + (float) (d >> 16 & 255) * wd) & 255;
        int light = (int) ((float) (a & 255) * wa + (float) (b & 255) * wb + (float) (c & 255) * wc + (float) (d & 255) * wd) & 255;
        return sky << 16 | light;
    }
}
