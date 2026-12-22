package dev.lich.ichor.v1_7_10.chunk;

import dev.lich.ichor.Config;
import dev.lich.ichor.gl.Terrain;
import dev.lich.ichor.options.Options;
import dev.lich.ichor.patch.Settings;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBlocks;
import dev.lich.ichor.v1_7_10.BakedChests;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.shader.TesselatorVertexState;
import net.minecraft.client.util.QuadComparator;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MathHelper;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.chunk.Chunk;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Arrays;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Builds 1.7.10's chunk sections ({@code WorldRenderer}s) on worker threads; the game builds them all on the main
 * thread, a few per frame, which is where its stutter when moving comes from.
 * <p>
 * {@code RenderGlobal.updateRenderers} calls {@link #update} where it would build a section. That takes the section's
 * {@code ChunkCache} on the main thread (it reads the world's chunk map; a {@link SectionCopy}, which a worker fills
 * with the section's blocks and light first) and queues a job, nearest section first. A worker draws the section's
 * blocks into its own Tessellator ({@link Tessellators}), full cubes with the mod's {@link CubeMesher} (Chunk Mesher VM
 * Render) and everything else with the game's own {@code RenderBlocks}, and hands the vertices back as a
 * {@code TesselatorVertexState}; the main thread then compiles them into the section's display lists
 * ({@link #uploadFinished}) as {@code WorldRenderer.postRenderBlocks} does. With Vulkan and Compact Terrain the worker
 * also puts them in the renderer's compact vertex format ({@link Terrain#pack}), so that compiling a list is a copy
 * rather than the Tessellator's draw and the conversions of every vertex behind it.
 * <p>
 * Translucent faces are sorted back to front on the workers too, as {@code Tessellator.getVertexState} sorts them (the
 * game's comparator and queue, so the order is the same): once when the section is built, for where the camera was
 * when it was queued, and again ({@link #resort}) whenever {@code RenderGlobal.sortAndRender} re-sorts the 27 nearest
 * sections after the camera has moved a block, which the game does on the main thread.
 * <p>
 * Only blocks whose drawing reads nothing that another thread changes are drawn on a worker. The game's renderers for
 * slabs, stairs, fences, doors and most other shapes set the block's bounding box, which the main thread sets too for
 * collisions, before drawing it: a worker sets and reads bounds of its own ({@link BlockBounds}). Every vanilla render
 * type is drawn on a worker but the flower pot's (it reads its tile entity, which reading from another thread may
 * create). Mods' render types, the blocks of mods whose own {@code setBlockBoundsBasedOnState} may read anything, and
 * the block the camera is in are drawn on the main thread when the section is uploaded, appended to the worker's
 * vertices. A section that fails on a worker is built by the game on the main thread.
 */
public final class ChunkBuilder {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    /** The flower pot's render type: it reads the pot's tile entity. */
    private static final int FLOWER_POT = 33;
    /** The highest of vanilla's render types; mods' are above. */
    private static final int LAST_VANILLA_TYPE = 41;
    /** Whether a block class keeps the bounds Block gives it: no {@code setBlockBoundsBasedOnState} of its own. */
    private static final ClassValue<Boolean> FIXED_BOUNDS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                // SRG name of setBlockBoundsBasedOnState, which is what the game runs with.
                return type.getMethod("func_149719_a", IBlockAccess.class, int.class, int.class, int.class).getDeclaringClass() == Block.class;
            } catch (NoSuchMethodException e) {
                return false;
            }
        }
    };
    /** Whether a block class's bounds come from vanilla's code: Block's fixed ones or a vanilla block's {@code setBlockBoundsBasedOnState}. */
    private static final ClassValue<Boolean> VANILLA_BOUNDS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("func_149719_a", IBlockAccess.class, int.class, int.class, int.class).getDeclaringClass().getName()
                        .startsWith("net.minecraft.");
            } catch (NoSuchMethodException e) {
                return false;
            }
        }
    };
    /** Sections queued and not yet built, per builder thread, at most: enough to keep them busy until the next frame. */
    private static final int IN_FLIGHT_PER_THREAD = 8;
    /** The game builds sections within this squared distance of the camera at once, before the others. */
    private static final float NEAR = 272;
    /** Sections queued and not yet built; a new counter for each {@link #epoch}, as {@link #reset} drops the queued ones. */
    private static AtomicInteger inFlight = new AtomicInteger();
    /** Main-thread upload time per call of {@code updateRenderers}. */
    private static final long UPLOAD_BUDGET = 3_000_000;

    private static final ConcurrentLinkedQueue<Result> finished = new ConcurrentLinkedQueue<>();
    private static final ConcurrentLinkedQueue<Sorted> sorted = new ConcurrentLinkedQueue<>();
    /** Per section, the number of its last re-sort; an older one's result is dropped. Main thread only. */
    private static final Map<WorldRenderer, Integer> sortRequests = new IdentityHashMap<>();
    /** Per section, the number of its last queued job; a result of an older one is dropped. Main thread only. */
    private static final Map<WorldRenderer, Integer> generations = new IdentityHashMap<>();
    /** Bumped when the game recreates its sections; results from before are dropped. */
    private static int epoch;
    private static ThreadPoolExecutor pool;
    private static int poolThreads;
    private static boolean warned;
    /** ichor.debug.statsEvery: sections built (not air only), and the time spent on them and on copying them. */
    private static final AtomicLong builtSections = new AtomicLong();
    private static final AtomicLong buildNanos = new AtomicLong();
    private static final AtomicLong copyNanos = new AtomicLong();
    /** ichor.debug.statsEvery: blocks of built sections drawn on the main thread ({@link #apply}). */
    private static final AtomicLong mainThreadBlocks = new AtomicLong();
    /** ichor.debug.statsEvery: the same per kind of block, the most of them logged with the count. */
    private static final Map<Block, AtomicLong> mainThreadKinds = new ConcurrentHashMap<>();
    /** ichor.debug.checkMesher: sections and blocks checked, and those that differed. */
    private static final AtomicLong checkedSections = new AtomicLong();
    private static final AtomicLong checkedBlocks = new AtomicLong();
    private static final AtomicLong differentBlocks = new AtomicLong();
    private static final AtomicLong differentCopies = new AtomicLong();
    /** Chunk Mesher is Ichor, as when the sections were last recreated: a build never mixes both. */
    private static volatile boolean mesher = Options.CHUNK_MESHER.get() == Options.Mesher.ICHOR;

    private ChunkBuilder() {
    }

    /** Whether a block class keeps the bounds Block gives it: no {@code setBlockBoundsBasedOnState} of its own. */
    static boolean fixedBounds(Class<?> type) {
        return FIXED_BOUNDS.get(type);
    }

    /** Whether a builder thread may draw the block, of render type {@code type}: see the class's description. */
    static boolean onWorker(Block block, int type) {
        if (type == -1) {
            // Not drawn: renderBlockByRenderType returns at once.
            return true;
        }
        if (type > LAST_VANILLA_TYPE) {
            return ModRenderers.onWorker(type);
        }
        return type <= LAST_VANILLA_TYPE && type != FLOWER_POT && VANILLA_BOUNDS.get(block.getClass());
    }

    /** Whether sections are built on workers (Chunk Builder Threads isn't 0). */
    public static boolean threaded() {
        return Options.CHUNK_THREADS.get() > 0;
    }

    /** {@code RenderGlobal.loadRenderers}: forgets every queued and finished job, and starts the workers anew if their number changed. */
    public static void reset() {
        mesher = Options.CHUNK_MESHER.get() == Options.Mesher.ICHOR;
        epoch++;
        inFlight = new AtomicInteger();
        generations.clear();
        finished.clear();
        sortRequests.clear();
        sorted.clear();
        int threads = Options.CHUNK_THREADS.get();
        if (pool != null && poolThreads != threads) {
            pool.shutdownNow();
            pool = null;
        }
        if (pool != null) {
            pool.getQueue().clear();
        }
    }

    /**
     * At the start of {@code WorldRenderer.setPosition}: if the section goes somewhere else, its queued job is out of
     * date. The game sets every section's position whenever the camera has moved a few blocks, mostly to where it is.
     */
    public static void moved(WorldRenderer renderer, int x, int y, int z) {
        if (x != renderer.posX || y != renderer.posY || z != renderer.posZ) {
            generations.merge(renderer, 1, Integer::sum);
            Culling.moved(renderer);
        }
    }

    /**
     * In place of {@code renderer.updateRenderer(view)} in {@code RenderGlobal.updateRenderers}. Without builder threads
     * the section is built here, on the main thread, as the game would, but with the copy and the mesher (Chunk Mesher
     * Ichor); with Chunk Mesher Game it's the game's own build.
     */
    public static void update(WorldRenderer renderer, EntityLivingBase view) {
        update(renderer, view, false);
    }

    /** {@link #update}; {@code now}: built on the main thread at once even with builder threads. */
    private static void update(WorldRenderer renderer, EntityLivingBase view, boolean now) {
        if (renderer.worldObj == null || !threaded() && !mesher) {
            renderer.updateRenderer(view);
            return;
        }
        if (!renderer.needsUpdate) {
            return;
        }
        renderer.needsUpdate = false;
        int generation = generations.merge(renderer, 1, Integer::sum);
        int x = renderer.posX;
        int y = renderer.posY;
        int z = renderer.posZ;
        SectionCopy cache = new SectionCopy(renderer.worldObj, x, y, z);
        if (cache.extendedLevelsInChunkCache()) {
            // Nothing but air: what updateRenderer does then.
            Culling.built(renderer, Visibility.ALL);
            apply(new Result(renderer, generation, epoch, null), view);
            return;
        }
        EntityLivingBase camera = Minecraft.getMinecraft().renderViewEntity;
        Job job = new Job(renderer, generation, epoch, inFlight, cache, Terrain.packing(), MathHelper.floor_double(camera.posX),
                MathHelper.floor_double(camera.posY), MathHelper.floor_double(camera.posZ), renderer.distanceToEntitySquared(camera),
                (float) view.posX, (float) view.posY, (float) view.posZ);
        if (threaded() && !now) {
            job.inFlight.incrementAndGet();
            pool().execute(job);
        } else {
            finish(job.build(), view);
        }
    }

    private static ThreadPoolExecutor pool() {
        if (pool == null) {
            int threads = Math.max(1, Options.CHUNK_THREADS.get());
            AtomicInteger number = new AtomicInteger();
            pool = new ThreadPoolExecutor(threads, threads, 30, TimeUnit.SECONDS, new PriorityBlockingQueue<>(),
                    task -> new Tessellators.Worker(task, "Ichor chunk builder " + number.incrementAndGet()));
            poolThreads = Options.CHUNK_THREADS.get();
            LOG.info("Ichor: building chunk sections on " + threads + " threads");
        }
        return pool;
    }

    /**
     * {@code RenderGlobal.updateRenderers} with builder threads: compiles finished sections, then queues the sections
     * waiting for a build in the game's order, but in one pass over them. The game ranks the whole list on every call
     * (a distance and a few comparisons for each), to build all the near sections and the best two of the rest, and
     * {@code EntityRenderer} calls it again and again while the frame has time left: that was a quarter of the main
     * thread while flying over new terrain. Here the near ones are queued at once too, then as many of the rest as
     * keep the builders busy ({@link #IN_FLIGHT_PER_THREAD}), the visible (in the frustum and reached by
     * {@link Culling}) first, then the nearest, as {@code RenderSorter} orders them. Returns true, the game's "done":
     * nothing more is queued until the next frame.
     */
    public static boolean updateRenderers(List<WorldRenderer> pending, EntityLivingBase view) {
        uploadFinished(view);
        int free = Math.max(0, Math.max(1, Options.CHUNK_THREADS.get()) * IN_FLIGHT_PER_THREAD - inFlight.get());
        // The best "free" far sections so far, by key: their index in the list, and which is the worst of them.
        int[] best = new int[free];
        double[] keys = new double[free];
        int count = 0;
        int worst = 0;
        boolean taken = false;
        for (int i = 0, size = pending.size(); i < size; i++) {
            WorldRenderer renderer = pending.get(i);
            if (renderer == null) {
                continue;
            }
            float distance = renderer.distanceToEntitySquared(view);
            if (distance <= NEAR) {
                // Next to the camera: in this frame, as the game builds them, unless Always Defer Chunk Updates.
                update(renderer, view, !Options.ALWAYS_DEFER.on());
                pending.set(i, null);
                taken = true;
                continue;
            }
            double key = renderer.isInFrustum ? distance : distance + 1e12;
            if (count < free) {
                best[count] = i;
                keys[count] = key;
                if (key > keys[worst]) {
                    worst = count;
                }
                count++;
            } else if (free > 0 && key < keys[worst]) {
                best[worst] = i;
                keys[worst] = key;
                for (int j = 0; j < count; j++) {
                    if (keys[j] > keys[worst]) {
                        worst = j;
                    }
                }
            }
        }
        // Nearest first into the builders' queue (it orders by distance too, but a thread may be idle now).
        Integer[] order = new Integer[count];
        for (int j = 0; j < count; j++) {
            order[j] = j;
        }
        Arrays.sort(order, (a, b) -> Double.compare(keys[a], keys[b]));
        for (int j : order) {
            update(pending.get(best[j]), view);
            pending.set(best[j], null);
            taken = true;
        }
        if (taken) {
            pending.removeIf(Objects::isNull);
        }
        return true;
    }

    /**
     * In place of {@code renderer.updateRendererSort(view)} in {@code RenderGlobal.sortAndRender}: with builder threads,
     * a worker sorts the section's translucent faces for where the camera is now, and {@link #uploadFinished} compiles
     * them, if they're still the section's.
     */
    public static void resort(WorldRenderer renderer, EntityLivingBase view) {
        // Translucent Blocks Fast: faces stay as sorted when the section was built.
        if (!Settings.sortTranslucent(Minecraft.getMinecraft().gameSettings.fancyGraphics)) {
            return;
        }
        if (!threaded() || renderer.worldObj == null) {
            renderer.updateRendererSort(view);
            return;
        }
        TesselatorVertexState state = renderer.vertexState;
        if (state == null || renderer.skipRenderPass[1]) {
            return;
        }
        int request = sortRequests.merge(renderer, 1, Integer::sum);
        pool().execute(new Sort(renderer, request, epoch, state, Terrain.packing(), (float) view.posX + (float) -renderer.posX,
                (float) view.posY + (float) -renderer.posY, (float) view.posZ + (float) -renderer.posZ));
    }

    /**
     * {@code Tessellator.getVertexState(x, y, z)} without the Tessellator: the quads of {@code state} ordered farthest
     * first from x, y, z (relative to the section, as the Tessellator's translation makes it), by the game's own
     * comparator and priority queue, so ties come out in the same order.
     */
    private static TesselatorVertexState sort(TesselatorVertexState state, float x, float y, float z) {
        int[] buffer = state.getRawBuffer();
        int size = state.getRawBufferIndex();
        @SuppressWarnings("unchecked")
        PriorityQueue<Integer> queue = new PriorityQueue<Integer>(Math.max(1, size), new QuadComparator(buffer, x, y, z));
        for (int i = 0; i < size; i += 32) {
            queue.add(i);
        }
        int[] result = new int[size];
        for (int i = 0; !queue.isEmpty(); i += 32) {
            System.arraycopy(buffer, queue.remove(), result, i, 32);
        }
        return new TesselatorVertexState(result, size, state.getVertexCount(), state.getHasTexture(), state.getHasBrightness(),
                state.getHasNormals(), state.getHasColor());
    }

    /**
     * Compiles a section's translucent pass from faces sorted on a worker: {@code updateRendererSort} without its sort
     * ({@code postRenderBlocks} sorts the pass unless it's skipped).
     */
    private static void compileSorted(WorldRenderer renderer, TesselatorVertexState state, Terrain.Packed packed, EntityLivingBase view) {
        renderer.preRenderBlocks(1);
        if (packed == null || !Terrain.add(packed)) {
            Tessellator.instance.setVertexState(state);
        }
        renderer.skipRenderPass[1] = true;
        renderer.postRenderBlocks(1, view);
        renderer.skipRenderPass[1] = false;
        renderer.vertexState = state;
    }

    /** At the start of {@code RenderGlobal.updateRenderers}: compiles re-sorted sections, then finished ones for up to {@link #UPLOAD_BUDGET}. */
    public static void uploadFinished(EntityLivingBase view) {
        long end = System.nanoTime() + UPLOAD_BUDGET;
        Sorted sort;
        while ((sort = sorted.poll()) != null) {
            WorldRenderer renderer = sort.renderer;
            Integer request = sortRequests.get(renderer);
            // Only the last re-sort, of the faces the section still has.
            if (sort.epoch == epoch && request != null && request == sort.request && renderer.worldObj != null
                    && renderer.vertexState == sort.source && !renderer.skipRenderPass[1]) {
                compileSorted(renderer, sort.result, sort.packed, view);
            }
        }
        Result result;
        while ((result = finished.poll()) != null) {
            Integer generation = generations.get(result.renderer);
            if (result.epoch != epoch || generation == null || generation != result.generation || result.renderer.worldObj == null) {
                continue;
            }
            finish(result, view);
            if (System.nanoTime() > end) {
                break;
            }
        }
    }

    /** Puts a built section in place, or has the game build it if the build failed. */
    private static void finish(Result result, EntityLivingBase view) {
        if (result.failure != null) {
            if (!warned) {
                warned = true;
                LOG.warn("Ichor: a chunk section failed to build; the game builds it (and any later ones that fail)", result.failure);
            }
            result.renderer.needsUpdate = true;
            result.renderer.updateRenderer(view);
        } else {
            Culling.built(result.renderer, result.visibility);
            apply(result, view);
        }
    }

    /** What the rest of {@code WorldRenderer.updateRenderer} does, with the worker's vertices in place of drawing. */
    private static void apply(Result result, EntityLivingBase view) {
        WorldRenderer renderer = result.renderer;
        Arrays.fill(renderer.skipRenderPass, true);
        Set<TileEntity> before = new HashSet<>(castList(renderer.tileEntityRenderers));
        renderer.tileEntityRenderers.clear();
        if (result.passes != null) {
            WorldRenderer.chunksUpdated++;
            for (int i = 0; i < result.tileEntities.size(); i++) {
                int position = result.tileEntities.get(i);
                if (result.baked(position)) {
                    continue;
                }
                TileEntity tile = renderer.worldObj.getTileEntity(renderer.posX + (position & 15), renderer.posY + (position >> 8 & 15),
                        renderer.posZ + (position >> 4 & 15));
                if (tile != null && TileEntityRendererDispatcher.instance.hasSpecialRenderer(tile)) {
                    addTo(renderer.tileEntityRenderers, tile);
                }
            }
            renderer.bytesDrawn = 0;
            renderer.vertexState = null;
            RenderBlocks blocks = null;
            Tessellator tessellator = Tessellator.instance;
            for (int pass = 0; pass < 2 && result.passes[pass] != null; pass++) {
                Pass built = result.passes[pass];
                if (!built.blocks) {
                    continue;
                }
                renderer.preRenderBlocks(pass);
                // Quads the worker packed go into the list as they are; the Tessellator is left empty.
                boolean packed = built.packed != null && built.mainThread.size() == 0 && Terrain.add(built.packed);
                if (built.vertices != null && !packed) {
                    tessellator.setVertexState(built.vertices);
                }
                boolean drawn = built.drawn;
                for (int i = 0; i < built.mainThread.size(); i++) {
                    int position = built.mainThread.get(i);
                    int x = renderer.posX + (position & 15);
                    int y = renderer.posY + (position >> 8 & 15);
                    int z = renderer.posZ + (position >> 4 & 15);
                    if (blocks == null) {
                        blocks = new RenderBlocks(result.cache);
                    }
                    Block block = result.cache.getBlock(x, y, z);
                    // Right before the draw, as in Forge's loop: most overrides keep the pass for their renderer.
                    if (RenderPasses.kind(block) != RenderPasses.NONE && !RenderPasses.canRenderInPass(block, pass)) {
                        continue;
                    }
                    int first = tessellator.rawBufferIndex;
                    drawn |= blocks.renderBlockByRenderType(block, x, y, z);
                    if (Config.STATS_EVERY > 0) {
                        mainThreadBlocks.incrementAndGet();
                        mainThreadKinds.computeIfAbsent(block, kind -> new AtomicLong()).incrementAndGet();
                    }
                    if (pass == built.insidePass && position == built.inside) {
                        blocks.setRenderFromInside(true);
                        blocks.setRenderAllFaces(true);
                        blocks.renderBlockByRenderType(block, x, y, z);
                        blocks.setRenderFromInside(false);
                        blocks.setRenderAllFaces(false);
                    }
                    if (Terrain.stamping()) {
                        stamp(tessellator, first, block, result.cache.getBlockMetadata(x, y, z));
                    }
                }
                if (drawn) {
                    renderer.skipRenderPass[pass] = false;
                }
                if (pass == 1 && built.sorted != null && built.mainThread.size() == 0 && !renderer.skipRenderPass[1]) {
                    // Sorted on the worker already.
                    if (!packed) {
                        tessellator.setVertexState(built.sorted);
                    }
                    renderer.skipRenderPass[1] = true;
                    renderer.postRenderBlocks(1, view);
                    renderer.skipRenderPass[1] = false;
                    renderer.vertexState = built.sorted;
                } else {
                    renderer.postRenderBlocks(pass, view);
                }
            }
        }
        List<Object> tiles = castList(renderer.tileEntities);
        Set<TileEntity> now = new HashSet<>(castList(renderer.tileEntityRenderers));
        Set<TileEntity> added = new HashSet<>(now);
        added.removeAll(before);
        tiles.addAll(added);
        before.removeAll(now);
        tiles.removeAll(before);
        renderer.isChunkLit = true;
        renderer.isInitialized = true;
    }

    /** The block's state in the vertices drawn since {@code first}, for a shader pack ({@link Terrain#stamp}). */
    private static void stamp(Tessellator tessellator, int first, Block block, int meta) {
        if (first < tessellator.rawBufferIndex) {
            // A vertex is 8 ints, the last its lightmap coordinate.
            Terrain.stamp(tessellator.rawBuffer, first + 7, tessellator.rawBufferIndex, 8, Block.getIdFromBlock(block) << 4 | meta & 15);
        }
    }

    /** ichor.debug.statsEvery: the kinds of block drawn most on the main thread since the last time, and why. */
    private static void logMainThreadKinds() {
        Map.Entry<?, ?>[] kinds = mainThreadKinds.entrySet().toArray(new Map.Entry<?, ?>[0]);
        mainThreadKinds.clear();
        if (kinds.length == 0) {
            return;
        }
        Arrays.sort(kinds, (a, b) -> Long.compare(((AtomicLong) b.getValue()).get(), ((AtomicLong) a.getValue()).get()));
        StringBuilder text = new StringBuilder("Ichor: chunk builds: blocks drawn on the main thread, by kind:");
        for (int i = 0; i < Math.min(15, kinds.length); i++) {
            Block block = (Block) kinds[i].getKey();
            text.append("\n    ").append(((AtomicLong) kinds[i].getValue()).get()).append(' ').append(Block.blockRegistry.getNameForObject(block))
                    .append(" (").append(block.getClass().getName()).append("): ").append(whyMainThread(block));
        }
        LOG.info(text);
    }

    /** Why {@link #onWorker} keeps a block off the builder threads, for the statistics. */
    private static String whyMainThread(Block block) {
        int type = block.getRenderType();
        if (RenderPasses.kind(block) == RenderPasses.STATEFUL) {
            return "canRenderInPass keeps the pass, render type " + type;
        }
        if (type > LAST_VANILLA_TYPE) {
            return "render type " + type + ", " + renderingHandler(type);
        }
        if (type == FLOWER_POT) {
            return "flower pot";
        }
        if (!VANILLA_BOUNDS.get(block.getClass())) {
            try {
                return "setBlockBoundsBasedOnState of " + block.getClass().getMethod("func_149719_a", IBlockAccess.class, int.class, int.class,
                        int.class).getDeclaringClass().getName() + ", render type " + type;
            } catch (NoSuchMethodException e) {
                return "no setBlockBoundsBasedOnState";
            }
        }
        return "the camera's block";
    }

    /** The class of Forge's handler for a mod's render type ({@code RenderingRegistry}), for the statistics. */
    private static String renderingHandler(int type) {
        try {
            Class<?> registry = Class.forName("cpw.mods.fml.client.registry.RenderingRegistry");
            Object instance = registry.getMethod("instance").invoke(null);
            java.lang.reflect.Field field = registry.getDeclaredField("blockRenderers");
            field.setAccessible(true);
            Object handler = ((Map<?, ?>) field.get(instance)).get(type);
            return handler == null ? "no handler" : "handler " + handler.getClass().getName();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "no Forge";
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> castList(List<?> list) {
        return (List<T>) list;
    }

    @SuppressWarnings("unchecked")
    private static void addTo(List<?> list, Object value) {
        ((List<Object>) list).add(value);
    }

    /**
     * {@code ChunkCache.getBiomeGenForCoords} on a worker: the biome from the cache's own chunks, never from the world's
     * biome generator (not thread-safe), which the game asks for columns outside loaded chunks.
     */
    public static BiomeGenBase biome(Chunk[][] chunks, int chunkX, int chunkZ, int x, int z) {
        int cx = (x >> 4) - chunkX;
        int cz = (z >> 4) - chunkZ;
        if (cx >= 0 && cz >= 0 && cx < chunks.length && cz < chunks[cx].length) {
            Chunk chunk = chunks[cx][cz];
            if (chunk != null && !chunk.isEmpty()) {
                byte[] biomes = chunk.getBiomeArray();
                int id = biomes[(z & 15) << 4 | (x & 15)] & 255;
                BiomeGenBase biome = id == 255 ? null : BiomeGenBase.getBiome(id);
                if (biome != null) {
                    return biome;
                }
            }
        }
        return BiomeGenBase.plains;
    }

    /** One pass of a built section. */
    private static final class Pass {
        /** Whether the section has any block (the game opens the pass's display list then). */
        boolean blocks;
        boolean drawn;
        TesselatorVertexState vertices;
        /** The translucent pass's vertices sorted for the camera, as {@code postRenderBlocks} would sort them. */
        TesselatorVertexState sorted;
        /** The vertices as the list keeps them (the translucent pass's sorted), if packed ({@link Terrain#pack}). */
        Terrain.Packed packed;
        /** Positions ({@code x | z << 4 | y << 8}) of the blocks the main thread draws. */
        final IntList mainThread = new IntList();
        int inside = -1;
        int insidePass = -1;
    }

    private static final class Result {
        final WorldRenderer renderer;
        final int generation;
        final int epoch;
        final SectionCopy cache;
        /** Null for a section of air only. */
        final Pass[] passes;
        final IntList tileEntities = new IntList();
        /** Block entities baked into the mesh ({@link BakedChests}), by position in the section; null for none. */
        private long[] baked;
        /** Which of the section's faces see each other ({@link Visibility}). */
        long visibility = Visibility.ALL;
        Throwable failure;

        Result(WorldRenderer renderer, int generation, int epoch, SectionCopy cache) {
            this.renderer = renderer;
            this.generation = generation;
            this.epoch = epoch;
            this.cache = cache;
            this.passes = cache == null ? null : new Pass[2];
        }

        void bake(int position) {
            if (baked == null) {
                baked = new long[64];
            }
            baked[position >> 6] |= 1L << position;
        }

        boolean baked(int position) {
            return baked != null && (baked[position >> 6] & 1L << position) != 0;
        }

        /** Whether some block is left for the main thread to draw from the copy ({@link #apply}). */
        boolean drawsOnMainThread() {
            if (passes != null) {
                for (Pass pass : passes) {
                    if (pass != null && pass.mainThread.size() > 0) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    /** Work for the builder threads, in order of priority (lowest first). */
    private interface Task extends Runnable, Comparable<Task> {
        float priority();

        @Override
        default int compareTo(Task other) {
            return Float.compare(priority(), other.priority());
        }
    }

    /** A re-sort of a section's translucent faces: before any build, as it's quick and the camera is moving. */
    private record Sort(WorldRenderer renderer, int request, int epoch, TesselatorVertexState source, boolean pack, float x, float y, float z)
            implements Task {
        @Override
        public float priority() {
            return -1;
        }

        @Override
        public void run() {
            TesselatorVertexState result = sort(source, x, y, z);
            sorted.add(new Sorted(renderer, request, epoch, source, result,
                    pack ? Terrain.pack(result.getRawBuffer(), result.getVertexCount(), false) : null));
        }
    }

    private record Sorted(WorldRenderer renderer, int request, int epoch, TesselatorVertexState source, TesselatorVertexState result,
                          Terrain.Packed packed) {
    }

    /**
     * A section build, nearest first; view x, y, z is where the camera was, to sort its translucent faces for. With
     * {@code pack}, the quads of a pass the main thread draws nothing into are also packed for the list ({@link Terrain#pack}).
     */
    private record Job(WorldRenderer renderer, int generation, int epoch, AtomicInteger inFlight, SectionCopy cache, boolean pack,
                       int cameraX, int cameraY, int cameraZ,
                       float distance, float viewX, float viewY, float viewZ) implements Task {
        @Override
        public float priority() {
            return distance;
        }

        @Override
        public void run() {
            finished.add(build());
            inFlight.decrementAndGet();
        }

        /** Builds the section on the calling thread, with its Tessellator. */
        Result build() {
            Result result = new Result(renderer, generation, epoch, cache);
            Tessellator tessellator = Tessellators.current();
            long start = System.nanoTime();
            try {
                mesh(result, tessellator);
            } catch (Throwable e) {
                result.failure = e;
                if (tessellator.isDrawing) {
                    tessellator.isDrawing = false;
                    tessellator.reset();
                }
                tessellator.setTranslation(0, 0, 0);
            }
            if (result.failure != null || !result.drawsOnMainThread()) {
                // Nothing reads the copy after this: apply draws only the blocks left to the main thread from it.
                cache.release();
            }
            if (Config.STATS_EVERY > 0) {
                buildNanos.addAndGet(System.nanoTime() - start);
                long sections = builtSections.incrementAndGet();
                if (sections % 2000 == 0) {
                    LOG.info("Ichor: chunk builds: {} sections, {} ms each on a builder thread ({} ms of it copying), mesher {},"
                                    + " {} blocks drawn on the main thread", sections, String.format("%.3f", buildNanos.getAndSet(0) / 2000 / 1e6),
                            String.format("%.3f", copyNanos.getAndSet(0) / 2000 / 1e6), mesher ? "Ichor" : "game",
                            mainThreadBlocks.getAndSet(0));
                    logMainThreadKinds();
                }
            }
            if (Config.CHECK_MESHER && checkedSections.incrementAndGet() % 500 == 0) {
                LOG.info("Ichor: mesher check: {} sections, {} blocks meshed both ways, {} differ, {} copies differ",
                        checkedSections.get(), checkedBlocks.get(), differentBlocks.get(), differentCopies.get());
            }
            return result;
        }

        /** The block loop of {@code WorldRenderer.updateRenderer}, drawing what's safe here and noting the rest. */
        private void mesh(Result result, Tessellator tessellator) {
            int x0 = renderer.posX;
            int y0 = renderer.posY;
            int z0 = renderer.posZ;
            long copyStart = System.nanoTime();
            BlockInfo info = Tessellators.info();
            info.use(epoch);
            cache.fill(info);
            if (Config.STATS_EVERY > 0) {
                copyNanos.addAndGet(System.nanoTime() - copyStart);
            }
            if (Config.CHECK_MESHER) {
                String differences = cache.differences();
                if (differences != null && differentCopies.getAndIncrement() < 10) {
                    LOG.warn("Ichor: mesher check: the copy of the section at {} {} {} differs from the chunks in {}",
                            renderer.posX, renderer.posY, renderer.posZ, differences);
                }
            }
            RenderBlocks blocks = new RenderBlocks(cache);
            CubeMesher cubes = mesher && cache.copied() ? new CubeMesher(cache, tessellator) : null;
            boolean stamping = Terrain.stamping();
            long[] opaque = new long[64];
            for (int pass = 0; pass < 2; pass++) {
                Pass built = new Pass();
                result.passes[pass] = built;
                boolean nextPass = false;
                tessellator.startDrawingQuads();
                tessellator.setTranslation(-x0, -y0, -z0);
                for (int y = y0; y < y0 + 16; y++) {
                    for (int z = z0; z < z0 + 16; z++) {
                        for (int x = x0; x < x0 + 16; x++) {
                            Block block = cache.getBlock(x, y, z);
                            int flags = cache.flags(block, x, y, z);
                            if ((flags & BlockInfo.AIR) != 0) {
                                continue;
                            }
                            built.blocks = true;
                            int position = (x - x0) | (z - z0) << 4 | (y - y0) << 8;
                            if (pass == 0) {
                                if ((flags & BlockInfo.CONTAINER) != 0) {
                                    result.tileEntities.add(position);
                                }
                                if ((flags & BlockInfo.OPAQUE) != 0) {
                                    opaque[position >> 6] |= 1L << position;
                                }
                            }
                            // Forge's loop: the next pass is built if a block's getRenderBlockPass is past this one, and a block
                            // is drawn in any pass its canRenderInPass allows (without Forge, or not overridden: its own pass).
                            int blockPass = BlockInfo.pass(flags);
                            if (blockPass > pass) {
                                nextPass = true;
                            }
                            if ((flags & BlockInfo.STATEFUL_PASSES) == 0 && ((flags & BlockInfo.PURE_PASSES) != 0
                                    ? !RenderPasses.canRenderInPass(block, pass) : blockPass != pass)) {
                                // A stateful override is asked on the main thread, just before it draws the block.
                                continue;
                            }
                            int first = tessellator.rawBufferIndex;
                            if (pass == 0 && (flags & BlockInfo.CONTAINER) != 0) {
                                // Fast Chests: a closed chest's quads go in the mesh, its block entity out of the list.
                                int chest = BakedChests.bake(cache, tessellator, block, x, y, z);
                                if (chest != 0) {
                                    result.bake(position);
                                    built.drawn |= chest == 1;
                                    if (stamping) {
                                        stamp(tessellator, first, block, cache.getBlockMetadata(x, y, z));
                                    }
                                    continue;
                                }
                            }
                            boolean inside = (flags & BlockInfo.STANDARD) != 0 && x == cameraX && y == cameraY && z == cameraZ;
                            if (inside || (flags & BlockInfo.WORKER) == 0) {
                                built.mainThread.add(position);
                                if (inside) {
                                    built.inside = position;
                                    built.insidePass = pass;
                                }
                            } else if (cubes != null && (flags & BlockInfo.CUBE) != 0) {
                                built.drawn |= Config.CHECK_MESHER ? check(cubes, blocks, tessellator, block, x, y, z, flags)
                                        : cubes.render(block, x, y, z, flags);
                            } else if ((flags & BlockInfo.MOD) != 0) {
                                int start = tessellator.rawBufferIndex;
                                int count = tessellator.vertexCount;
                                try {
                                    built.drawn |= ModRenderers.render(blocks, cache, block, x, y, z);
                                } catch (Throwable e) {
                                    // Its vertices so far are dropped, and the main thread draws it as before.
                                    tessellator.rawBufferIndex = start;
                                    tessellator.vertexCount = count;
                                    tessellator.setTranslation(-x0, -y0, -z0);
                                    blocks.clearOverrideBlockTexture();
                                    ModRenderers.failed(block, e);
                                    built.mainThread.add(position);
                                }
                            } else if ((flags & BlockInfo.LIQUID) == 0 || liquidShows(cache, block, x, y, z)) {
                                built.drawn |= blocks.renderBlockByRenderType(block, x, y, z);
                            }
                            if (stamping) {
                                stamp(tessellator, first, block, cache.getBlockMetadata(x, y, z));
                            }
                        }
                    }
                }
                if (tessellator.vertexCount > 0) {
                    built.vertices = new TesselatorVertexState(Arrays.copyOf(tessellator.rawBuffer, tessellator.rawBufferIndex),
                            tessellator.rawBufferIndex, tessellator.vertexCount, tessellator.hasTexture, tessellator.hasBrightness,
                            tessellator.hasNormals, tessellator.hasColor);
                    if (pass == 1 && built.mainThread.size() == 0) {
                        built.sorted = sort(built.vertices, viewX + (float) -x0, viewY + (float) -y0, viewZ + (float) -z0);
                    }
                    if (pack && built.mainThread.size() == 0) {
                        TesselatorVertexState kept = pass == 1 ? built.sorted : built.vertices;
                        built.packed = Terrain.pack(kept.getRawBuffer(), kept.getVertexCount(), pass == 0);
                    }
                }
                tessellator.isDrawing = false;
                tessellator.reset();
                tessellator.setTranslation(0, 0, 0);
                if (pass == 0) {
                    result.visibility = Visibility.compute(opaque);
                }
                if (!nextPass) {
                    break;
                }
            }
        }
    }

    /**
     * Whether {@code renderBlockLiquid} would draw any face of the liquid: it asks the same six questions, but only
     * after working out the block's colour (a blend of the biomes around, with Smooth Biomes and custom colours), which
     * every liquid block under the surface paid for nothing. Most of a sea's blocks show no face.
     */
    private static boolean liquidShows(SectionCopy cache, Block block, int x, int y, int z) {
        return block.shouldSideBeRendered(cache, x, y + 1, z, 1) || block.shouldSideBeRendered(cache, x, y - 1, z, 0)
                || block.shouldSideBeRendered(cache, x, y, z - 1, 2) || block.shouldSideBeRendered(cache, x, y, z + 1, 3)
                || block.shouldSideBeRendered(cache, x - 1, y, z, 4) || block.shouldSideBeRendered(cache, x + 1, y, z, 5);
    }

    /**
     * {@code ichor.debug.checkMesher}: meshes the block with the game's renderer, then over it with the mesher, and
     * logs the first few blocks whose vertices differ in any bit. What the mesher drew is kept.
     */
    private static boolean check(CubeMesher cubes, RenderBlocks blocks, Tessellator tessellator, Block block, int x, int y, int z,
                                 int flags) {
        int start = tessellator.rawBufferIndex;
        int count = tessellator.vertexCount;
        boolean gameDrawn = blocks.renderBlockByRenderType(block, x, y, z);
        // Forge's Tessellator makes its buffer with the first vertex.
        int[] expected = tessellator.rawBuffer == null ? new int[0] : Arrays.copyOfRange(tessellator.rawBuffer, start, tessellator.rawBufferIndex);
        tessellator.rawBufferIndex = start;
        tessellator.vertexCount = count;
        boolean drawn = cubes.render(block, x, y, z, flags);
        int[] actual = tessellator.rawBuffer == null ? new int[0] : Arrays.copyOfRange(tessellator.rawBuffer, start, tessellator.rawBufferIndex);
        checkedBlocks.incrementAndGet();
        if (gameDrawn != drawn || !Arrays.equals(expected, actual)) {
            if (differentBlocks.getAndIncrement() < 20) {
                int at = Arrays.mismatch(expected, actual);
                int vertex = at < 0 ? 0 : at / 8 * 8;
                LOG.warn("Ichor: mesher check: {} (meta {}) at {} {} {} differs: game drew {} ({} ints), mesher {} ({} ints);"
                                + " first at int {}: game {}, mesher {}", block.getUnlocalizedName(), blocks.blockAccess.getBlockMetadata(x, y, z),
                        x, y, z, gameDrawn, expected.length, drawn, actual.length, at, vertexText(expected, vertex), vertexText(actual, vertex));
            }
        }
        return drawn;
    }

    /** A vertex of the Tessellator's buffer: x, y, z, u, v as floats, then colour, normal and brightness in hex. */
    private static String vertexText(int[] buffer, int at) {
        StringBuilder text = new StringBuilder("[");
        for (int i = at; i < Math.min(buffer.length, at + 8); i++) {
            text.append(i == at ? "" : " ").append(i - at < 5 ? Float.toString(Float.intBitsToFloat(buffer[i])) : Integer.toHexString(buffer[i]));
        }
        return text.append(']').toString();
    }

    /** A growable list of ints. */
    private static final class IntList {
        private int[] values = new int[16];
        private int size;

        void add(int value) {
            if (size == values.length) {
                values = Arrays.copyOf(values, size * 2);
            }
            values[size++] = value;
        }

        int get(int index) {
            return values[index];
        }

        int size() {
            return size;
        }
    }
}
