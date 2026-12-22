package dev.lich.ichor.v1_8_9;

import dev.lich.ichor.options.Options;
import net.minecraft.block.Block;
import net.minecraft.block.BlockDirt;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.init.Blocks;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.world.IBlockAccess;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Better Grass on 1.8.9: grass, mycelium and podzol take their top texture on the sides (snow on snowy ones). Fast does
 * every side, Fancy those whose block one down beside it is of the same kind, so the top seems to run on down the slope.
 *
 * <p>The block's model is swapped, where {@code BlockRendererDispatcher.renderBlock} has looked it up
 * ({@code BlockRendererDispatcherMixin}), for one whose chosen sides are a single quad: the side's corners and shading
 * with the top's texture coordinates and tint. Forge's own block renderer draws that model too. The quads are made once
 * per model and side, on whichever chunk builder thread first needs them, and dropped when the resources reload.
 */
public final class BetterGrass {
    /** A side's quads in a model, as Better Grass draws them, by the model's own list of them. */
    private static final ConcurrentHashMap<List<BakedQuad>, List<BakedQuad>> SIDES = new ConcurrentHashMap<>();
    private static final EnumFacing[] HORIZONTALS = EnumFacing.Plane.HORIZONTAL.facings();

    private BetterGrass() {
    }

    public static void reload(IResourceManager resources) {
        SIDES.clear();
    }

    /** The model to draw the block {@code state} at {@code pos} with, the game's being {@code model}. */
    public static IBakedModel model(IBakedModel model, IBlockState state, BlockPos pos, IBlockAccess world) {
        Options.Level level = Options.BETTER_GRASS.get();
        Block block = state.getBlock();
        if (level == Options.Level.OFF || block != Blocks.grass && block != Blocks.mycelium && !podzol(state)) {
            return model;
        }
        Block above = world.getBlockState(pos.up()).getBlock();
        boolean snowy = above == Blocks.snow || above == Blocks.snow_layer;
        boolean fancy = level == Options.Level.FANCY;
        List<BakedQuad>[] sides = null;
        for (EnumFacing facing : HORIZONTALS) {
            if (fancy && !(snowy
                    ? world.getBlockState(pos.offset(facing)).getBlock() == Blocks.snow_layer
                    : sameKind(state, world.getBlockState(pos.offset(facing).down())))) {
                continue;
            }
            List<BakedQuad> quads = model.getFaceQuads(facing);
            if (quads.isEmpty()) {
                continue;
            }
            if (sides == null) {
                @SuppressWarnings({"unchecked", "rawtypes"})
                List<BakedQuad>[] created = new List[EnumFacing.values().length];
                sides = created;
            }
            sides[facing.ordinal()] = SIDES.computeIfAbsent(quads, side -> side(model, side, snowy));
        }
        return sides == null ? model : new Sides(model, sides);
    }

    private static boolean podzol(IBlockState state) {
        return state.getBlock() == Blocks.dirt && state.getValue(BlockDirt.VARIANT) == BlockDirt.DirtType.PODZOL;
    }

    private static boolean sameKind(IBlockState state, IBlockState other) {
        return other.getBlock() == state.getBlock() && (state.getBlock() != Blocks.dirt || podzol(other));
    }

    /** The side {@code quads} of {@code model} as one quad with the top's (or snow's) texture. */
    private static List<BakedQuad> side(IBakedModel model, List<BakedQuad> quads, boolean snowy) {
        IBakedModel source = snowy
                ? Minecraft.getMinecraft().getBlockRendererDispatcher().getBlockModelShapes().getModelForState(Blocks.snow.getDefaultState())
                : model;
        List<BakedQuad> tops = source.getFaceQuads(EnumFacing.UP);
        if (tops.isEmpty()) {
            return quads;
        }
        BakedQuad side = quads.get(0);
        BakedQuad top = tops.get(0);
        // Four vertices of 7 ints each, the texture coordinates at 4 and 5 (vanilla's block format and Forge's item
        // format alike). Vertex i of a face is the same corner of its texture on every face.
        int[] data = side.getVertexData().clone();
        int[] uv = top.getVertexData();
        int stride = data.length / 4;
        for (int i = 0; i < 4; i++) {
            data[i * stride + 4] = uv[i * stride + 4];
            data[i * stride + 5] = uv[i * stride + 5];
        }
        return List.of(new BakedQuad(data, top.getTintIndex(), side.getFace()));
    }

    /** A model with some of its sides replaced. */
    private record Sides(IBakedModel model, List<BakedQuad>[] sides) implements IBakedModel {
        @Override
        public List<BakedQuad> getFaceQuads(EnumFacing facing) {
            List<BakedQuad> quads = sides[facing.ordinal()];
            return quads != null ? quads : model.getFaceQuads(facing);
        }

        @Override
        public List<BakedQuad> getGeneralQuads() {
            return model.getGeneralQuads();
        }

        @Override
        public boolean isAmbientOcclusion() {
            return model.isAmbientOcclusion();
        }

        @Override
        public boolean isGui3d() {
            return model.isGui3d();
        }

        @Override
        public boolean isBuiltInRenderer() {
            return model.isBuiltInRenderer();
        }

        @Override
        public TextureAtlasSprite getParticleTexture() {
            return model.getParticleTexture();
        }

        @Override
        public ItemCameraTransforms getItemCameraTransforms() {
            return model.getItemCameraTransforms();
        }
    }
}
