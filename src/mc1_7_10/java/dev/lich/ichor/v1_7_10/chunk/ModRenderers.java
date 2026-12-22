package dev.lich.ichor.v1_7_10.chunk;

import dev.lich.ichor.options.Options;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.world.IBlockAccess;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mods' block renderers (Forge's {@code ISimpleBlockRenderingHandler}s, one per render type above vanilla's) that the
 * chunk builder threads may run: an allowlist of handlers read to touch nothing another thread changes. They draw into
 * the worker's Tessellator ({@link TessellatorRedirect}) with the worker's block bounds ({@link BoundsRedirect}) and
 * read the section's copy. A handler that keeps per-block state in its own fields (Chisel's) gets an instance per
 * builder thread, made with its no-argument constructor; the others are the registered instance. Every other mod
 * renderer is drawn on the main thread, and so is a render type whose handler threw on a worker, from then on. The
 * Threaded Mod Blocks setting keeps them all on the main thread.
 * <p>
 * Left out on purpose: Chisel's pillars (they write the icons into a field of the shared block), its panes (making
 * an instance takes a new render id), Extra Utilities' connected textures (a static fake RenderBlocks), and renderers
 * that read a tile entity's state (Forge Multipart, Big Reactors' fuel rods, Thermal Dynamics' ducts, MFR's cables).
 */
final class ModRenderers {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    /** Handler class, and whether it needs an instance per thread. */
    private static final Map<String, Boolean> SAFE = Map.of(
            // Thaumcraft's taint fibres: static helpers, the world and the block's icons.
            "thaumcraft.client.renderers.block.BlockTaintFibreRenderer", false,
            // Underground Biomes' ores: the stone and overlay from maps filled at start.
            "exterminatorJeff.undergroundBiomes.client.RenderUBOre", false,
            // Forge's fluids: no state of its own.
            "net.minecraftforge.fluids.RenderBlockFluid", false,
            // Chisel's connected textures: two RenderBlocks of its own with fields set for every block.
            "info.jbcs.minecraft.chisel.client.render.BlockAdvancedMarbleRenderer", true,
            // Chisel's stairs: the game's stairs renderer.
            "info.jbcs.minecraft.chisel.client.render.BlockMarbleStairsRenderer", false,
            // MineFactory Reloaded's stained glass and panes: the world and the block's icons.
            "powercrystals.minefactoryreloaded.render.block.FactoryGlassRenderer", false,
            "powercrystals.minefactoryreloaded.render.block.FactoryGlassPaneRenderer", false,
            // Natura's crops: the game's crossed and crop renderers.
            "mods.natura.client.CropRender", false);
    private static final Map<Integer, Object> HANDLERS = new ConcurrentHashMap<>();
    private static final Set<Integer> FAILED = ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<Map<Class<?>, Object>> OWN = ThreadLocal.withInitial(HashMap::new);
    private static final Map<Class<?>, Method> RENDER = new ConcurrentHashMap<>();
    private static final Object NONE = new Object();

    private ModRenderers() {
    }

    /** Forge's handler for a render type, or null (no Forge, no handler). */
    static Object handler(int type) {
        Object handler = HANDLERS.computeIfAbsent(type, t -> {
            try {
                Class<?> registry = Class.forName("cpw.mods.fml.client.registry.RenderingRegistry");
                Object instance = registry.getMethod("instance").invoke(null);
                java.lang.reflect.Field field = registry.getDeclaredField("blockRenderers");
                field.setAccessible(true);
                Object found = ((Map<?, ?>) field.get(instance)).get(t);
                return found == null ? NONE : found;
            } catch (ReflectiveOperationException | RuntimeException e) {
                return NONE;
            }
        });
        return handler == NONE ? null : handler;
    }

    /** Whether a builder thread may draw blocks of this mod render type. */
    static boolean onWorker(int type) {
        if (!Options.MOD_BLOCK_THREADS.on() || FAILED.contains(type)) {
            return false;
        }
        Object handler = handler(type);
        return handler != null && SAFE.containsKey(handler.getClass().getName());
    }

    /** {@code RenderBlocks.renderBlockByRenderType} for a block {@link #onWorker} allows, on a builder thread. */
    static boolean render(RenderBlocks blocks, IBlockAccess world, Block block, int x, int y, int z) throws ReflectiveOperationException {
        int type = block.getRenderType();
        Object handler = handler(type);
        if (handler == null || !SAFE.get(handler.getClass().getName())) {
            return blocks.renderBlockByRenderType(block, x, y, z);
        }
        Class<?> kind = handler.getClass();
        Object own = OWN.get().get(kind);
        if (own == null) {
            Constructor<?> constructor = kind.getDeclaredConstructor();
            constructor.setAccessible(true);
            own = constructor.newInstance();
            OWN.get().put(kind, own);
        }
        Method method = RENDER.computeIfAbsent(kind, k -> {
            try {
                return k.getMethod("renderWorldBlock", IBlockAccess.class, int.class, int.class, int.class, Block.class, int.class,
                        RenderBlocks.class);
            } catch (NoSuchMethodException e) {
                throw new IllegalStateException(e);
            }
        });
        // What renderBlockByRenderType does before it hands the block to Forge's registry.
        block.setBlockBoundsBasedOnState(world, x, y, z);
        blocks.setRenderBoundsFromBlock(block);
        return (Boolean) method.invoke(own, world, x, y, z, block, type, blocks);
    }

    /** A block threw on a builder thread: its render type is drawn on the main thread from now on. */
    static void failed(Block block, Throwable e) {
        if (FAILED.add(block.getRenderType())) {
            LOG.warn("Ichor: {} failed to draw on a chunk builder thread; its render type {} is drawn on the main thread from now on",
                    Block.blockRegistry.getNameForObject(block), block.getRenderType(), e);
        }
    }
}
