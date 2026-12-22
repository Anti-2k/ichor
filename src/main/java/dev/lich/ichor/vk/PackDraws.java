package dev.lich.ichor.vk;

import dev.lich.ichor.Config;
import dev.lich.ichor.gl.GL;
import dev.lich.ichor.gl.GLTexture;
import dev.lich.ichor.gl.Glsl;
import dev.lich.ichor.gl.State;
import dev.lich.ichor.lwjgl.vulkan.*;
import dev.lich.ichor.shaderpack.Environment;
import dev.lich.ichor.shaderpack.GameTextures;
import dev.lich.ichor.shaderpack.PackProgram;
import dev.lich.ichor.shaderpack.PackUniforms;
import dev.lich.ichor.shaderpack.ProgramId;
import dev.lich.ichor.shaderpack.RawTexture;
import dev.lich.ichor.shaderpack.ShaderDirectives;
import dev.lich.ichor.shaderpack.ShaderPack;
import dev.lich.ichor.shaderpack.ShaderProperties;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static dev.lich.ichor.lwjgl.vulkan.VK10.*;

/**
 * A shader pack's programs, for one dimension, and the images they draw into, on the renderer's side: while it's
 * {@link #active}, {@link Renderer} sends the game's draws through {@link #current}, the pack's program for what is
 * being drawn ({@link #select}), in a render pass over the colour buffers that program names.
 *
 * <p>As in OptiFine, each colour buffer is two images: the world is drawn into the one that is read, a full-screen pass
 * ({@link #pass}) writes the other and the two change places. They are kept the way OpenGL has them, the first row at
 * the bottom, so the packs' own arithmetic on coordinates holds; only the final pass, into the window, turns the
 * picture over. Between render passes every image is ready to be sampled.
 */
public final class PackDraws {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final int DEPTH_FORMAT = VK_FORMAT_D32_SFLOAT;
    private static final int DEPTH_READ = VK_IMAGE_LAYOUT_DEPTH_STENCIL_READ_ONLY_OPTIMAL;
    private static final int COLOR_READ = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    private static final int FIRST_SAMPLER_BINDING = 3;
    private static final int SETS_PER_POOL = 256;
    private static final int MAX_TARGETS = 8;
    private static final float[] WHITE = {1, 1, 1, 1};
    private static final int GL_LINEAR = 0x2601;
    private static final int GL_EXP2 = 0x0801;
    private static final int GL_COMBINE = 0x8570;
    private static final int GL_INTERPOLATE = 0x8575;
    private static final int DEPTH_TEXTURES = 3;
    private static final int CUSTOM_USAGE = VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    /** The first colour buffer the world's programs can read ({@code gaux1}); the units of those before are the game's. */
    private static final int FIRST_WORLD_BUFFER = 4;

    /** A uniform with a value of its own in the source: {@code uniform float cloudHeight = 192.0;}. */
    private static final Pattern INITIAL_VALUE = Pattern.compile("\\buniform\\s+(?:(?:low|medium|high)p\\s+)?\\w+\\s+(\\w+)\\s*=\\s*([^;]+);");

    private static final String DEFAULT_FINAL_VERTEX = """
            #version 120
            varying vec2 position;
            void main() {
                gl_Position = ftransform();
                position = gl_MultiTexCoord0.xy;
            }
            """;
    private static final String DEFAULT_FINAL_FRAGMENT = """
            #version 120
            uniform sampler2D colortex0;
            varying vec2 position;
            void main() {
                gl_FragColor = vec4(texture2D(colortex0, position).rgb, 1.0);
            }
            """;

    /** The final pass of {@code ichor.debug.shaderBuffer}: a value that isn't a number shows magenta. */
    private static final String DEBUG_FINAL_FRAGMENT = """
            #version 130
            uniform sampler2D colortex0;
            in vec2 position;
            void main() {
                vec4 c = texture(colortex0, position);
                gl_FragColor = any(isnan(c)) || any(isinf(c)) ? vec4(1.0, 0.0, 1.0, 1.0) : vec4(c.rgb, 1.0);
            }
            """;

    /** A colour buffer: its two images, {@code main} the one that is read. The shadow map's have one. */
    private static final class ColorBuffer {
        final Image[] images = new Image[2];
        /** The views to draw into (the first level) and to sample (alpha 1 where the pack's format has none). */
        final long[] targets = new long[2];
        final long[] samples = new long[2];
        final boolean[] mipmapped = new boolean[2];
        int format;
        boolean integer;
        boolean opaque;
        int main;
        /** The size the pack gives it, or null for the window's. */
        ShaderProperties.BufferSize ownSize;
    }

    /** A texture a sampler gets whatever is drawn: a view, its sampler, and how it's laid out. */
    private record Texture(long view, long sampler, int layout) {
    }

    /** A texture the pack names for a sampler: its own, of so many dimensions, or (by name) the game's as it is then. */
    private record Custom(Texture texture, int dimensions, String game) {
    }

    /** One of a program's samplers, at {@code binding} of its set. */
    private record Slot(String name, int binding, int dimensions, boolean shadow) {
    }

    /** An image ({@code buffer} -1) or storage buffer a program writes, at {@code binding} of its set. */
    private record Storage(String name, int binding, int dimensions, int buffer) {
    }

    /** An image of the pack's own, made anew with the window if its size goes by it. */
    private static final class OwnImage {
        final ShaderProperties.CustomImage asked;
        final int format;
        final boolean integer;
        Image image;

        OwnImage(ShaderProperties.CustomImage asked, int format, boolean integer) {
            this.asked = asked;
            this.format = format;
            this.integer = integer;
        }
    }

    /**
     * A pack's program, compiled; or one of its compute shaders, which has the same inputs but draws nothing.
     */
    final class Program {
        final String name;
        final boolean gbuffers;
        /** Draws into the shadow map. */
        final boolean shadow;
        /** Draws into the shadow map's buffers: the game's geometry, or a pass over its colours. */
        final boolean onShadow;
        /** The compute shader's pipeline, or 0. */
        private long computePipeline;
        private final List<Storage> storages = new ArrayList<>();
        /** The stage's name in {@code texture.<stage>.<sampler>}. */
        private final String textures;
        /** Draws the game's geometry, with a depth buffer: the first or the second above. */
        final boolean world;
        /** The final pass: drawn into the window. */
        final boolean window;
        /** The colour buffers its outputs go to, -1 for none. */
        final int[] targets;
        private final Compiled code;
        private final List<Slot> slots = new ArrayList<>();
        private final byte[][] modules = new byte[3][];
        /** Each sampler's set and binding, by name. */
        private final Map<String, int[]> bindings = new HashMap<>();
        private final long setLayout;
        /** Reads the bound texture's normal or specular map. */
        private final boolean mapped;
        final long layout;
        final LongMap pipelines = new LongMap();
        long renderPass;
        int writeMask;

        // The set and the uniforms written last, and what they were written for.
        private long set;
        /** The sets written since, by the maps they are for. */
        private final Map<MaterialMaps.Maps, Long> sets = new HashMap<>();
        private long setFrame = -1;
        private long setBuffer;
        private long setVertices;
        private int setImages;
        private int writtenVersion = -1;
        private long writtenFrame = -1;
        private long uniformBuffer;
        private int vertexOffset;
        private int fragmentOffset;

        private Program(Compiled code, ProgramId.Stage kind) {
            this.name = code.name;
            this.code = code;
            this.gbuffers = kind == ProgramId.Stage.GBUFFERS;
            this.shadow = kind == ProgramId.Stage.SHADOW;
            this.onShadow = shadow || kind == ProgramId.Stage.SHADOWCOMP;
            this.world = gbuffers || shadow;
            this.textures = world ? "gbuffers" : kind == ProgramId.Stage.FINAL ? "composite" : kind.prefix;
            this.window = kind == ProgramId.Stage.FINAL;
            this.targets = code.targets;
            this.writeMask = code.outputs;
            int next = FIRST_SAMPLER_BINDING;
            for (Spirv stage : new Spirv[]{code.vertexInfo, code.fragmentInfo}) {
                for (Spirv.Sampler s : stage.samplers) {
                    if (bindings.containsKey(s.name())) {
                        continue;
                    }
                    int unit = world && s.dimensions() == 2 && !s.shadow() && custom("gbuffers", s.name()) == null
                            ? gameUnit(s.name()) : -1;
                    if (unit >= 0) {
                        bindings.put(s.name(), new int[]{1 + unit, 0});
                    } else {
                        bindings.put(s.name(), new int[]{3, next});
                        slots.add(new Slot(s.name(), next++, s.dimensions(), s.shadow()));
                    }
                }
            }
            for (Spirv stage : new Spirv[]{code.vertexInfo, code.fragmentInfo}) {
                for (Spirv.StorageImage image : stage.images) {
                    if (bindings.putIfAbsent(image.name(), new int[]{3, next}) == null) {
                        storages.add(new Storage(image.name(), next++, image.dimensions(), -1));
                    }
                }
                for (int buffer : stage.buffers) {
                    if (bindings.putIfAbsent(Spirv.buffer(buffer), new int[]{3, next}) == null) {
                        storages.add(new Storage(null, next++, 0, buffer));
                    }
                }
            }
            mapped = world && slots.stream().anyMatch(s -> s.name.equals("normals") || s.name.equals("specular"));
            for (int stage = 0; stage < 3; stage++) {
                byte[] stageCode = stage == 0 ? code.vertex : stage == 1 ? code.fragment : code.compactVertex;
                if (stageCode != null) {
                    Map<String, int[]> own = new HashMap<>(bindings);
                    own.put("", new int[]{3, stage == 1 ? 1 : 0});
                    modules[stage] = new Spirv(stageCode).withBindings(own);
                }
            }
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkDescriptorSetLayoutBinding.Buffer b = VkDescriptorSetLayoutBinding.calloc(next, stack);
                int stages = code.compute ? VK_SHADER_STAGE_COMPUTE_BIT : VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT;
                b.get(0).binding(0).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC).descriptorCount(1).stageFlags(stages);
                b.get(1).binding(1).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC).descriptorCount(1).stageFlags(stages);
                b.get(2).binding(Glsl.PACK_VERTICES_BINDING).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(1)
                        .stageFlags(stages);
                for (Storage s : storages) {
                    b.get(s.binding).binding(s.binding).descriptorType(s.buffer < 0 ? VK_DESCRIPTOR_TYPE_STORAGE_IMAGE
                            : VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(1).stageFlags(stages);
                }
                for (int i = 0; i < slots.size(); i++) {
                    b.get(FIRST_SAMPLER_BINDING + i).binding(slots.get(i).binding)
                            .descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(1).stageFlags(stages);
                }
                LongBuffer created = stack.mallocLong(1);
                Device.check(vkCreateDescriptorSetLayout(gpu.device,
                        VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default().pBindings(b), null, created), "vkCreateDescriptorSetLayout");
                setLayout = created.get(0);
                Device.check(vkCreatePipelineLayout(gpu.device, VkPipelineLayoutCreateInfo.calloc(stack).sType$Default()
                        .pSetLayouts(renderer.gameSets(stack, setLayout)), null, created), "vkCreatePipelineLayout");
                layout = created.get(0);
                if (code.compute) {
                    long module = renderer.shaderModule(stack, modules[0]);
                    VkComputePipelineCreateInfo.Buffer info = VkComputePipelineCreateInfo.calloc(1, stack);
                    info.get(0).sType$Default().layout(layout).stage().sType$Default().stage(VK_SHADER_STAGE_COMPUTE_BIT)
                            .module(module).pName(stack.UTF8("main"));
                    try {
                        Device.check(vkCreateComputePipelines(gpu.device, VK_NULL_HANDLE, info, null, created), "vkCreateComputePipelines");
                    } finally {
                        vkDestroyShaderModule(gpu.device, module, null);
                    }
                    computePipeline = created.get(0);
                }
            }
        }

        /** How the pack blends one of the outputs, or null to blend as the draw does. */
        ShaderProperties.Blend blend(int output) {
            Map<Integer, ShaderProperties.Blend> own = ShaderProperties.of(pack.properties().bufferBlends, name);
            return own == null ? null : own.get(targets[output]);
        }

        /** The SPIR-V of the vertex stage for the game's vertices or compact ones, compiled now if nothing needed it before. */
        byte[] vertexCode(boolean compact) {
            if (!compact) {
                return modules[0];
            }
            if (modules[2] == null) {
                try (GlslCompiler compiler = new GlslCompiler()) {
                    Map<String, String> macros = new HashMap<>(code.macros);
                    macros.put("ICHOR_COMPACT", "1");
                    macros.put("ICHOR_PACK_BLOCKS", "1");
                    Map<String, int[]> own = new HashMap<>(bindings);
                    own.put("", new int[]{3, 0});
                    modules[2] = new Spirv(compiler.compile(code.source.vertex, false, name, macros)).withBindings(own);
                } catch (GlslCompiler.Failure e) {
                    throw new IllegalStateException("The shader pack's " + name + " compiles only for other vertices", e);
                }
            }
            return modules[2];
        }

        byte[] fragmentCode() {
            return modules[1];
        }

        /** Whether the attachment at this output takes blending: integer ones can't. */
        boolean blends(int output) {
            return !usable(output) || !attachment(output).integer;
        }

        /** Whether an output goes to a buffer there is. */
        boolean usable(int output) {
            int target = targets[output];
            ColorBuffer[] all = onShadow ? shadowColors : buffers;
            // The world's depth has the window's size, so a buffer of another can't be drawn into with it.
            return target >= 0 && target < all.length && all[target] != null && !(gbuffers && all[target].ownSize != null);
        }

        ColorBuffer attachment(int output) {
            return (onShadow ? shadowColors : buffers)[targets[output]];
        }

        /** What a pass covers: the window's size, or that of the buffers it writes, the smallest one's. */
        private int passWidth() {
            int w = onShadow ? shadowSize : width;
            for (int i = 0; !window && i < targets.length; i++) {
                w = usable(i) ? Math.min(w, attachment(i).images[0].width) : w;
            }
            return w;
        }

        private int passHeight() {
            int h = onShadow ? shadowSize : height;
            for (int i = 0; !window && i < targets.length; i++) {
                h = usable(i) ? Math.min(h, attachment(i).images[0].height) : h;
            }
            return h;
        }

        private void destroy() {
            dropPipelines();
            if (computePipeline != 0) {
                vkDestroyPipeline(gpu.device, computePipeline, null);
            }
            vkDestroyPipelineLayout(gpu.device, layout, null);
            vkDestroyDescriptorSetLayout(gpu.device, setLayout, null);
        }

        private void dropPipelines() {
            for (long pipeline : pipelines.values()) {
                vkDestroyPipeline(gpu.device, pipeline, null);
            }
            pipelines.clear();
        }
    }

    /** What the compiler threads make of a program: everything that needs no Vulkan. */
    private static final class Compiled {
        String name;
        /** The stage of the frame a compute shader belongs to. */
        ProgramId.Stage stage;
        int[] targets;
        int outputs;
        Glsl.Program source;
        byte[] vertex, fragment, compactVertex;
        Spirv vertexInfo, fragmentInfo;
        Map<String, String> macros = Map.of();
        /** A compute shader: {@code vertex} is its code, and both infos are its own. */
        boolean compute;
        /** Its groups, or null where they go by the window's size, in these parts of it. */
        int[] groups;
        float[] groupsOfWindow = {1, 1};
        /** The values uniforms have until something sets them, where the source gives one. */
        final Map<String, float[]> initial = new HashMap<>();
    }

    private final Renderer renderer;
    private final Device gpu;
    private final ShaderPack pack;
    private final ShaderPack.World world;
    private final PackUniforms uniforms;
    private final ColorBuffer[] buffers;
    private final Map<PackProgram, Program> programs = new HashMap<>();
    private final Map<PackProgram.Compute, Program> computes = new HashMap<>();
    private final List<OwnImage> images = new ArrayList<>();
    /** The pack's storage buffers by their binding, and what stands in for one it doesn't give a size. */
    private final Map<Integer, GpuBuffer> storageBuffers = new HashMap<>();
    private GpuBuffer noBuffer;
    /** Stand in for an image there isn't: of one, two and three dimensions. */
    private final Image[] noImages = new Image[3];
    /** A program has written images or buffers since the last barrier for them. */
    private boolean stored;
    /** The {@code setup} compute shaders are to run: at the start, and as the window's size changes. */
    private boolean setUp = true;
    /** What's translucent is being drawn: the passes before it have run. */
    private boolean translucent;
    /** The program for each thing the game draws, as the pack's fallbacks go. */
    private final Map<ProgramId, Program> chosen = new HashMap<>();
    private final Program fallback;
    private final Program shadowFallback;
    private final Program finalPass;

    /** The shadow map: the depth of everything (0) and without what's translucent (1), and its colour buffers. */
    private final Image[] shadowDepths;
    private final ColorBuffer[] shadowColors;
    private final int shadowSize;
    private boolean shadowing;

    /** The names of the programs' uniforms, and whether entityColor is one. */
    private final Set<String> used = new HashSet<>();
    private final boolean tinted;
    private final boolean staged;
    private String stage = "NONE";

    /** The depth of what's drawn (0), without what's translucent (1), and without the hand too (2). */
    private final Image[] depths = new Image[DEPTH_TEXTURES];
    private int width;
    private int height;
    /** Moves when a sampler's image changes: the buffers were flipped or made again. */
    private int imagesVersion;
    private final Map<List<Integer>, Long> renderPasses = new HashMap<>();
    private final Map<List<Long>, Long> framebuffers = new HashMap<>();
    private final List<Image> ownImages = new ArrayList<>();
    private final List<Long> ownSamplers = new ArrayList<>();
    /** By stage ("" for all) and sampler. */
    private final Map<String, Map<String, Custom>> custom = new HashMap<>();
    private final GameTextures game;
    private final MaterialMaps materials;
    /** The bound texture's, if the current program reads them. */
    private MaterialMaps.Maps maps = MaterialMaps.NONE;
    private final boolean sizesAtlas;
    private final long mapSampler;
    private final Texture noise;
    private final Texture white;
    private final Texture white3D;
    private final Texture white1D;
    private final Texture normals;
    private final Texture black;
    private final Texture litShadow;
    private final long compareSampler;
    private final long compareNearestSampler;
    private final long nearestSampler;
    /** Whether the GPU can blend between a depth texture's texels. */
    private final boolean filtersDepth;

    private final List<List<Long>> pools = new ArrayList<>();
    private int pool;
    private int setsLeft;
    private long frameSeen = -1;
    private final GpuBuffer[] centerDepth = new GpuBuffer[Renderer.FRAMES];
    private final boolean[] centerWritten = new boolean[Renderer.FRAMES];
    private float lastCenterDepth = 1;

    /** The full-screen passes run in this frame. */
    private int passesRun;
    /** The colour buffers the stage's passes have written so far, a bit each; the final pass comes after composite's. */
    private int written;

    /** Whether the game's draws go to the pack. */
    boolean active;
    /** The program the next draw uses; and the one whose render pass is open. */
    Program current;
    private Program passProgram;
    private Program bound;
    private long boundSet;
    private int boundVertexOffset;
    private int boundFragmentOffset;
    /** What's drawn now, or null to go by the texture and lightmap being on; and the full-screen pass' program. */
    private ProgramId selected;
    private Program forced;
    private final LongBuffer setPointer = MemoryUtil.memAllocLong(1);
    private final IntBuffer offsets = MemoryUtil.memAllocInt(2);

    /** Compiles the pack's programs (on as many threads as help) and makes its images. */
    public PackDraws(Renderer renderer, ShaderPack pack, ShaderPack.World world, PackUniforms uniforms, GameTextures game) {
        this.game = game;
        this.materials = new MaterialMaps(renderer, game);
        this.renderer = renderer;
        this.gpu = renderer.gpu;
        this.pack = pack;
        this.world = world;
        this.uniforms = uniforms;
        renderer.endPass();
        int needed = VK_FORMAT_FEATURE_DEPTH_STENCIL_ATTACHMENT_BIT | VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT;
        if ((gpu.formatFeatures(DEPTH_FORMAT, false) & needed) != needed || !gpu.independentBlend) {
            throw new IllegalStateException("The GPU lacks what shader packs need (a 32-bit depth texture, blending by buffer)");
        }
        long started = System.nanoTime();
        Map<Object, Compiled> compiled = compile();
        buffers = new ColorBuffer[ShaderDirectives.COLOR_BUFFERS];
        for (int i = 0; i < Math.min(buffers.length, world.directives.colorBuffers); i++) {
            buffers[i] = new ColorBuffer();
            format(buffers[i], world.directives.formats[i]);
        }
        nearestSampler = sampler(false, false, 0, false);
        filtersDepth = (gpu.formatFeatures(DEPTH_FORMAT, false) & VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT) != 0;
        compareNearestSampler = sampler(false, false, 0, true);
        compareSampler = filtersDepth ? sampler(true, false, 0, true) : compareNearestSampler;
        white = solid(1, 1, 255, 255, 255, 255);
        black = solid(1, 1, 0, 0, 0, 0);
        normals = solid(1, 1, 127, 127, 255, 255);
        white3D = plain(Image.volume(gpu, renderer.imageMemory, 1, 1, 1, VK_FORMAT_R8G8B8A8_UNORM, CUSTOM_USAGE));
        white1D = plain(Image.line(gpu, renderer.imageMemory, 1, VK_FORMAT_R8G8B8A8_UNORM, CUSTOM_USAGE));
        mapSampler = sampler(false, true, 16, false);
        litShadow = litShadow();
        ShaderDirectives d = world.directives;
        shadowSize = Math.clamp(d.shadowResolution, 1, gpu.maxTextureSize);
        shadowDepths = new Image[d.shadowDepthTextures];
        shadowColors = new ColorBuffer[d.shadowDepthTextures == 0 ? 0 : d.shadowColorBuffers];
        makeShadowMap();
        noise = noise();
        customTextures();
        if (gpu.storage) {
            for (ShaderProperties.CustomImage image : pack.properties().images) {
                ownImage(image);
            }
            makeStorage(false);
        }

        for (Map.Entry<Object, Compiled> e : compiled.entrySet()) {
            if (e.getKey() instanceof PackProgram p) {
                programs.put(p, new Program(e.getValue(), p.id.stage()));
            } else {
                computes.put((PackProgram.Compute) e.getKey(), new Program(e.getValue(), e.getValue().stage));
            }
            used.addAll(e.getValue().vertexInfo.uniforms.keySet());
            used.addAll(e.getValue().fragmentInfo.uniforms.keySet());
        }
        tinted = used.contains("entityColor");
        staged = used.contains("renderStage");
        sizesAtlas = used.contains("atlasSize") || used.contains("terrainTextureSize");
        fallback = new Program(builtIn("gbuffers (none of the pack's)", null, null), ProgramId.Stage.GBUFFERS);
        shadowFallback = hasShadows() ? new Program(builtIn("shadow (none of the pack's)", null, null), ProgramId.Stage.SHADOW) : null;
        PackProgram last = world.program(ProgramId.FINAL);
        finalPass = last != null && programs.containsKey(last) && Config.SHADER_BUFFER < 0 ? programs.get(last)
                : new Program(builtIn("final (none of the pack's)", DEFAULT_FINAL_VERTEX, Config.SHADER_BUFFER < 0
                        ? DEFAULT_FINAL_FRAGMENT : DEBUG_FINAL_FRAGMENT.replace("colortex0", "colortex" + Config.SHADER_BUFFER)), ProgramId.Stage.FINAL);
        for (ProgramId id : ProgramId.all()) {
            if (id.stage() == ProgramId.Stage.GBUFFERS || id.stage() == ProgramId.Stage.SHADOW && hasShadows()) {
                // One that didn't compile gives way to the next, as if the pack didn't have it.
                Program found = null;
                for (ProgramId at = id; at != null && found == null; at = at.fallback()) {
                    found = programs.get(world.programs.get(at));
                }
                chosen.put(id, found != null ? found : id.stage() == ProgramId.Stage.SHADOW ? shadowFallback : fallback);
            }
        }
        programs.values().forEach(this::standIns);
        computes.values().forEach(this::standIns);
        for (int i = 0; i < Renderer.FRAMES; i++) {
            pools.add(new ArrayList<>());
        }
        LOG.info("Ichor: shader pack {}: {} programs and {} compute shaders compiled in {} ms, {} colour buffers, {} images", pack.name(),
                programs.size(), computes.size(), (System.nanoTime() - started) / 1_000_000, world.directives.colorBuffers, images.size());
    }

    // ------------------------------------------------------------------------------------------------ programs

    /** A program, or one of its compute shaders, to compile. */
    private record Job(PackProgram program, PackProgram.Compute compute) {
    }

    /** The pack's programs and compute shaders ({@link PackProgram}, {@link PackProgram.Compute}), those that compile. */
    private Map<Object, Compiled> compile() {
        Queue<Job> waiting = new ConcurrentLinkedQueue<>();
        for (PackProgram p : world.programs.values()) {
            if (p.id.stage() != ProgramId.Stage.SHADOW && p.id.stage() != ProgramId.Stage.SHADOWCOMP || world.directives.shadowDepthTextures > 0) {
                if (p.vertex != null || p.fragment != null) {
                    waiting.add(new Job(p, null));
                }
                for (PackProgram.Compute c : gpu.storage ? p.computes : List.<PackProgram.Compute>of()) {
                    waiting.add(new Job(p, c));
                }
            }
        }
        Map<Object, Compiled> done = new ConcurrentHashMap<>();
        List<Thread> threads = new ArrayList<>();
        int count = Math.clamp(Runtime.getRuntime().availableProcessors() - 1, 1, 8);
        for (int i = 0; i < count; i++) {
            Thread thread = new Thread(() -> {
                try (GlslCompiler compiler = new GlslCompiler()) {
                    for (Job job; (job = waiting.poll()) != null; ) {
                        PackProgram.Compute c = job.compute;
                        try {
                            done.put(c != null ? c : job.program, c != null ? compile(compiler, c, job.program.id.stage()) : compile(compiler, job.program));
                        } catch (GlslCompiler.Failure | Glsl.Failure | RuntimeException e) {
                            LOG.warn("Ichor: shader pack {}: {} doesn't compile, so {}: {}", pack.name(), c != null ? c.path() + ".csh" : job.program.path,
                                    c != null ? "it isn't run" : "what stands in for it is used", e.getMessage());
                        }
                    }
                }
            }, "Ichor shader pack compiler " + i);
            thread.setDaemon(true);
            thread.start();
            threads.add(thread);
        }
        for (Thread thread : threads) {
            try {
                thread.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return done;
    }

    private static final Pattern GROUPS = Pattern.compile("\\bconst\\s+ivec3\\s+workGroups\\s*=\\s*ivec3\\s*\\(([^)]*)\\)");
    private static final Pattern GROUPS_OF_WINDOW = Pattern.compile("\\bconst\\s+vec2\\s+workGroupsRender\\s*=\\s*vec2\\s*\\(([^)]*)\\)");

    private static Compiled compile(GlslCompiler compiler, PackProgram.Compute compute, ProgramId.Stage stage) throws GlslCompiler.Failure, Glsl.Failure {
        Compiled c = new Compiled();
        c.name = compute.path();
        c.stage = stage;
        c.compute = true;
        c.targets = new int[0];
        String source = compiler.preprocess(compute.source(), GlslCompiler.Stage.COMPUTE, c.name + ".csh");
        Matcher groups = GROUPS.matcher(source);
        if (groups.find()) {
            float[] n = numbers(groups.group(1), 3);
            c.groups = new int[]{(int) n[0], (int) n[1], (int) n[2]};
        }
        Matcher ofWindow = GROUPS_OF_WINDOW.matcher(source);
        if (ofWindow.find()) {
            c.groupsOfWindow = numbers(ofWindow.group(1), 2);
        }
        c.vertex = compiler.compile(Glsl.compute(source, c.name), GlslCompiler.Stage.COMPUTE, c.name, Map.of());
        initialValues(source, c.initial);
        c.vertexInfo = c.fragmentInfo = new Spirv(c.vertex);
        return c;
    }

    /** The numbers of a vector's constructor: one for each component, or one for all. */
    private static float[] numbers(String text, int count) {
        String[] parts = text.split(",");
        float[] n = new float[count];
        for (int i = 0; i < count; i++) {
            n[i] = Float.parseFloat(parts[parts.length == 1 ? 0 : i].strip());
        }
        return n;
    }

    private Compiled compile(GlslCompiler compiler, PackProgram p) throws GlslCompiler.Failure, Glsl.Failure {
        // Packs declare varyings and outputs within #ifs, which the translator doesn't follow.
        String vertex = p.vertex == null ? null : compiler.preprocess(p.vertex, false, p.path + ".vsh");
        String fragment = p.fragment == null ? null : compiler.preprocess(p.fragment, true, p.path + ".fsh");
        int[] targets = p.id.stage() == ProgramId.Stage.FINAL ? new int[]{0} : p.drawBuffers();
        boolean shadow = p.id.stage() == ProgramId.Stage.SHADOW;
        boolean onShadow = shadow || p.id.stage() == ProgramId.Stage.SHADOWCOMP;
        if (targets == null) {
            // With no colour buffer, an output that goes nowhere: only the depth is drawn.
            targets = new int[Math.clamp(onShadow ? world.directives.shadowColorBuffers : world.directives.colorBuffers, 1, MAX_TARGETS)];
            Arrays.setAll(targets, i -> i);
        }
        Map<String, String> macros = new HashMap<>();
        ShaderProperties.AlphaTest test = ShaderProperties.of(pack.properties().alphaTests, p.path);
        if (test != null) {
            macros.put("ICHOR_ALPHA_FUNC", String.valueOf(test.function() == null ? 8 : alphaFunction(test.function())));
            macros.put("ICHOR_ALPHA_REF", "float(" + test.reference() + ")");
        }
        boolean chunks = shadow || p.id == ProgramId.WATER || p.id.name().startsWith("gbuffers_terrain");
        return compile(compiler, p.path, vertex, fragment, targets, macros, chunks);
    }

    private static Compiled compile(GlslCompiler compiler, String name, String vertex, String fragment, int[] targets,
                                    Map<String, String> macros, boolean chunks) throws GlslCompiler.Failure, Glsl.Failure {
        Compiled c = new Compiled();
        c.name = name;
        c.targets = targets;
        c.macros = macros;
        c.source = Glsl.link(vertex, fragment, name, targets.length, true);
        c.outputs = c.source.broadcast ? -1 : c.source.outputs;
        c.vertex = compiler.compile(c.source.vertex, false, name, macros);
        c.fragment = compiler.compile(c.source.fragment, true, name, macros);
        if (chunks) {
            Map<String, String> compact = new HashMap<>(macros);
            compact.put("ICHOR_COMPACT", "1");
            compact.put("ICHOR_PACK_BLOCKS", "1");
            c.compactVertex = compiler.compile(c.source.vertex, false, name, compact);
        }
        initialValues(vertex, c.initial);
        initialValues(fragment, c.initial);
        c.vertexInfo = new Spirv(c.vertex);
        c.fragmentInfo = new Spirv(c.fragment);
        return c;
    }

    /** Vulkan's uniform blocks have no initial values, so they are read from the source: numbers and vectors of them. */
    private static void initialValues(String source, Map<String, float[]> values) {
        if (source == null) {
            return;
        }
        Matcher m = INITIAL_VALUE.matcher(source);
        while (m.find()) {
            String text = m.group(2).strip();
            if (text.matches("\\w*vec[234]\\s*\\(.*\\)")) {
                text = text.substring(text.indexOf('(') + 1, text.length() - 1);
            }
            String[] parts = text.split(",");
            float[] value = new float[parts.length];
            try {
                for (int i = 0; i < parts.length; i++) {
                    String part = parts[i].strip();
                    value[i] = part.equals("true") ? 1 : part.equals("false") ? 0 : Float.parseFloat(part);
                }
                values.put(m.group(1), value);
            } catch (NumberFormatException e) {
                LOG.debug("Ichor: the initial value of the shader pack's uniform {} isn't a number: {}", m.group(1), m.group(2));
            }
        }
    }

    private static Compiled builtIn(String name, String vertex, String fragment) {
        try (GlslCompiler compiler = new GlslCompiler()) {
            return compile(compiler, name, vertex, fragment, new int[]{0}, Map.of(), false);
        } catch (GlslCompiler.Failure | Glsl.Failure e) {
            throw new IllegalStateException("The mod's own shader doesn't compile", e);
        }
    }

    private static int alphaFunction(String name) {
        return 1 + List.of("NEVER", "LESS", "EQUAL", "LEQUAL", "GREATER", "NOTEQUAL", "GEQUAL", "ALWAYS").indexOf(name);
    }

    /**
     * The unit of the game's texture a gbuffers sampler means: 1 the lightmap, -1 for what isn't the game's, and 0, the
     * bound texture, for any other name ({@code texture}, {@code gcolor}, ...): a sampler nothing sets reads unit 0.
     */
    private static int gameUnit(String name) {
        return switch (name) {
            case "lightmap" -> 1;
            case "normals", "specular", "noisetex", "gdepthtex", "depthtex0", "depthtex1", "depthtex2",
                 "shadow", "watershadow", "shadowtex0", "shadowtex1", "shadowtex0HW", "shadowtex1HW",
                 "shadowcolor", "shadowcolor0", "shadowcolor1" -> -1;
            default -> ShaderDirectives.colorBuffer(name) >= FIRST_WORLD_BUFFER ? -1 : 0;
        };
    }

    // ------------------------------------------------------------------------------------------------ images

    /** Vulkan's format for one of OpenGL's by its name without the {@code GL_}; RGBA16F for what isn't known. */
    private static int format(String name) {
        return switch (name) {
            case "R8" -> VK_FORMAT_R8_UNORM;
            case "RG8" -> VK_FORMAT_R8G8_UNORM;
            case "RGB8", "RGBA8", "RGB", "RGBA", "RGB5_A1", "RGBA4", "RGBA2", "R3_G3_B2" -> VK_FORMAT_R8G8B8A8_UNORM;
            case "R8_SNORM" -> VK_FORMAT_R8_SNORM;
            case "RG8_SNORM" -> VK_FORMAT_R8G8_SNORM;
            case "RGB8_SNORM", "RGBA8_SNORM" -> VK_FORMAT_R8G8B8A8_SNORM;
            case "R16" -> VK_FORMAT_R16_UNORM;
            case "RG16" -> VK_FORMAT_R16G16_UNORM;
            case "RGB16", "RGBA16" -> VK_FORMAT_R16G16B16A16_UNORM;
            case "R16_SNORM" -> VK_FORMAT_R16_SNORM;
            case "RG16_SNORM" -> VK_FORMAT_R16G16_SNORM;
            case "RGB16_SNORM", "RGBA16_SNORM" -> VK_FORMAT_R16G16B16A16_SNORM;
            case "R16F" -> VK_FORMAT_R16_SFLOAT;
            case "RG16F" -> VK_FORMAT_R16G16_SFLOAT;
            case "R32F" -> VK_FORMAT_R32_SFLOAT;
            case "RG32F" -> VK_FORMAT_R32G32_SFLOAT;
            case "RGB32F", "RGBA32F" -> VK_FORMAT_R32G32B32A32_SFLOAT;
            case "R11F_G11F_B10F" -> VK_FORMAT_B10G11R11_UFLOAT_PACK32;
            case "RGB10_A2" -> VK_FORMAT_A2B10G10R10_UNORM_PACK32;
            case "R8I" -> VK_FORMAT_R8_SINT;
            case "R8UI" -> VK_FORMAT_R8_UINT;
            case "RG8I" -> VK_FORMAT_R8G8_SINT;
            case "RG8UI" -> VK_FORMAT_R8G8_UINT;
            case "RGB8I", "RGBA8I" -> VK_FORMAT_R8G8B8A8_SINT;
            case "RGB8UI", "RGBA8UI" -> VK_FORMAT_R8G8B8A8_UINT;
            case "R16I" -> VK_FORMAT_R16_SINT;
            case "R16UI" -> VK_FORMAT_R16_UINT;
            case "RG16I" -> VK_FORMAT_R16G16_SINT;
            case "RG16UI" -> VK_FORMAT_R16G16_UINT;
            case "RGB16I", "RGBA16I" -> VK_FORMAT_R16G16B16A16_SINT;
            case "RGB16UI", "RGBA16UI" -> VK_FORMAT_R16G16B16A16_UINT;
            case "R32I" -> VK_FORMAT_R32_SINT;
            case "R32UI" -> VK_FORMAT_R32_UINT;
            case "RG32I" -> VK_FORMAT_R32G32_SINT;
            case "RG32UI" -> VK_FORMAT_R32G32_UINT;
            case "RGB32I", "RGBA32I" -> VK_FORMAT_R32G32B32A32_SINT;
            case "RGB32UI", "RGBA32UI" -> VK_FORMAT_R32G32B32A32_UINT;
            default -> VK_FORMAT_R16G16B16A16_SFLOAT;
        };
    }

    private void format(ColorBuffer b, String name) {
        String n = name == null ? "RGBA8" : name;
        int format = format(n);
        b.integer = n.endsWith("I");
        b.opaque = n.startsWith("RGB") && !n.startsWith("RGBA") && !n.equals("RGB10_A2") && !n.equals("RGB5_A1");
        int needed = VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT | VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT
                | (b.integer ? 0 : VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BLEND_BIT | VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT);
        if ((gpu.formatFeatures(format, false) & needed) != needed) {
            LOG.info("Ichor: the GPU can't draw into {} as a shader pack needs: RGBA16F in its place", n);
            format = VK_FORMAT_R16G16B16A16_SFLOAT;
            b.integer = false;
        }
        b.format = format;
    }

    /** The images at the window's size. */
    public void resize(int w, int h) {
        if (w == width && h == height) {
            return;
        }
        renderer.endPass();
        releaseImages();
        width = w;
        height = h;
        int mipmapped = 0;
        for (PackProgram p : world.programs.values()) {
            mipmapped |= p.mipmaps();
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            for (int i = 0; i < buffers.length; i++) {
                ColorBuffer b = buffers[i];
                if (b == null) {
                    continue;
                }
                b.ownSize = pack.properties().bufferSizes.get(i);
                int bw = b.ownSize == null ? w : b.ownSize.width(w);
                int bh = b.ownSize == null ? h : b.ownSize.height(h);
                int levels = (mipmapped & 1 << i) == 0 || b.integer ? 1 : 32 - Integer.numberOfLeadingZeros(Math.max(bw, bh));
                for (int side = 0; side < 2; side++) {
                    Image image = colorImage(bw, bh, levels, b, (world.directives.colorImages & 1 << i) != 0);
                    b.images[side] = image;
                    b.targets[side] = view(stack, image, 1, false);
                    b.samples[side] = view(stack, image, levels, b.opaque);
                    b.mipmapped[side] = false;
                    clear(stack, image, b.integer, new float[4], VK_IMAGE_LAYOUT_UNDEFINED);
                }
                b.main = 0;
            }
            for (int i = 0; i < DEPTH_TEXTURES; i++) {
                depths[i] = new Image(gpu, renderer.imageMemory, w, h, 1, DEPTH_FORMAT, VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT
                        | VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT, VK_IMAGE_ASPECT_DEPTH_BIT);
                clearDepth(stack, depths[i], VK_IMAGE_LAYOUT_UNDEFINED);
            }
        }
        if (gpu.storage) {
            makeStorage(true);
        }
        setUp = true;
        imagesVersion++;
    }

    /** One of a colour buffer's images; {@code written} if programs write it as an image too. */
    private Image colorImage(int w, int h, int levels, ColorBuffer b, boolean written) {
        boolean storage = written && gpu.storage && (gpu.formatFeatures(b.format, false) & VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT) != 0;
        Image image = new Image(gpu, renderer.imageMemory, w, h, levels, b.format, VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT
                | VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | (storage ? VK_IMAGE_USAGE_STORAGE_BIT : 0), VK_IMAGE_ASPECT_COLOR_BIT);
        if (storage) {
            image.rest = VK_IMAGE_LAYOUT_GENERAL;
        }
        return image;
    }

    /** One of the pack's own images ({@code image.<name>}): its sampler's name is known from here on, the image made later. */
    private void ownImage(ShaderProperties.CustomImage asked) {
        int format = format(asked.format());
        boolean integer = asked.format().endsWith("I");
        int needed = VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT | VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT;
        if ((gpu.formatFeatures(format, false) & needed) != needed) {
            LOG.warn("Ichor: shader pack {}: the GPU has no images of {} for programs to write, so {} is left out", pack.name(), asked.format(), asked.name());
            return;
        }
        images.add(new OwnImage(asked, format, integer));
        if (asked.sampler() != null) {
            custom.computeIfAbsent("", s -> new HashMap<>()).put(asked.sampler(), new Custom(null, asked.size().length, null));
        }
    }

    /** Makes the pack's images and buffers whose sizes go by the window's, or the others; all empty. */
    private void makeStorage(boolean relative) {
        ShaderProperties properties = pack.properties();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            for (OwnImage own : images) {
                ShaderProperties.CustomImage asked = own.asked;
                if (asked.relative() != relative) {
                    continue;
                }
                if (own.image != null) {
                    renderer.destroyLater(own.image);
                }
                float[] size = asked.size();
                int w = Math.max(1, (int) (relative ? size[0] * width : size[0]));
                int h = size.length < 2 ? 1 : Math.max(1, (int) (relative ? size[1] * height : size[1]));
                int usage = CUSTOM_USAGE | VK_IMAGE_USAGE_STORAGE_BIT;
                own.image = size.length == 3 ? Image.volume(gpu, renderer.imageMemory, w, h, Math.max(1, (int) size[2]), own.format, usage)
                        : size.length == 1 ? Image.line(gpu, renderer.imageMemory, w, own.format, usage)
                        : new Image(gpu, renderer.imageMemory, w, h, 1, own.format, usage, VK_IMAGE_ASPECT_COLOR_BIT);
                own.image.rest = VK_IMAGE_LAYOUT_GENERAL;
                clear(stack, own.image, own.integer, new float[4], VK_IMAGE_LAYOUT_UNDEFINED);
                if (asked.sampler() != null) {
                    boolean linear = !own.integer && (gpu.formatFeatures(own.format, false) & VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT) != 0;
                    custom.get("").put(asked.sampler(), new Custom(new Texture(own.image.view, linear ? linearSampler() : nearestSampler,
                            VK_IMAGE_LAYOUT_GENERAL), size.length, null));
                }
            }
        }
        properties.bufferObjects.forEach((binding, asked) -> {
            if (asked.relative() == relative) {
                long size = relative ? (long) (asked.size() * Math.ceil(asked.x() * width) * Math.ceil(asked.y() * height)) : asked.size();
                GpuBuffer old = storageBuffers.put(binding, storageBuffer(size));
                if (old != null) {
                    renderer.later(() -> old.destroy(gpu));
                }
            }
        });
        imagesVersion++;
    }

    private GpuBuffer storageBuffer(long size) {
        GpuBuffer buffer = new GpuBuffer(gpu, Math.max(16, size + 3 & ~3L), VK_BUFFER_USAGE_STORAGE_BUFFER_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT
                | VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT, GpuBuffer.Memory.VIDEO);
        renderer.endPass();
        vkCmdFillBuffer(renderer.commands(), buffer.handle, 0, VK_WHOLE_SIZE, 0);
        stored = true;
        return buffer;
    }

    /** The view of an image a program writes: the pack's own, or a colour buffer's, the one that is read. */
    private long storageView(Storage s) {
        for (OwnImage own : images) {
            if (own.asked.name().equals(s.name) && own.image != null) {
                return own.image.view;
            }
        }
        boolean onShadow = s.name.startsWith("shadowcolorimg");
        ColorBuffer[] all = onShadow ? shadowColors : buffers;
        int n = onShadow || s.name.startsWith("colorimg") ? Integer.parseInt(s.name.substring(s.name.indexOf("img") + 3)) : all.length;
        if (n < all.length && all[n] != null && all[n].images[all[n].main].rest == VK_IMAGE_LAYOUT_GENERAL) {
            return all[n].targets[all[n].main];
        }
        int d = Math.clamp(s.dimensions, 1, 3);
        return noImages[d - 1].view;
    }

    /** What a program that writes an image or buffer the pack doesn't have writes into instead. */
    private void standIns(Program p) {
        for (Storage s : p.storages) {
            int d = Math.clamp(s.dimensions, 1, 3);
            if (s.buffer >= 0 && noBuffer == null && !pack.properties().bufferObjects.containsKey(s.buffer)) {
                noBuffer = storageBuffer(1 << 16);
            } else if (s.buffer < 0 && noImages[d - 1] == null) {
                int format = VK_FORMAT_R8G8B8A8_UNORM;
                int usage = CUSTOM_USAGE | VK_IMAGE_USAGE_STORAGE_BIT;
                Image image = noImages[d - 1] = d == 3 ? Image.volume(gpu, renderer.imageMemory, 1, 1, 1, format, usage)
                        : d == 1 ? Image.line(gpu, renderer.imageMemory, 1, format, usage)
                        : new Image(gpu, renderer.imageMemory, 1, 1, 1, format, usage, VK_IMAGE_ASPECT_COLOR_BIT);
                image.rest = VK_IMAGE_LAYOUT_GENERAL;
                ownImages.add(image);
                try (MemoryStack stack = MemoryStack.stackPush()) {
                    clear(stack, image, false, new float[4], VK_IMAGE_LAYOUT_UNDEFINED);
                }
            }
        }
    }

    private void makeShadowMap() {
        ShaderDirectives d = world.directives;
        boolean shadowPasses = world.programs.values().stream().anyMatch(p -> p.id.stage() == ProgramId.Stage.SHADOWCOMP && p.fragment != null);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            for (int i = 0; i < shadowDepths.length; i++) {
                shadowDepths[i] = new Image(gpu, renderer.imageMemory, shadowSize, shadowSize, 1, DEPTH_FORMAT, VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT
                        | VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT, VK_IMAGE_ASPECT_DEPTH_BIT);
                ownImages.add(shadowDepths[i]);
                clearDepth(stack, shadowDepths[i], VK_IMAGE_LAYOUT_UNDEFINED);
            }
            for (int i = 0; i < shadowColors.length; i++) {
                ColorBuffer b = shadowColors[i] = new ColorBuffer();
                format(b, d.shadowColorFormats[i]);
                int levels = d.shadowColorMipmap[i] && !b.integer ? 32 - Integer.numberOfLeadingZeros(shadowSize) : 1;
                // A second one only for passes over it to write.
                for (int side = 0; side < (shadowPasses ? 2 : 1); side++) {
                    Image image = colorImage(shadowSize, shadowSize, levels, b, (d.shadowColorImages & 1 << i) != 0);
                    ownImages.add(image);
                    b.images[side] = image;
                    b.targets[side] = view(stack, image, 1, false);
                    b.samples[side] = view(stack, image, levels, b.opaque);
                    clear(stack, image, b.integer, WHITE, VK_IMAGE_LAYOUT_UNDEFINED);
                }
            }
        }
    }

    private void releaseImages() {
        for (ColorBuffer b : buffers) {
            if (b != null && b.images[0] != null) {
                for (int side = 0; side < 2; side++) {
                    long target = b.targets[side];
                    long sample = b.samples[side];
                    renderer.later(() -> {
                        vkDestroyImageView(gpu.device, target, null);
                        vkDestroyImageView(gpu.device, sample, null);
                    });
                    renderer.destroyLater(b.images[side]);
                    b.images[side] = null;
                }
            }
        }
        for (int i = 0; i < DEPTH_TEXTURES; i++) {
            if (depths[i] != null) {
                renderer.destroyLater(depths[i]);
                depths[i] = null;
            }
        }
        for (long framebuffer : framebuffers.values()) {
            renderer.later(() -> vkDestroyFramebuffer(gpu.device, framebuffer, null));
        }
        framebuffers.clear();
        width = height = 0;
    }

    private long view(MemoryStack stack, Image image, int levels, boolean opaque) {
        VkImageViewCreateInfo info = VkImageViewCreateInfo.calloc(stack).sType$Default()
                .image(image.handle).viewType(VK_IMAGE_VIEW_TYPE_2D).format(image.format);
        if (opaque) {
            info.components().a(VK_COMPONENT_SWIZZLE_ONE);
        }
        info.subresourceRange().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(levels).layerCount(1);
        LongBuffer created = stack.mallocLong(1);
        Device.check(vkCreateImageView(gpu.device, info, null, created), "vkCreateImageView");
        return created.get(0);
    }

    private void barrier(MemoryStack stack, Image image, int aspect, int level, int levels, int from, int to) {
        // Whole-frame images, a few dozen barriers a frame: waiting for everything costs nothing that can be measured.
        int everything = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
        renderer.barrier(stack, image.handle, aspect, level, levels, from, to, everything,
                VK_ACCESS_MEMORY_WRITE_BIT, everything, VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT);
    }

    private void clear(MemoryStack stack, Image image, boolean integer, float[] value, int from) {
        barrier(stack, image, VK_IMAGE_ASPECT_COLOR_BIT, 0, image.levels, from, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
        VkImageSubresourceRange.Buffer range = VkImageSubresourceRange.calloc(1, stack);
        range.get(0).aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(image.levels).layerCount(1);
        VkClearColorValue color = VkClearColorValue.calloc(stack);
        for (int i = 0; i < 4; i++) {
            if (integer) {
                color.int32(i, (int) value[i]);
            } else {
                color.float32(i, value[i]);
            }
        }
        vkCmdClearColorImage(renderer.commands(), image.handle, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, color, range);
        barrier(stack, image, VK_IMAGE_ASPECT_COLOR_BIT, 0, image.levels, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, image.rest);
    }

    private void clearDepth(MemoryStack stack, Image image, int from) {
        barrier(stack, image, VK_IMAGE_ASPECT_DEPTH_BIT, 0, 1, from, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
        VkImageSubresourceRange.Buffer range = VkImageSubresourceRange.calloc(1, stack);
        range.get(0).aspectMask(VK_IMAGE_ASPECT_DEPTH_BIT).levelCount(1).layerCount(1);
        vkCmdClearDepthStencilImage(renderer.commands(), image.handle, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                VkClearDepthStencilValue.calloc(stack).depth(1), range);
        barrier(stack, image, VK_IMAGE_ASPECT_DEPTH_BIT, 0, 1, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, DEPTH_READ);
    }

    /** The game's clear of the world: the buffers the pack doesn't keep from frame to frame, to its colours or OptiFine's. */
    void clear(float[] sky) {
        if (shadowing) {
            return;
        }
        renderer.endPass();
        ShaderDirectives d = world.directives;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            for (int i = 0; i < buffers.length; i++) {
                ColorBuffer b = buffers[i];
                if (b == null || !d.clear[i]) {
                    continue;
                }
                float[] value = d.clearColors[i] != null ? d.clearColors[i] : i == 0 ? new float[]{sky[0], sky[1], sky[2], 1}
                        : i == 1 ? new float[]{1, 1, 1, 1} : new float[4];
                clear(stack, b.images[0], b.integer, value, b.images[0].rest);
                clear(stack, b.images[1], b.integer, value, b.images[1].rest);
            }
            for (Image depth : depths) {
                clearDepth(stack, depth, DEPTH_READ);
            }
        }
    }

    /** Keeps the depth as it is now in {@code depthtex1} (before what's translucent) or {@code depthtex2} (before the hand). */
    public void copyDepth(int to) {
        copyDepth(depths[0], depths[to]);
    }

    private void copyDepth(Image from, Image to) {
        renderer.endPass();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            barrier(stack, from, VK_IMAGE_ASPECT_DEPTH_BIT, 0, 1, DEPTH_READ, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
            barrier(stack, to, VK_IMAGE_ASPECT_DEPTH_BIT, 0, 1, DEPTH_READ, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
            VkImageCopy.Buffer copy = VkImageCopy.calloc(1, stack);
            copy.get(0).srcSubresource().aspectMask(VK_IMAGE_ASPECT_DEPTH_BIT).layerCount(1);
            copy.get(0).dstSubresource().aspectMask(VK_IMAGE_ASPECT_DEPTH_BIT).layerCount(1);
            copy.get(0).extent().set(from.width, from.height, 1);
            vkCmdCopyImage(renderer.commands(), from.handle, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    to.handle, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, copy);
            barrier(stack, from, VK_IMAGE_ASPECT_DEPTH_BIT, 0, 1, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, DEPTH_READ);
            barrier(stack, to, VK_IMAGE_ASPECT_DEPTH_BIT, 0, 1, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, DEPTH_READ);
        }
    }

    /** The depth at the middle of the screen a frame or two ago, as the GPU has it by now; asks for this frame's. */
    public float centerDepth() {
        if (!world.directives.centerDepthSmooth || depths[0] == null) {
            return 1;
        }
        int slot = renderer.slot();
        if (centerDepth[slot] == null) {
            centerDepth[slot] = new GpuBuffer(gpu, 4, VK_BUFFER_USAGE_TRANSFER_DST_BIT, GpuBuffer.Memory.READBACK);
        } else if (centerWritten[slot]) {
            lastCenterDepth = MemoryUtil.memGetFloat(centerDepth[slot].address);
        }
        renderer.endPass();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            barrier(stack, depths[0], VK_IMAGE_ASPECT_DEPTH_BIT, 0, 1, DEPTH_READ, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
            VkBufferImageCopy.Buffer copy = VkBufferImageCopy.calloc(1, stack);
            copy.get(0).imageSubresource().aspectMask(VK_IMAGE_ASPECT_DEPTH_BIT).layerCount(1);
            copy.get(0).imageOffset().set(width / 2, height / 2, 0);
            copy.get(0).imageExtent().set(1, 1, 1);
            vkCmdCopyImageToBuffer(renderer.commands(), depths[0].handle, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, centerDepth[slot].handle, copy);
            barrier(stack, depths[0], VK_IMAGE_ASPECT_DEPTH_BIT, 0, 1, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, DEPTH_READ);
        }
        centerWritten[slot] = true;
        return lastCenterDepth;
    }

    /** A buffer's smaller levels from what it holds now, for a pass that asks for them. */
    private void makeMipmaps(ColorBuffer b) {
        Image image = b.images[b.main];
        if (image == null || image.levels == 1) {
            return;
        }
        renderer.endPass();
        int color = VK_IMAGE_ASPECT_COLOR_BIT;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            for (int level = 1; level < image.levels; level++) {
                barrier(stack, image, color, level - 1, 1, image.rest, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
                barrier(stack, image, color, level, 1, image.rest, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
                VkImageBlit.Buffer blit = VkImageBlit.calloc(1, stack);
                blit.get(0).srcSubresource().aspectMask(color).mipLevel(level - 1).layerCount(1);
                blit.get(0).dstSubresource().aspectMask(color).mipLevel(level).layerCount(1);
                blit.get(0).srcOffsets(1).set(Math.max(1, image.width >> level - 1), Math.max(1, image.height >> level - 1), 1);
                blit.get(0).dstOffsets(1).set(Math.max(1, image.width >> level), Math.max(1, image.height >> level), 1);
                vkCmdBlitImage(renderer.commands(), image.handle, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                        image.handle, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, blit, VK_FILTER_LINEAR);
                barrier(stack, image, color, level - 1, 1, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, image.rest);
                barrier(stack, image, color, level, 1, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, image.rest);
            }
        }
        if (!b.mipmapped[b.main]) {
            b.mipmapped[b.main] = true;
            imagesVersion++;
        }
    }

    // ------------------------------------------------------------------------------------------------ textures

    private long sampler(boolean linear, boolean repeat, int levels, boolean compare) {
        int wrap = repeat ? VK_SAMPLER_ADDRESS_MODE_REPEAT : VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        int filter = linear ? VK_FILTER_LINEAR : VK_FILTER_NEAREST;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkSamplerCreateInfo info = VkSamplerCreateInfo.calloc(stack).sType$Default().magFilter(filter).minFilter(filter)
                    .mipmapMode(VK_SAMPLER_MIPMAP_MODE_LINEAR).addressModeU(wrap).addressModeV(wrap).addressModeW(wrap)
                    .maxLod(levels).maxAnisotropy(1).compareEnable(compare).compareOp(VK_COMPARE_OP_LESS_OR_EQUAL);
            LongBuffer created = stack.mallocLong(1);
            Device.check(vkCreateSampler(gpu.device, info, null, created), "vkCreateSampler");
            ownSamplers.add(created.get(0));
            return created.get(0);
        }
    }

    private Texture solid(int w, int h, int... rgba) {
        byte[] pixels = new byte[w * h * 4];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = (byte) rgba[i & 3];
        }
        return texture(w, h, pixels, false, true);
    }

    private Texture texture(int w, int h, byte[] rgba, boolean linear, boolean repeat) {
        Image image = renderer.createTexture(w, h, 1, 0);
        ownImages.add(image);
        long at = renderer.stage(rgba.length);
        MemoryUtil.memByteBuffer(at, rgba.length).put(rgba);
        renderer.copyStaged(image, 0, 0, 0, w, h);
        return new Texture(image.view, sampler(linear, repeat, 0, false), COLOR_READ);
    }

    /** An image of nothing, for a sampler that is given none. */
    private Texture plain(Image image) {
        ownImages.add(image);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            clear(stack, image, false, new float[4], VK_IMAGE_LAYOUT_UNDEFINED);
        }
        return new Texture(image.view, nearestSampler, COLOR_READ);
    }

    /** A shadow map with nothing in it, for a program that can't read the real one: everything is lit. */
    private Texture litShadow() {
        Image image = new Image(gpu, renderer.imageMemory, 1, 1, 1, DEPTH_FORMAT, VK_IMAGE_USAGE_SAMPLED_BIT
                | VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT, VK_IMAGE_ASPECT_DEPTH_BIT);
        ownImages.add(image);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            clearDepth(stack, image, VK_IMAGE_LAYOUT_UNDEFINED);
        }
        return new Texture(image.view, nearestSampler, DEPTH_READ);
    }

    /** The pack's {@code texture.noise}, or random colours. */
    private Texture noise() {
        String path = pack.properties().values.get("texture.noise");
        Custom own = path == null || path.contains(":") ? null : custom(path, true);
        if (own != null && own.dimensions == 2) {
            return own.texture;
        }
        int size = world.directives.noiseResolution > 0 ? world.directives.noiseResolution : 256;
        byte[] pixels = new byte[size * size * 4];
        new Random(0).nextBytes(pixels);
        return texture(size, size, pixels, true, true);
    }

    private Texture png(String path, boolean linear) {
        String file = path.startsWith("/") ? path.substring(1) : path;
        try {
            byte[] bytes = pack.file(file);
            BufferedImage image = bytes == null ? null : ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null) {
                LOG.warn("Ichor: shader pack {}: no image {}", pack.name(), path);
                return null;
            }
            int w = image.getWidth();
            int h = image.getHeight();
            int[] argb = image.getRGB(0, 0, w, h, null, 0, w);
            byte[] rgba = new byte[argb.length * 4];
            for (int i = 0; i < argb.length; i++) {
                rgba[i * 4] = (byte) (argb[i] >> 16);
                rgba[i * 4 + 1] = (byte) (argb[i] >> 8);
                rgba[i * 4 + 2] = (byte) argb[i];
                rgba[i * 4 + 3] = (byte) (argb[i] >>> 24);
            }
            String blur = meta(file, "blur");
            return texture(w, h, rgba, blur == null ? linear : blur.equals("true"), !"true".equals(meta(file, "clamp")));
        } catch (IOException | RuntimeException e) {
            LOG.warn("Ichor: shader pack {}: can't read {}: {}", pack.name(), path, e.toString());
            return null;
        }
    }

    /**
     * {@code texture.<stage>.<sampler>}, and Iris' {@code customTexture.<sampler>} for every stage: an image of the pack,
     * a file in a raw format ({@link RawTexture}), or one of the game's textures ({@code minecraft:...}).
     */
    private void customTextures() {
        pack.properties().values.forEach((key, value) -> {
            String[] parts = key.split("\\.");
            boolean everywhere = parts.length == 2 && parts[0].equals("customTexture");
            // A number after the name tells apart lines for one sampler, under conditions.
            if (!everywhere && (parts.length < 3 || parts.length > 4 || !parts[0].equals("texture"))) {
                return;
            }
            Custom found = value.contains(":") ? new Custom(null, 2, value.trim()) : custom(value.trim(), false);
            if (found != null) {
                String name = parts[everywhere ? 1 : 2];
                Map<String, Custom> stage = custom.computeIfAbsent(everywhere ? "" : parts[1], s -> new HashMap<>());
                stage.put(name, found);
                // A buffer's old name and its number are the same sampler.
                int buffer = ShaderDirectives.colorBuffer(name);
                if (buffer >= 0) {
                    stage.put("colortex" + buffer, found);
                }
            }
        });
    }

    /** The texture the pack names for a sampler in a stage's programs, or null. */
    private Custom custom(String stage, String name) {
        int buffer = ShaderDirectives.colorBuffer(name);
        for (String s : new String[]{stage, ""}) {
            Map<String, Custom> own = custom.getOrDefault(s, Map.of());
            Custom found = own.get(name);
            if (found == null && buffer >= 0) {
                found = own.get("colortex" + buffer);
            }
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** A file of the pack as a texture: an image, or with a format after its name a raw one. */
    private Custom custom(String value, boolean linear) {
        if (value.indexOf(' ') < 0) {
            Texture texture = png(value.lastIndexOf('.') > value.lastIndexOf('/') ? value : value + ".png", linear);
            return texture == null ? null : new Custom(texture, 2, null);
        }
        try {
            RawTexture raw = RawTexture.read(value, pack::file);
            return new Custom(upload(raw), raw.dimensions(), null);
        } catch (IOException | RuntimeException e) {
            LOG.warn("Ichor: shader pack {}: can't read the raw texture {}: {}", pack.name(), value, e.toString());
            return null;
        }
    }

    private Texture upload(RawTexture raw) {
        boolean integer = raw.ints() != null;
        int format = integer ? raw.unsigned() ? VK_FORMAT_R32G32B32A32_UINT : VK_FORMAT_R32G32B32A32_SINT : VK_FORMAT_R32G32B32A32_SFLOAT;
        boolean half = !integer && (gpu.formatFeatures(format, false) & VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT) == 0;
        if (half) {
            format = VK_FORMAT_R16G16B16A16_SFLOAT;
        }
        // Vulkan promises 256 texels a side for volumes; GPUs have 2048 and more.
        if (Math.max(raw.width(), Math.max(raw.height(), raw.depth())) > (raw.dimensions() == 3 ? Math.min(2048, gpu.maxTextureSize) : gpu.maxTextureSize)) {
            throw new IllegalArgumentException("larger than the GPU's textures");
        }
        Image image = switch (raw.dimensions()) {
            case 1 -> Image.line(gpu, renderer.imageMemory, raw.width(), format, CUSTOM_USAGE);
            case 3 -> Image.volume(gpu, renderer.imageMemory, raw.width(), raw.height(), raw.depth(), format, CUSTOM_USAGE);
            default -> new Image(gpu, renderer.imageMemory, raw.width(), raw.height(), 1, format, CUSTOM_USAGE, VK_IMAGE_ASPECT_COLOR_BIT);
        };
        ownImages.add(image);
        int count = integer ? raw.ints().length : raw.floats().length;
        Renderer.PixelStore store = renderer.createPixelStore(count * (half ? 2L : 4L));
        if (integer) {
            MemoryUtil.memIntBuffer(store.address, count).put(raw.ints());
        } else if (half) {
            for (int i = 0; i < count; i++) {
                MemoryUtil.memPutShort(store.address + i * 2L, Float.floatToFloat16(raw.floats()[i]));
            }
        } else {
            MemoryUtil.memFloatBuffer(store.address, count).put(raw.floats());
        }
        renderer.endPass();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            barrier(stack, image, VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
            VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
            region.get(0).imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
            region.get(0).imageExtent().set(raw.width(), raw.height(), raw.depth());
            vkCmdCopyBufferToImage(renderer.commands(), store.buffer.handle, image.handle, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region);
            barrier(stack, image, VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, COLOR_READ);
        }
        renderer.releasePixelStore(store);
        // They are blended and clamped unless the pack's .mcmeta says otherwise; integers can't be blended.
        boolean linear = !integer && !"false".equals(meta(raw.path(), "blur"));
        return new Texture(image.view, sampler(linear, "false".equals(meta(raw.path(), "clamp")), 0, false), COLOR_READ);
    }

    /** What a texture's {@code .mcmeta} says of its {@code blur} or {@code clamp}; null for nothing. */
    private String meta(String path, String name) {
        try {
            byte[] bytes = pack.file(path + ".mcmeta");
            Matcher m = Pattern.compile("\"" + name + "\"\\s*:\\s*\"?(true|false)").matcher(bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8));
            return m.find() ? m.group(1) : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** One of the game's textures, or one's normal or specular map; null when the game hasn't loaded it. */
    private Texture gameTexture(String name) {
        boolean normal = name.endsWith("_n.png");
        boolean specular = name.endsWith("_s.png");
        GLTexture texture = GL.texture(game.texture(normal || specular ? name.substring(0, name.length() - 6) + ".png" : name));
        if (normal || specular) {
            // Not read here, where a pass is open: as it's first drawn.
            MaterialMaps.Maps maps = texture == null ? null : materials.known(texture);
            return maps == null ? null : map(normal ? maps.normals() : maps.specular(), normal ? normals : black);
        }
        return texture == null || texture.image == null ? null : new Texture(texture.image.view, texture.magFilter == GL_LINEAR ? linearSampler() : nearestSampler, COLOR_READ);
    }

    private Texture map(Image image, Texture otherwise) {
        return image == null ? otherwise : new Texture(image.view, mapSampler, COLOR_READ);
    }

    private Texture texture(Program p, Slot slot) {
        String name = slot.name;
        int buffer = ShaderDirectives.colorBuffer(name);
        // A custom texture in place of a colour buffer is for the passes before the first that writes the buffer.
        Custom own = !p.world && buffer >= 0 && (written & 1 << buffer) != 0 ? null : custom(p.textures, name);
        if (own != null && own.dimensions == slot.dimensions) {
            Texture texture = own.game != null ? gameTexture(own.game) : own.texture;
            return texture != null ? texture : white;
        }
        if (slot.dimensions != 2) {
            return slot.dimensions == 3 ? white3D : white1D;
        }
        if (!p.world && buffer < 0 && !slot.shadow && gameUnit(name) == 0) {
            buffer = 0;
        }
        if (p.shadow && buffer >= 0) {
            return white;
        }
        if (buffer >= 0 && buffer < buffers.length && buffers[buffer] != null) {
            ColorBuffer b = buffers[buffer];
            int side = b.main;
            if (p.gbuffers && contains(p.targets, buffer)) {
                // It's being drawn into; Vulkan has no answer for reading it at the same time, and OpenGL's is undefined.
                side = 1 - side;
            }
            return new Texture(b.samples[side], b.integer ? nearestSampler : b.mipmapped[side] ? mipSampler() : linearSampler(), b.images[side].rest);
        }
        return switch (name) {
            // While the world is drawn the depth is being written: the copy without translucents is what can be read.
            case "depthtex0", "gdepthtex" -> depth(p.gbuffers ? 1 : 0);
            case "depthtex1" -> depth(1);
            case "depthtex2" -> depth(2);
            case "noisetex" -> noise;
            case "normals" -> map(maps.normals(), normals);
            case "specular" -> map(maps.specular(), black);
            // The shadow map's first depth goes by "watershadow" in a program that has both old names.
            case "shadow" -> shadowDepth(p, p.bindings.containsKey("watershadow") ? 1 : 0, slot.shadow);
            case "watershadow", "shadowtex0", "shadowtex0HW" -> shadowDepth(p, 0, slot.shadow);
            case "shadowtex1", "shadowtex1HW" -> shadowDepth(p, 1, slot.shadow);
            case "shadowcolor", "shadowcolor0" -> shadowColor(p, 0);
            case "shadowcolor1" -> shadowColor(p, 1);
            default -> slot.shadow ? new Texture(litShadow.view, compareSampler, DEPTH_READ) : white;
        };
    }

    private Texture shadowDepth(Program p, int i, boolean compare) {
        // While it's being drawn it can't be read.
        boolean there = !p.shadow && shadowDepths.length > 0;
        i = Math.min(i, Math.max(0, shadowDepths.length - 1));
        boolean nearest = world.directives.shadowNearest[i];
        long sampler = compare ? nearest ? compareNearestSampler : compareSampler
                : nearest || !filtersDepth ? nearestSampler : linearSampler();
        return new Texture(there ? shadowDepths[i].view : litShadow.view, sampler, DEPTH_READ);
    }

    private Texture shadowColor(Program p, int i) {
        if (p.shadow || i >= shadowColors.length) {
            return white;
        }
        ColorBuffer b = shadowColors[i];
        boolean nearest = b.integer || world.directives.shadowColorNearest[i];
        return new Texture(b.samples[b.main], nearest ? nearestSampler : b.mipmapped[b.main] ? mipSampler() : linearSampler(), b.images[b.main].rest);
    }

    private Texture depth(int i) {
        return new Texture(depths[i].view, nearestSampler, DEPTH_READ);
    }

    private long linear;
    private long mipped;

    private long linearSampler() {
        return linear != 0 ? linear : (linear = sampler(true, false, 0, false));
    }

    private long mipSampler() {
        return mipped != 0 ? mipped : (mipped = sampler(true, false, 16, false));
    }

    private static boolean contains(int[] list, int value) {
        for (int i : list) {
            if (i == value) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------------------------------------ drawing

    /** The game's draws go to the pack from here on, or to the window again. */
    public void setActive(boolean on) {
        if (on != active) {
            renderer.endPass();
            active = on;
            current = null;
            forced = null;
            selected = null;
            bound = null;
            renderer.targetsSwitched();
        }
    }

    /** The resource packs changed: the textures' normal and specular maps are read again. */
    public void resourcesChanged() {
        materials.forget();
        maps = MaterialMaps.NONE;
        imagesVersion++;
    }

    /** Whether one of the pack's programs has a uniform. */
    public boolean uses(String uniform) {
        return used.contains(uniform);
    }

    /**
     * What the game draws next, null for things that go by whether they're textured and lit; and what the
     * {@code renderStage} uniform calls it ({@link Environment#renderStage}).
     */
    public void select(ProgramId id, String stage) {
        selected = id;
        stage(stage);
    }

    public void stage(String name) {
        stage = name;
        if (staged) {
            uniforms.set("renderStage", Environment.renderStage(name));
        }
    }

    /** Finds the program for the next draw; true if it's another than the last one's. */
    boolean choose(State s) {
        boolean another = program(s);
        maps = current.mapped || sizesAtlas && current.world ? materials.of(s.texture2D[0] ? s.boundTexture[0] : null) : MaterialMaps.NONE;
        return another;
    }

    private boolean program(State s) {
        Program next;
        if (forced != null) {
            next = forced;
        } else if (shadowing) {
            next = chosen.get(selected == null ? ProgramId.SHADOW : selected);
        } else {
            ProgramId id = selected;
            boolean textured = s.texture2D[0];
            if (id == null) {
                id = !textured ? ProgramId.BASIC : s.texture2D[1] ? ProgramId.TEXTURED_LIT : ProgramId.TEXTURED;
            } else if (id == ProgramId.SKY_BASIC && textured) {
                id = ProgramId.SKY_TEXTURED;
            } else if (id == ProgramId.SKY_BASIC && stage.equals("MOON")) {
                // The game draws the stars after the moon, and nothing textured after them.
                stage("STARS");
            } else if (translucent && id == ProgramId.ENTITIES) {
                id = ProgramId.ENTITIES_TRANSLUCENT;
            } else if (translucent && id == ProgramId.BLOCK) {
                id = ProgramId.BLOCK_TRANSLUCENT;
            }
            next = chosen.get(id);
        }
        if (next == current) {
            return false;
        }
        current = next;
        return true;
    }

    /** Whether a render pass open now is the current program's. */
    boolean inPass() {
        return passProgram == current || passProgram != null && current != null && !current.window && !passProgram.window
                && passProgram.gbuffers == current.gbuffers && passProgram.shadow == current.shadow && passProgram.world == current.world && Arrays.equals(passProgram.targets, current.targets);
    }

    /** The render pass over the current program's colour buffers; with the depth while the world is drawn. */
    void beginPass(MemoryStack stack, VkRenderPassBeginInfo begin) {
        Program p = current;
        passProgram = p;
        renderPass(p);
        List<Long> views = new ArrayList<>();
        views.add(p.renderPass);
        for (int i = 0; i < p.targets.length; i++) {
            if (p.usable(i)) {
                ColorBuffer b = p.attachment(i);
                views.add(b.targets[p.world ? b.main : 1 - b.main]);
            }
        }
        if (p.world) {
            views.add((p.shadow ? shadowDepths : depths)[0].view);
        }
        int passWidth = p.passWidth();
        int passHeight = p.passHeight();
        sync();
        Long framebuffer = framebuffers.get(views);
        if (framebuffer == null) {
            LongBuffer attachments = stack.mallocLong(views.size() - 1);
            for (int i = 1; i < views.size(); i++) {
                attachments.put(i - 1, views.get(i));
            }
            VkFramebufferCreateInfo info = VkFramebufferCreateInfo.calloc(stack).sType$Default().renderPass(p.renderPass)
                    .pAttachments(attachments).width(passWidth).height(passHeight).layers(1);
            LongBuffer created = stack.mallocLong(1);
            Device.check(vkCreateFramebuffer(gpu.device, info, null, created), "vkCreateFramebuffer");
            framebuffer = created.get(0);
            framebuffers.put(views, framebuffer);
        }
        begin.renderPass(p.renderPass).framebuffer(framebuffer);
        begin.renderArea().extent().set(passWidth, passHeight);
    }

    long renderPass(Program p) {
        if (p.renderPass != 0) {
            return p.renderPass;
        }
        List<Integer> key = new ArrayList<>();
        for (int i = 0; i < p.targets.length; i++) {
            key.add(p.usable(i) ? p.attachment(i).format : 0);
            key.add(p.usable(i) ? p.attachment(i).images[0].rest : 0);
        }
        key.add(p.world ? -1 : -2);
        Long known = renderPasses.get(key);
        if (known == null) {
            known = createRenderPass(p);
            renderPasses.put(key, known);
        }
        return p.renderPass = known;
    }

    private long createRenderPass(Program p) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            int colors = 0;
            for (int i = 0; i < p.targets.length; i++) {
                colors += p.usable(i) ? 1 : 0;
            }
            VkAttachmentDescription.Buffer attachments = VkAttachmentDescription.calloc(colors + (p.world ? 1 : 0), stack);
            VkAttachmentReference.Buffer references = VkAttachmentReference.calloc(p.targets.length, stack);
            int at = 0;
            for (int i = 0; i < p.targets.length; i++) {
                if (!p.usable(i)) {
                    references.get(i).attachment(VK_ATTACHMENT_UNUSED).layout(VK_IMAGE_LAYOUT_UNDEFINED);
                    continue;
                }
                attachment(attachments.get(at), p.attachment(i).format, p.attachment(i).images[0].rest);
                references.get(i).attachment(at++).layout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
            }
            VkSubpassDescription.Buffer subpass = VkSubpassDescription.calloc(1, stack);
            subpass.get(0).pipelineBindPoint(VK_PIPELINE_BIND_POINT_GRAPHICS).colorAttachmentCount(p.targets.length).pColorAttachments(references);
            if (p.world) {
                attachment(attachments.get(at), DEPTH_FORMAT, DEPTH_READ);
                subpass.get(0).pDepthStencilAttachment(VkAttachmentReference.calloc(stack).attachment(at)
                        .layout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL));
            }
            int writing = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT
                    | VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT;
            int reading = VK_PIPELINE_STAGE_VERTEX_SHADER_BIT | VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT
                    | (gpu.compute ? VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT : 0);
            int writes = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT;
            int reads = VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT;
            VkSubpassDependency.Buffer dependencies = VkSubpassDependency.calloc(2, stack);
            dependencies.get(0).srcSubpass(VK_SUBPASS_EXTERNAL).dstSubpass(0).srcStageMask(writing | reading)
                    .srcAccessMask(writes).dstStageMask(writing).dstAccessMask(writes | reads);
            dependencies.get(1).srcSubpass(0).dstSubpass(VK_SUBPASS_EXTERNAL).srcStageMask(writing).srcAccessMask(writes)
                    .dstStageMask(writing | reading).dstAccessMask(writes | reads | VK_ACCESS_SHADER_READ_BIT);
            VkRenderPassCreateInfo info = VkRenderPassCreateInfo.calloc(stack).sType$Default()
                    .pAttachments(attachments).pSubpasses(subpass).pDependencies(dependencies);
            LongBuffer created = stack.mallocLong(1);
            Device.check(vkCreateRenderPass(gpu.device, info, null, created), "vkCreateRenderPass");
            return created.get(0);
        }
    }

    private static void attachment(VkAttachmentDescription a, int format, int layout) {
        a.format(format).samples(VK_SAMPLE_COUNT_1_BIT).loadOp(VK_ATTACHMENT_LOAD_OP_LOAD).storeOp(VK_ATTACHMENT_STORE_OP_STORE)
                .stencilLoadOp(VK_ATTACHMENT_LOAD_OP_DONT_CARE).stencilStoreOp(VK_ATTACHMENT_STORE_OP_DONT_CARE)
                .initialLayout(layout).finalLayout(layout);
    }

    /** The command buffer is a new one: nothing is bound in it. */
    void commandsBegun() {
        bound = null;
    }

    /** The program's uniforms as they are now, and its textures, as set 3. */
    void bind(State s) {
        Program p = current;
        stored |= !p.storages.isEmpty();
        if (s.fog) {
            uniforms.set("fogMode", s.fogMode);
            uniforms.set("fogDensity", s.fogDensity);
        } else {
            uniforms.set("fogMode", 0);
        }
        // Kept without fog too, as the full-screen passes that draw a pack's own fog read them.
        if (s.fogMode == GL_LINEAR) {
            uniforms.set("fogStart", s.fogStart);
            uniforms.set("fogEnd", s.fogEnd);
        } else {
            // Newer versions' fog is always linear, and packs for them know no other: from the eye to where this one hides 95%.
            uniforms.set("fogStart", 0);
            uniforms.set("fogEnd", (s.fogMode == GL_EXP2 ? 1.73F : 3) / Math.max(s.fogDensity, 1e-4F));
        }
        if (tinted) {
            // A living entity's red as it's hurt and a creeper's white: 1.8.9 mixes them in with the lightmap's unit.
            float[] tint = s.envColor[1];
            boolean mixes = s.texture2D[1] && s.envMode[1] == GL_COMBINE && s.combineRgb[1] == GL_INTERPOLATE;
            uniforms.set("entityColor", mixes ? tint[0] : 0, mixes ? tint[1] : 0, mixes ? tint[2] : 0, mixes ? tint[3] : 0);
        }
        if (sizesAtlas && p.world) {
            uniforms.set("atlasSize", maps.atlasWidth(), maps.atlasHeight());
            if (maps.atlasWidth() > 0) {
                uniforms.set("terrainTextureSize", maps.atlasWidth(), maps.atlasHeight());
            }
        }
        prepare(p);
        if (bound == p && boundSet == p.set && boundVertexOffset == p.vertexOffset && boundFragmentOffset == p.fragmentOffset) {
            return;
        }
        renderer.flushForUniforms();
        bound = p;
        boundSet = p.set;
        boundVertexOffset = p.vertexOffset;
        boundFragmentOffset = p.fragmentOffset;
        bindSet(p, VK_PIPELINE_BIND_POINT_GRAPHICS);
    }

    private void bindSet(Program p, int point) {
        setPointer.put(0, p.set);
        offsets.put(0, p.vertexOffset).put(1, p.fragmentOffset);
        vkCmdBindDescriptorSets(renderer.commands(), point, p.layout, 3, setPointer, offsets);
    }

    /** Writes a program's uniforms and set, where they aren't what they were. */
    private void prepare(Program p) {
        long frame = renderer.frameNumber();
        if (p.writtenVersion != uniforms.version || p.writtenFrame != frame) {
            writeUniforms(p);
            p.writtenVersion = uniforms.version;
            p.writtenFrame = frame;
        }
        long vertices = renderer.compactVertices();
        if (p.setFrame != frame || p.setBuffer != p.uniformBuffer || p.setImages != imagesVersion || p.setVertices != vertices) {
            p.sets.clear();
            p.setFrame = frame;
            p.setBuffer = p.uniformBuffer;
            p.setImages = imagesVersion;
            p.setVertices = vertices;
        }
        // What's drawn changes from texture to texture; few of them have maps.
        MaterialMaps.Maps own = p.mapped ? maps : MaterialMaps.NONE;
        Long known = p.sets.get(own);
        if (known == null) {
            known = writeSet(p, frame, vertices);
            p.sets.put(own, known);
        }
        p.set = known;
    }

    private void writeUniforms(Program p) {
        int vertexSize = Math.max(16, p.code.vertexInfo.uniformBlockSize);
        int fragmentSize = Math.max(16, p.code.fragmentInfo.uniformBlockSize);
        int alignment = gpu.uniformAlignment;
        int fragmentAt = (vertexSize + alignment - 1) / alignment * alignment;
        Stream stream = renderer.stream();
        stream.allocate(fragmentAt + fragmentSize, alignment);
        MemoryUtil.memSet(stream.address, 0, fragmentAt + fragmentSize);
        write(p.code.vertexInfo.uniforms.values(), p.code.initial, stream.address);
        write(p.code.fragmentInfo.uniforms.values(), p.code.initial, stream.address + fragmentAt);
        p.uniformBuffer = stream.buffer;
        p.vertexOffset = (int) stream.offset;
        p.fragmentOffset = (int) stream.offset + fragmentAt;
    }

    /** Each uniform of a block from the value of its name; one OptiFine doesn't have stays at its initial value, as in OpenGL. */
    private void write(Collection<Spirv.Member> members, Map<String, float[]> initial, long block) {
        for (Spirv.Member m : members) {
            float[] value = uniforms.value(m.name());
            if (value == null) {
                value = initial.get(m.name());
            }
            if (value == null) {
                continue;
            }
            int rows = m.components();
            int given = m.columns() > 1 ? (int) Math.sqrt(value.length) : value.length;
            for (int column = 0; column < m.columns(); column++) {
                for (int row = 0; row < Math.min(rows, given); row++) {
                    int from = column * given + row;
                    if (from >= value.length) {
                        break;
                    }
                    long at = block + m.offset() + (long) column * m.matrixStride() + row * 4L;
                    if (m.type() == Spirv.FLOAT) {
                        MemoryUtil.memPutFloat(at, value[from]);
                    } else {
                        MemoryUtil.memPutInt(at, (int) value[from]);
                    }
                }
            }
        }
    }

    private long writeSet(Program p, long frame, long vertices) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long set = allocateSet(stack, p, frame);
            int count = FIRST_SAMPLER_BINDING + p.slots.size() + p.storages.size();
            VkWriteDescriptorSet.Buffer write = VkWriteDescriptorSet.calloc(count, stack);
            for (int stage = 0; stage < 2; stage++) {
                Spirv info = stage == 0 ? p.code.vertexInfo : p.code.fragmentInfo;
                VkDescriptorBufferInfo.Buffer b = VkDescriptorBufferInfo.calloc(1, stack);
                b.get(0).buffer(p.uniformBuffer).range(Math.max(16, info.uniformBlockSize));
                write.get(stage).sType$Default().dstSet(set).dstBinding(stage).descriptorCount(1)
                        .descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC).pBufferInfo(b);
            }
            VkDescriptorBufferInfo.Buffer b = VkDescriptorBufferInfo.calloc(1, stack);
            // Before the first chunk there are no compact vertices; the binding still needs a buffer.
            b.get(0).buffer(vertices).range(VK_WHOLE_SIZE);
            write.get(2).sType$Default().dstSet(set).dstBinding(Glsl.PACK_VERTICES_BINDING).descriptorCount(1)
                    .descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).pBufferInfo(b);
            for (int i = 0; i < p.slots.size(); i++) {
                Texture t = texture(p, p.slots.get(i));
                VkDescriptorImageInfo.Buffer image = VkDescriptorImageInfo.calloc(1, stack);
                image.get(0).sampler(t.sampler).imageView(t.view).imageLayout(t.layout);
                write.get(FIRST_SAMPLER_BINDING + i).sType$Default().dstSet(set).dstBinding(p.slots.get(i).binding).descriptorCount(1)
                        .descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).pImageInfo(image);
            }
            for (int i = 0; i < p.storages.size(); i++) {
                Storage s = p.storages.get(i);
                VkWriteDescriptorSet w = write.get(FIRST_SAMPLER_BINDING + p.slots.size() + i).sType$Default().dstSet(set).dstBinding(s.binding).descriptorCount(1);
                if (s.buffer < 0) {
                    VkDescriptorImageInfo.Buffer image = VkDescriptorImageInfo.calloc(1, stack);
                    image.get(0).imageView(storageView(s)).imageLayout(VK_IMAGE_LAYOUT_GENERAL);
                    w.descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE).pImageInfo(image);
                } else {
                    GpuBuffer buffer = storageBuffers.get(s.buffer);
                    VkDescriptorBufferInfo.Buffer whole = VkDescriptorBufferInfo.calloc(1, stack);
                    whole.get(0).buffer((buffer != null ? buffer : noBuffer).handle).range(VK_WHOLE_SIZE);
                    w.descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).pBufferInfo(whole);
                }
            }
            vkUpdateDescriptorSets(gpu.device, write, null);
            return set;
        }
    }

    /** A set from the frame slot's pools, which start over with each of its frames. */
    private long allocateSet(MemoryStack stack, Program p, long frame) {
        List<Long> own = pools.get(renderer.slot());
        if (frame != frameSeen) {
            frameSeen = frame;
            for (long used : own) {
                vkResetDescriptorPool(gpu.device, used, 0);
            }
            pool = 0;
            setsLeft = own.isEmpty() ? 0 : SETS_PER_POOL;
        }
        LongBuffer created = stack.mallocLong(1);
        if (setsLeft == 0 && (own.isEmpty() || ++pool >= own.size())) {
            VkDescriptorPoolSize.Buffer sizes = VkDescriptorPoolSize.calloc(4, stack);
            sizes.get(0).type(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC).descriptorCount(SETS_PER_POOL * 2);
            sizes.get(1).type(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(SETS_PER_POOL * 4);
            sizes.get(3).type(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE).descriptorCount(SETS_PER_POOL * 8);
            sizes.get(2).type(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(SETS_PER_POOL * 32);
            Device.check(vkCreateDescriptorPool(gpu.device, VkDescriptorPoolCreateInfo.calloc(stack).sType$Default()
                    .maxSets(SETS_PER_POOL).pPoolSizes(sizes), null, created), "vkCreateDescriptorPool");
            own.add(created.get(0));
            pool = own.size() - 1;
        }
        if (setsLeft == 0) {
            setsLeft = SETS_PER_POOL;
        }
        setsLeft--;
        Device.check(vkAllocateDescriptorSets(gpu.device, VkDescriptorSetAllocateInfo.calloc(stack).sType$Default()
                .descriptorPool(own.get(pool)).pSetLayouts(stack.longs(p.setLayout)), created), "vkAllocateDescriptorSets");
        return created.get(0);
    }

    // ------------------------------------------------------------------------------------------------ the shadow map

    /** Whether the pack reads a shadow map, so that there is one to draw. */
    public boolean hasShadows() {
        return shadowDepths.length > 0;
    }

    public int shadowSize() {
        return shadowSize;
    }

    boolean shadowing() {
        return shadowing;
    }

    /** The game's draws go into the shadow map, emptied, until {@link #endShadows}. */
    public void beginShadows() {
        renderer.endPass();
        ShaderDirectives d = world.directives;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            for (Image depth : shadowDepths) {
                clearDepth(stack, depth, DEPTH_READ);
            }
            for (int i = 0; i < shadowColors.length; i++) {
                if (d.shadowColorClear[i]) {
                    float[] color = d.shadowColorClearColors[i];
                    ColorBuffer b = shadowColors[i];
                    clear(stack, b.images[b.main], b.integer, color == null ? WHITE : color, b.images[b.main].rest);
                }
            }
        }
        shadowing(true);
    }

    /** What's translucent is drawn from here on: the depth so far is kept for {@code shadowtex1}. */
    public void shadowTranslucent() {
        if (shadowDepths.length > 1) {
            copyDepth(shadowDepths[0], shadowDepths[1]);
        }
    }

    public void endShadows() {
        for (ColorBuffer b : shadowColors) {
            makeMipmaps(b);
        }
        passes(ProgramId.Stage.SHADOWCOMP);
        shadowing(false);
    }

    /** The start of the world's frame, its camera known: the pack's images emptied, and the passes before everything else. */
    public void begin() {
        translucent = false;
        renderer.endPass();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            for (OwnImage own : images) {
                if (own.asked.cleared() && own.image != null) {
                    clear(stack, own.image, own.integer, new float[4], VK_IMAGE_LAYOUT_GENERAL);
                }
            }
        }
        if (setUp) {
            setUp = false;
            passes(ProgramId.Stage.SETUP);
        }
        passes(ProgramId.Stage.BEGIN);
    }

    /** What's drawn from here on comes after the opaque world and the passes over it. */
    public void translucent() {
        translucent = true;
    }

    private void shadowing(boolean on) {
        renderer.endPass();
        shadowing = on;
        current = null;
        selected = null;
        bound = null;
        renderer.targetsSwitched();
    }

    // ------------------------------------------------------------------------------------------------ passes

    /** Runs the full-screen passes of a stage, in order ({@code deferred} to {@code deferred15}, ...). */
    public void passes(ProgramId.Stage stage) {
        boolean counted = stage == ProgramId.Stage.DEFERRED || stage == ProgramId.Stage.COMPOSITE;
        written = 0;
        if (stage != ProgramId.Stage.SHADOWCOMP) {
            flip(stage.prefix + "_pre", new int[0]);
        }
        for (PackProgram source : world.programs.values()) {
            if (source.id.stage() != stage || counted && passesRun >= Config.SHADER_PASSES) {
                continue;
            }
            Program p = programs.get(source);
            if (p == null && source.computes.isEmpty()) {
                continue;
            }
            passesRun += counted ? 1 : 0;
            run(p, source);
            if (p != null && p.onShadow) {
                for (int i = 0; i < shadowColors.length; i++) {
                    if (contains(p.targets, i)) {
                        shadowColors[i].main = 1 - shadowColors[i].main;
                        imagesVersion++;
                    }
                }
            } else if (p != null) {
                flip(source.path, p.targets);
                for (int target : p.targets) {
                    written |= target >= 0 ? 1 << target : 0;
                }
            }
        }
    }

    /** Runs one of a pass' compute shaders. */
    private void dispatch(Program p) {
        renderer.endPass();
        sync();
        prepare(p);
        vkCmdBindPipeline(renderer.commands(), VK_PIPELINE_BIND_POINT_COMPUTE, p.computePipeline);
        bindSet(p, VK_PIPELINE_BIND_POINT_COMPUTE);
        ShaderProperties.Indirect indirect = ShaderProperties.of(pack.properties().indirects, p.name);
        GpuBuffer from = indirect == null ? null : storageBuffers.get(indirect.buffer());
        int[] groups = p.code.groups;
        if (from != null) {
            vkCmdDispatchIndirect(renderer.commands(), from.handle, indirect.offset());
        } else if (groups != null) {
            vkCmdDispatch(renderer.commands(), groups[0], groups[1], groups[2]);
        } else {
            int[] local = p.code.vertexInfo.localSize;
            vkCmdDispatch(renderer.commands(), (int) Math.ceil(Math.ceil(width * p.code.groupsOfWindow[0]) / local[0]),
                    (int) Math.ceil(Math.ceil(height * p.code.groupsOfWindow[1]) / local[1]), 1);
        }
        // What it read may be drawn into next, too.
        stored = true;
    }

    /** Has the programs that follow see what those before wrote into images and buffers. Outside of render passes only. */
    private void sync() {
        if (!stored) {
            return;
        }
        stored = false;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkMemoryBarrier.Buffer all = VkMemoryBarrier.calloc(1, stack);
            all.get(0).sType$Default().srcAccessMask(VK_ACCESS_MEMORY_WRITE_BIT).dstAccessMask(VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT);
            int everything = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
            vkCmdPipelineBarrier(renderer.commands(), everything, everything, 0, all, null, null);
        }
    }

    /** The final pass, or the first colour buffer as it is, into the window. The pack isn't {@link #active} after it. */
    public void finish() {
        run(finalPass, world.program(ProgramId.FINAL));
        passesRun = 0;
        setActive(false);
    }

    private void run(Program p, PackProgram source) {
        int mipmaps = source == null ? 0 : source.mipmaps();
        for (int i = 0; i < buffers.length; i++) {
            if ((mipmaps & 1 << i) != 0 && buffers[i] != null) {
                makeMipmaps(buffers[i]);
            }
        }
        if (source != null) {
            for (PackProgram.Compute c : source.computes) {
                Program compute = computes.get(c);
                if (compute != null) {
                    dispatch(compute);
                }
            }
        }
        if (p == null) {
            return;
        }
        renderer.endPass();
        forced = p;
        ShaderProperties.Scale scale = source == null ? null : ShaderProperties.of(pack.properties().scales, source.path);
        int w = p.passWidth();
        int h = p.passHeight();
        if (scale == null) {
            renderer.drawFullScreen(0, 0, w, h);
        } else {
            renderer.drawFullScreen(Math.round(scale.x() * w), Math.round(scale.y() * h), Math.round(scale.scale() * w), Math.round(scale.scale() * h));
        }
        renderer.endPass();
        forced = null;
    }

    private void flip(String program, int[] targets) {
        Map<Integer, Boolean> own = Objects.requireNonNullElse(ShaderProperties.of(pack.properties().flips, program), Map.of());
        for (int i = 0; i < buffers.length; i++) {
            if (buffers[i] != null && own.getOrDefault(i, contains(targets, i))) {
                buffers[i].main = 1 - buffers[i].main;
                imagesVersion++;
            }
        }
    }

    /** The {@code blend.<program>} of the pack's properties for the current program, or null to blend as the game says. */
    ShaderProperties.Blend blend() {
        return ShaderProperties.of(pack.properties().blends, current.name);
    }

    /** The window's render pass is another: the final pass' pipelines were made for the old one. */
    void windowPassChanged() {
        finalPass.dropPipelines();
    }

    /** Frees everything; the GPU must be idle. */
    public void destroy() {
        releaseImages();
        materials.destroy();
        for (Program p : programs.values()) {
            p.destroy();
        }
        if (!programs.containsValue(finalPass)) {
            finalPass.destroy();
        }
        fallback.destroy();
        if (shadowFallback != null) {
            shadowFallback.destroy();
        }
        for (Program p : computes.values()) {
            p.destroy();
        }
        for (ColorBuffer b : shadowColors) {
            for (int side = 0; side < 2; side++) {
                // Null, for which there's nothing to do, where there is no second image.
                vkDestroyImageView(gpu.device, b.targets[side], null);
                vkDestroyImageView(gpu.device, b.samples[side], null);
            }
        }
        for (OwnImage own : images) {
            if (own.image != null) {
                own.image.destroy(gpu);
            }
        }
        for (GpuBuffer b : storageBuffers.values()) {
            b.destroy(gpu);
        }
        if (noBuffer != null) {
            noBuffer.destroy(gpu);
        }
        for (long pass : renderPasses.values()) {
            vkDestroyRenderPass(gpu.device, pass, null);
        }
        for (Image image : ownImages) {
            image.destroy(gpu);
        }
        for (long sampler : ownSamplers) {
            vkDestroySampler(gpu.device, sampler, null);
        }
        for (List<Long> own : pools) {
            for (long p : own) {
                vkDestroyDescriptorPool(gpu.device, p, null);
            }
        }
        for (GpuBuffer b : centerDepth) {
            if (b != null) {
                b.destroy(gpu);
            }
        }
        MemoryUtil.memFree(setPointer);
        MemoryUtil.memFree(offsets);
    }
}
