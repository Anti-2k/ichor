package dev.lich.ichor.v1_8_9.pack;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.lich.ichor.pack.Ctm;
import dev.lich.ichor.v1_8_9.BakedChests;
import dev.lich.ichor.v1_8_9.chunk.Builds;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockModelRenderer;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.chunk.ChunkCompileTaskGenerator;
import net.minecraft.client.renderer.chunk.CompiledChunk;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.init.Blocks;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumWorldBlockLayer;
import net.minecraft.world.IBlockAccess;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The quads of 1.8.9's CTM overlay rules ({@code overlay}, {@code overlay_ctm}, ...), drawn as OptiFine draws them:
 * while a chunk section is built, {@link ConnectedTextures}' model collects a full-face quad of each overlay tile for
 * the sides it draws, and once the block is drawn (only if it drew anything) they go into the section's buffers of the
 * rules' layers, in the order cutout, cutout mipped, translucent, lit and tinted as the rule's {@code tintBlock} (air
 * by default) at the block's place, with smooth lighting if the block itself had it. Blocks drawn outside a section
 * build (falling blocks, pistons) get none. Emissive copies of the block's quads ({@link Emissive}) go the same way.
 */
public final class Overlays {
    private static final EnumWorldBlockLayer[] ORDER = {EnumWorldBlockLayer.CUTOUT, EnumWorldBlockLayer.CUTOUT_MIPPED, EnumWorldBlockLayer.TRANSLUCENT};
    private static final ThreadLocal<Pending> PENDING = ThreadLocal.withInitial(Pending::new);
    /**
     * An overlay quad is made once per sprite and face, with the tint index of the first rule that asked for it: so
     * that index is the one every later rule gets too.
     */
    private static final Map<String, Integer> TINTS = new ConcurrentHashMap<>();

    private Overlays() {
    }

    /** What the block being drawn has collected on this thread, or null outside a section build. */
    private static final class Pending {
        boolean active;
        boolean smooth;
        final List<BakedQuad> quads = new ArrayList<>();
        final List<Integer> layers = new ArrayList<>();
        final List<IBlockState> tints = new ArrayList<>();
        /** Emissive copies of the block's quads ({@link Emissive}), and the side each is lit from (null: the block's own place). */
        final List<BakedQuad> emissive = new ArrayList<>();
        final List<EnumFacing> emissiveSides = new ArrayList<>();

        void clear() {
            quads.clear();
            layers.clear();
            tints.clear();
            emissive.clear();
            emissiveSides.clear();
        }
    }

    /** The connected textures were reloaded: the tint indices kept are forgotten. */
    static void reloaded() {
        TINTS.clear();
    }

    /** Whether overlays are being collected on this thread (a block of a section is being drawn). */
    static boolean collecting() {
        return PENDING.get().active;
    }

    /**
     * Adds the overlay tiles of a CTM result for {@code source} (a quad over its whole face), from the model
     * {@code model} of the block {@code state}.
     */
    static void add(BakedQuad source, Ctm.Result result, IBlockState state, IBakedModel model) {
        Pending pending = PENDING.get();
        for (int i = 0; i < result.overlayTiles.size(); i++) {
            if (!(result.overlayTiles.get(i) instanceof TextureAtlasSprite tile)) {
                continue;
            }
            Ctm.Rule rule = result.overlayRules.get(i);
            int tint = TINTS.computeIfAbsent(tile.getIconName() + "/" + source.getFace().getIndex(), key -> rule.tintIndex);
            pending.quads.add(quad(source, tile, tint));
            pending.layers.add(rule.layer);
            pending.tints.add(rule.tintState instanceof IBlockState s ? s : Blocks.air.getDefaultState());
        }
        pending.smooth = Minecraft.isAmbientOcclusionEnabled() && state.getBlock().getLightValue() == 0 && model.isAmbientOcclusion();
    }

    /** Adds the emissive copy of one of the block's quads, lit from the neighbour on {@code side} (null: its own place). */
    static void addEmissive(BakedQuad quad, EnumFacing side) {
        Pending pending = PENDING.get();
        pending.emissive.add(quad);
        pending.emissiveSides.add(side);
    }

    /**
     * {@code BlockRendererDispatcher.renderBlock} in a section build ({@code RenderChunk.rebuildChunk}): the block,
     * then its overlays.
     */
    public static boolean renderBlock(Operation<Boolean> original, BlockRendererDispatcher dispatcher, IBlockState state, BlockPos pos,
                                      IBlockAccess world, WorldRenderer buffer, RenderChunk chunk, ChunkCompileTaskGenerator task) {
        int first = buffer.vertexCount;
        // Fast Chests: the chest left out of the section's block entities, if it's this block.
        boolean chest = BakedChests.render(state, pos, buffer);
        Pending pending = PENDING.get();
        pending.clear();
        pending.active = true;
        boolean drew;
        try {
            drew = original.call(dispatcher, state, pos, world, buffer);
        } finally {
            pending.active = false;
        }
        Builds.stamp(buffer, first, state);
        if (drew && !pending.quads.isEmpty()) {
            draw(pending, state, dispatcher.getBlockModelRenderer(), pos, world, chunk, task);
        }
        if (drew && !pending.emissive.isEmpty()) {
            drawEmissive(pending, state, pos, world, buffer, chunk, task);
        }
        pending.clear();
        return drew || chest;
    }

    private static void draw(Pending pending, IBlockState state, BlockModelRenderer renderer, BlockPos pos, IBlockAccess world, RenderChunk chunk,
                             ChunkCompileTaskGenerator task) {
        CompiledChunk compiled = task.getCompiledChunk();
        for (EnumWorldBlockLayer layer : ORDER) {
            int n = pending.quads.size();
            for (int i = 0; i < n; ) {
                if (pending.layers.get(i) != layer.ordinal()) {
                    i++;
                    continue;
                }
                // A run of this layer's quads with one tint block, drawn together.
                IBlockState tint = pending.tints.get(i);
                List<BakedQuad> run = new ArrayList<>();
                int j = i;
                for (; j < n; j++) {
                    if (pending.layers.get(j) == layer.ordinal()) {
                        if (pending.tints.get(j) != tint) {
                            break;
                        }
                        run.add(pending.quads.get(j));
                    }
                }
                i = j;
                WorldRenderer buffer = task.getRegionRenderCacheBuilder().getWorldRendererByLayer(layer);
                if (!compiled.isLayerStarted(layer)) {
                    compiled.setLayerStarted(layer);
                    BlockPos origin = chunk.getPosition();
                    buffer.begin(7, DefaultVertexFormats.BLOCK);
                    buffer.setTranslation(-origin.getX(), -origin.getY(), -origin.getZ());
                }
                int first = buffer.vertexCount;
                IBakedModel model = Colors.model(new Quads(run), tint, pos, world);
                Block block = tint.getBlock();
                boolean drew = pending.smooth
                        ? renderer.renderModelAmbientOcclusion(world, model, block, pos, buffer, false)
                        : renderer.renderModelStandard(world, model, block, pos, buffer, false);
                Builds.stamp(buffer, first, state);
                if (drew) {
                    compiled.setLayerUsed(layer);
                }
            }
        }
    }

    /**
     * The block's emissive quads, into the cutout mipped layer if the block was drawn into the solid one, else into the
     * block's own: lit at block light 15 with the sky light of their side, tinted as the block.
     */
    private static void drawEmissive(Pending pending, IBlockState state, BlockPos pos, IBlockAccess world, WorldRenderer drawn,
                                     RenderChunk chunk, ChunkCompileTaskGenerator task) {
        EnumWorldBlockLayer layer = EnumWorldBlockLayer.CUTOUT_MIPPED;
        for (EnumWorldBlockLayer l : EnumWorldBlockLayer.values()) {
            if (l != EnumWorldBlockLayer.SOLID && task.getRegionRenderCacheBuilder().getWorldRendererByLayer(l) == drawn) {
                layer = l;
            }
        }
        CompiledChunk compiled = task.getCompiledChunk();
        WorldRenderer buffer = task.getRegionRenderCacheBuilder().getWorldRendererByLayer(layer);
        if (!compiled.isLayerStarted(layer)) {
            compiled.setLayerStarted(layer);
            BlockPos origin = chunk.getPosition();
            buffer.begin(7, DefaultVertexFormats.BLOCK);
            buffer.setTranslation(-origin.getX(), -origin.getY(), -origin.getZ());
        }
        Block block = state.getBlock();
        int first = buffer.vertexCount;
        for (int i = 0; i < pending.emissive.size(); i++) {
            BakedQuad quad = pending.emissive.get(i);
            EnumFacing side = pending.emissiveSides.get(i);
            int light = block.getMixedBrightnessForBlock(world, side == null ? pos : pos.offset(side)) | 0xF0;
            buffer.addVertexData(quad.getVertexData());
            buffer.putBrightness4(light, light, light, light);
            if (quad.hasTintIndex()) {
                int color = block.colorMultiplier(world, pos, quad.getTintIndex());
                float r = (color >> 16 & 255) / 255.0F;
                float g = (color >> 8 & 255) / 255.0F;
                float b = (color & 255) / 255.0F;
                buffer.putColorMultiplier(r, g, b, 4);
                buffer.putColorMultiplier(r, g, b, 3);
                buffer.putColorMultiplier(r, g, b, 2);
                buffer.putColorMultiplier(r, g, b, 1);
            }
            buffer.putPosition(pos.getX(), pos.getY(), pos.getZ());
        }
        Builds.stamp(buffer, first, state);
        compiled.setLayerUsed(layer);
    }

    /**
     * An overlay quad: the face of a whole cube that {@code source} lies on, with vanilla's full-face texture
     * coordinates of {@code tile} and the face's shade. The source's vertex order (the game's for that face, which
     * smooth lighting relies on) and its other data (Forge's normal) are kept.
     */
    private static BakedQuad quad(BakedQuad source, TextureAtlasSprite tile, int tintIndex) {
        int[] data = source.getVertexData().clone();
        int stride = data.length / 4;
        EnumFacing face = source.getFace();
        int axis = face.getAxis().ordinal();
        float depth = face.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE ? 1 : 0;
        int shade = shade(face);
        for (int i = 0; i < 4; i++) {
            int at = i * stride;
            // Exact corners: Forge's baking leaves the source's a little off 0 and 1.
            for (int c = 0; c < 3; c++) {
                data[at + c] = Float.floatToRawIntBits(c == axis ? depth : Math.round(Float.intBitsToFloat(data[at + c])));
            }
            float x = Float.intBitsToFloat(data[at]);
            float y = Float.intBitsToFloat(data[at + 1]);
            float z = Float.intBitsToFloat(data[at + 2]);
            float u;
            float v;
            switch (face) {
                case DOWN -> {
                    u = x;
                    v = 1 - z;
                }
                case UP -> {
                    u = x;
                    v = z;
                }
                case NORTH -> {
                    u = 1 - x;
                    v = 1 - y;
                }
                case SOUTH -> {
                    u = x;
                    v = 1 - y;
                }
                case WEST -> {
                    u = z;
                    v = 1 - y;
                }
                default -> {
                    u = 1 - z;
                    v = 1 - y;
                }
            }
            data[at + 3] = shade;
            data[at + 4] = Float.floatToRawIntBits(tile.getInterpolatedU(u * 16));
            data[at + 5] = Float.floatToRawIntBits(tile.getInterpolatedV(v * 16));
        }
        return new BakedQuad(data, tintIndex, face);
    }

    /** {@code FaceBakery.getFaceShadeColor}: the colour a shaded face is baked with. */
    private static int shade(EnumFacing face) {
        float brightness = switch (face) {
            case DOWN -> 0.5F;
            case UP -> 1.0F;
            case NORTH, SOUTH -> 0.8F;
            default -> 0.6F;
        };
        int c = Math.max(0, Math.min(255, (int) (brightness * 255.0F)));
        return 0xFF000000 | c << 16 | c << 8 | c;
    }

    /** A model of nothing but some quads, drawn without a side test. */
    private record Quads(List<BakedQuad> quads) implements IBakedModel {
        @Override
        public List<BakedQuad> getFaceQuads(EnumFacing facing) {
            return List.of();
        }

        @Override
        public List<BakedQuad> getGeneralQuads() {
            return quads;
        }

        @Override
        public boolean isAmbientOcclusion() {
            return true;
        }

        @Override
        public boolean isGui3d() {
            return false;
        }

        @Override
        public boolean isBuiltInRenderer() {
            return false;
        }

        @Override
        public TextureAtlasSprite getParticleTexture() {
            return null;
        }

        @Override
        public ItemCameraTransforms getItemCameraTransforms() {
            return ItemCameraTransforms.DEFAULT;
        }
    }
}
