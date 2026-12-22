package dev.lich.ichor;

/**
 * The mod's switches that are JVM system properties ({@code -Dichor.<name>=<value>}); the settings players change
 * are {@link dev.lich.ichor.options.Options}. The {@code debug.*} ones are for testing the mod itself.
 */
public final class Config {
    /** {@code false} leaves the game on OpenGL without removing the jar. */
    public static final boolean ENABLED = !"false".equals(System.getProperty("ichor.enabled"));
    /** The GPU to use: its index in Vulkan's list, or part of its name. Default: a discrete GPU if there is one. */
    public static final String DEVICE = System.getProperty("ichor.device");
    /** The Vulkan library to load in place of the system's. */
    public static final String VULKAN_LIBRARY = System.getProperty("ichor.vulkanLibrary");
    /** Logs every OpenGL function the game calls that the renderer doesn't have, once each (always on; this adds a stack trace). */
    public static final boolean TRACE_UNSUPPORTED = Boolean.getBoolean("ichor.debug.traceUnsupported");
    /** A directory: every {@link #DUMP_EVERY}th frame is written there as {@code frame-<n>.png}. */
    public static final String DUMP_DIRECTORY = System.getProperty("ichor.debug.dump");
    public static final int DUMP_EVERY = Integer.getInteger("ichor.debug.dumpEvery", 300);
    /** Quits the game (as its Quit button does) after this many frames; 0 is off. */
    public static final int EXIT_AFTER_FRAMES = Integer.getInteger("ichor.debug.exitAfterFrames", 0);
    /** Logs frame statistics (draws, draw calls, pipelines, uploads, where the frame time goes) every this many frames; 0 is off. */
    public static final int STATS_EVERY = Integer.getInteger("ichor.debug.statsEvery", 0);
    /** Logs every draw, clear and copy of this frame (counting from 0) with the state it used; -1 is off. */
    public static final long TRACE_FRAME = Long.getLong("ichor.debug.traceFrame", -1L);
    /** The game's own fancy clouds instead of the cached mesh, to compare them. */
    public static final boolean VANILLA_CLOUDS = Boolean.getBoolean("ichor.debug.vanillaClouds");
    /**
     * The chunk builder meshes every block its own mesher takes with the game's renderer too, and logs where the
     * vertices differ; and checks its copies of the sections' blocks against the chunks.
     */
    public static final boolean CHECK_MESHER = Boolean.getBoolean("ichor.debug.checkMesher");
    /** Chunk sections' draws worked out on the CPU, as without a compute queue, instead of by vk.SectionDraws. */
    public static final boolean CPU_SECTIONS = Boolean.getBoolean("ichor.debug.cpuSections");
    /** An atlas' sprite images read one after the other by the game, not decoded ahead on worker threads (patch.SpriteImages). */
    public static final boolean SERIAL_SPRITES = Boolean.getBoolean("ichor.debug.serialSprites");
    /** Writes each mod GLSL program's translation and SPIR-V into this directory when it links ({@code gl.Programs}). */
    public static final String DUMP_PROGRAMS = System.getProperty("ichor.debug.dumpPrograms");

    /**
     * Draws the world with this shader pack, whatever the shader pack screen says: the name of one in the game's
     * {@code shaderpacks} folder, or a path.
     */
    public static final String SHADER_PACK = System.getProperty("ichor.debug.shaderPack");

    /** Shows this colour buffer of the shader pack ({@code colortex<n>}) as it is after the passes, instead of the pack's final one. */
    public static final int SHADER_BUFFER = Integer.getInteger("ichor.debug.shaderBuffer", -1);

    /** Runs only so many of the shader pack's full-screen passes (deferred, then composite), to see where a picture goes wrong. */
    public static final int SHADER_PASSES = Integer.getInteger("ichor.debug.shaderPasses", Integer.MAX_VALUE);

    private Config() {
    }
}
