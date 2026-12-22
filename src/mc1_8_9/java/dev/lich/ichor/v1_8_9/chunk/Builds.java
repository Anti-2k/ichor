package dev.lich.ichor.v1_8_9.chunk;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.lich.ichor.Config;
import dev.lich.ichor.options.Options;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BlockModelRenderer;
import net.minecraft.client.renderer.RegionRenderCache;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.EnumWorldBlockLayer;
import dev.lich.ichor.gl.Terrain;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.world.IBlockAccess;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 1.8.9's chunk builds with the mod's {@link ModelMesher} (Chunk Mesher Ichor): where the game's
 * {@code BlockRendererDispatcher.renderBlock} has a block model drawn for a chunk section, the mesher draws it
 * instead, so the model chosen, Better Grass and Better Snow stay the game's and the mod's as before. Not with Forge,
 * whose own lighting pipeline draws block models differently.
 */
public final class Builds {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final boolean FORGE = Builds.class.getClassLoader().getResource("net/minecraftforge/common/MinecraftForge.class") != null;
    private static final ThreadLocal<ModelMesher> MESHERS = ThreadLocal.withInitial(ModelMesher::new);
    private static final ThreadLocal<long[]> STARTS = ThreadLocal.withInitial(() -> new long[1]);
    /** Bumped when the game reloads its renderers: what the meshers know of the blocks is out of date then. */
    private static volatile int epoch;
    private static final AtomicLong builtSections = new AtomicLong();
    private static final AtomicLong buildNanos = new AtomicLong();
    private static final AtomicLong checkedBlocks = new AtomicLong();
    /** How the quads of a layer's buffer face ({@link #group}), until its display list is compiled. */
    private static final Map<WorldRenderer, Terrain.Faces> FACES = new ConcurrentHashMap<>();
    private static final AtomicLong differentBlocks = new AtomicLong();

    private Builds() {
    }

    /** {@code RenderGlobal.loadRenderers}. */
    public static void reset() {
        epoch++;
    }

    /** Whether the mesher draws the block models of chunk sections. */
    private static boolean active() {
        return !FORGE && Options.CHUNK_MESHER.get() == Options.Mesher.ICHOR;
    }

    /** In place of {@code blockModelRenderer.renderModel(world, model, state, pos, buffer)} in {@code renderBlock}. */
    public static boolean renderModel(Operation<Boolean> original, BlockModelRenderer renderer, IBlockAccess world, IBakedModel model,
                                      IBlockState state, BlockPos pos, WorldRenderer buffer) {
        if (!(world instanceof RegionRenderCache) || !active()) {
            return original.call(renderer, world, model, state, pos, buffer);
        }
        ModelMesher mesher = MESHERS.get();
        if (!mesher.covers(world, pos)) {
            mesher.begin((RegionRenderCache) world, pos.getX() & ~15, pos.getY() & ~15, pos.getZ() & ~15, epoch);
        }
        if (Config.CHECK_MESHER) {
            return check(original, renderer, mesher, world, model, state, pos, buffer);
        }
        return mesher.render(model, state, pos, buffer);
    }

    /**
     * Whether {@code BlockFluidRenderer.renderFluid} would draw any face of the liquid in a chunk build: it asks the
     * same six questions, but only after working out the block's colour (a blend of the biomes around, and custom
     * colours), which every liquid block under the surface paid for nothing. Most of a sea's blocks show no face.
     */
    public static boolean liquidShows(IBlockAccess world, IBlockState state, BlockPos pos) {
        if (!(world instanceof RegionRenderCache)) {
            return true;
        }
        Block block = state.getBlock();
        int x = pos.getX();
        int y = pos.getY();
        int z = pos.getZ();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        return block.shouldSideBeRendered(world, at.set(x, y + 1, z), EnumFacing.UP)
                || block.shouldSideBeRendered(world, at.set(x, y - 1, z), EnumFacing.DOWN)
                || block.shouldSideBeRendered(world, at.set(x, y, z - 1), EnumFacing.NORTH)
                || block.shouldSideBeRendered(world, at.set(x, y, z + 1), EnumFacing.SOUTH)
                || block.shouldSideBeRendered(world, at.set(x - 1, y, z), EnumFacing.WEST)
                || block.shouldSideBeRendered(world, at.set(x + 1, y, z), EnumFacing.EAST);
    }

    /**
     * {@code ichor.debug.checkMesher}: draws the model with the game's renderer, then over it with the mesher, and
     * logs the first few blocks whose vertices differ in any bit. What the mesher drew is kept.
     */
    private static boolean check(Operation<Boolean> original, BlockModelRenderer renderer, ModelMesher mesher, IBlockAccess world,
                                 IBakedModel model, IBlockState state, BlockPos pos, WorldRenderer buffer) {
        int start = buffer.vertexCount;
        int size = buffer.getVertexFormat().getIntegerSize();
        boolean gameDrawn = original.call(renderer, world, model, state, pos, buffer);
        int[] expected = ints(buffer, start * size, buffer.vertexCount * size);
        buffer.vertexCount = start;
        boolean drawn = mesher.render(model, state, pos, buffer);
        int[] actual = ints(buffer, start * size, buffer.vertexCount * size);
        long blocks = checkedBlocks.incrementAndGet();
        if (gameDrawn != drawn || !Arrays.equals(expected, actual)) {
            if (differentBlocks.getAndIncrement() < 20) {
                int at = Arrays.mismatch(expected, actual);
                LOG.warn("Ichor: mesher check: {} at {} differs: game drew {} ({} ints), mesher {} ({} ints); first at int {}: game {}, mesher {}",
                        state, pos, gameDrawn, expected.length, drawn, actual.length, at,
                        at >= 0 && at < expected.length ? Integer.toHexString(expected[at]) : "-",
                        at >= 0 && at < actual.length ? Integer.toHexString(actual[at]) : "-");
            }
        }
        if (blocks % 1_000_000 == 0) {
            LOG.info("Ichor: mesher check: {} blocks meshed both ways, {} differ", blocks, differentBlocks.get());
        }
        return drawn;
    }

    private static int[] ints(WorldRenderer buffer, int from, int to) {
        int[] values = new int[to - from];
        for (int i = from; i < to; i++) {
            values[i - from] = buffer.rawIntBuffer.get(i);
        }
        return values;
    }

    /**
     * The block's state in its vertices, those of {@code buffer} from {@code first} on, for a shader pack
     * ({@link Terrain#stamp}). On the builder thread, right after it's drawn.
     */
    public static void stamp(WorldRenderer buffer, int first, IBlockState state) {
        if (Terrain.stamping() && first < buffer.vertexCount && buffer.getVertexFormat() == DefaultVertexFormats.BLOCK) {
            Block block = state.getBlock();
            int stride = buffer.getVertexFormat().getIntegerSize();
            // The lightmap coordinate is the last of the format's ints.
            Terrain.stamp(buffer.rawIntBuffer, (first + 1) * stride - 1, buffer.vertexCount * stride, stride,
                    Block.getIdFromBlock(block) << 4 | block.getMetaFromState(state) & 15);
        }
    }

    /**
     * After {@code RenderChunk.postRenderBlocks} on the builder thread: the quads of an opaque layer put in order of
     * the way they face, for face culling ({@link Terrain#group}), with Vulkan and Compact Terrain. The translucent
     * layer is sorted back to front instead.
     */
    public static void group(EnumWorldBlockLayer layer, WorldRenderer buffer) {
        int vertices = buffer.vertexCount;
        if (layer == EnumWorldBlockLayer.TRANSLUCENT || vertices < 4 || buffer.getVertexFormat() != DefaultVertexFormats.BLOCK
                || !Terrain.packing()) {
            FACES.remove(buffer);
            return;
        }
        int stride = buffer.getVertexFormat().getIntegerSize();
        int[] data = new int[vertices * stride];
        buffer.rawIntBuffer.get(0, data);
        Terrain.Faces faces = Terrain.group(data, vertices, stride);
        buffer.rawIntBuffer.put(0, data);
        FACES.put(buffer, faces);
    }

    /** At the start of {@code ChunkRenderDispatcher.uploadDisplayList} (render thread): what {@link #group} found. */
    public static Terrain.Faces faces(WorldRenderer buffer) {
        return FACES.remove(buffer);
    }

    /** At the start of {@code RenderChunk.rebuildChunk}, for {@code ichor.debug.statsEvery}. */
    public static void started() {
        if (Config.STATS_EVERY > 0) {
            STARTS.get()[0] = System.nanoTime();
        }
    }

    /** At its end. */
    public static void finished() {
        if (Config.STATS_EVERY > 0) {
            buildNanos.addAndGet(System.nanoTime() - STARTS.get()[0]);
            long sections = builtSections.incrementAndGet();
            if (sections % 2000 == 0) {
                LOG.info("Ichor: chunk builds: {} sections, {} ms each, mesher {}", sections,
                        String.format("%.3f", buildNanos.getAndSet(0) / 2000 / 1e6), active() ? "Ichor" : "game");
            }
        }
    }
}
