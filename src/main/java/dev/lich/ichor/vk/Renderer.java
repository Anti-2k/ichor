package dev.lich.ichor.vk;

import dev.lich.ichor.Config;
import dev.lich.ichor.gl.AnimatedSprites;
import dev.lich.ichor.gl.GLTexture;
import dev.lich.ichor.gl.HudTarget;
import dev.lich.ichor.gl.Programs;
import dev.lich.ichor.gl.Mat4;
import dev.lich.ichor.gl.State;
import dev.lich.ichor.shaderpack.ShaderProperties;
import dev.lich.ichor.options.Options;
import dev.lich.ichor.lwjgl.vulkan.*;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static dev.lich.ichor.gl.GLC.*;
import static dev.lich.ichor.lwjgl.vulkan.KHRSwapchain.*;
import static dev.lich.ichor.lwjgl.vulkan.VK10.*;

/**
 * Draws the game's OpenGL frame with Vulkan. The frame goes into images of the renderer's own (color and
 * depth), in one render pass that is ended whenever something has to happen outside one (a texture upload, a
 * copy, a read back) and begun again after; at the buffer swap the color image is copied to the window's
 * swapchain. Two frames are in flight: what one frame allocated is reused, and what it deleted is destroyed,
 * once the GPU has finished it.
 *
 * <p>Everything here runs on the thread that renders. The OpenGL state comes from {@link State}, whose dirty
 * flags say what to send again.
 */
public final class Renderer {
    private static final Logger LOG = LogManager.getLogger("Ichor");

    public static final int VERTEX_SIZE = 36;
    /** A vertex of chunk sections' display lists in the compact terrain format (see {@code gl.Terrain}). */
    public static final int COMPACT_VERTEX_SIZE = 20;
    /** Added to a topology for the pipeline: the compact terrain format and its vertex shader. */
    private static final int COMPACT = 8;
    // Topologies, as the OpenGL layer asks for them. Quads are triangles with the quad index buffer.
    public static final int POINTS = 0;
    public static final int LINES = 1;
    public static final int LINE_STRIP = 2;
    public static final int TRIANGLES = 3;
    public static final int TRIANGLE_STRIP = 4;

    /** Frames in flight at most; CPU Render-Ahead picks how many of them are used. */
    static final int FRAMES = 3;
    private static final int COLOR_FORMAT = VK_FORMAT_R8G8B8A8_UNORM;
    private static final int QUAD_VERTICES = 1 << 20;
    private static final int UNIFORM_BLOCK = 1 << 20;
    /** Draws' own data and indirect commands are taken from the stream this many draws at a time. */
    private static final int DRAWS_PER_BLOCK = 4096;
    private static final int DRAW_INDEXED_COMMAND = 20;
    private static final int DRAW_COMMAND = 16;
    private static final int TEXTURE_SETS_PER_POOL = 1024;
    private static final int ERROR_OUT_OF_POOL_MEMORY = -1000069000;
    private static final int ERROR_FRAGMENTED_POOL = -12;

    public final Device gpu;
    /** The shader pack the world is drawn with, or null. */
    private PackDraws pack;
    private final long window;
    private final State state;
    private final Swapchain swapchain;
    final ImageMemory imageMemory;
    private final Arena arena;
    /** Display lists' vertices in the compact terrain format: an arena of their own, as their stride differs. */
    private final Arena compactArena;

    private Image color;
    private Image depth;
    /** With MSAA, the multisampled colour image the game draws into; each render pass ends resolving it into {@link #color}. */
    private Image msColor;
    /** The attachments' samples a pixel (Antialiasing MSAA, a {@code VK_SAMPLE_COUNT_*} bit), and whether FXAA runs. */
    private int samples;
    private boolean fxaaOn;
    private final Fxaa fxaa;
    private long renderPass;
    private long framebuffer;
    /**
     * The render pass of the game's framebuffer objects ({@link Target}): single-sampled, the colour attachment a
     * texture's level that is sampled before and after it ({@code SHADER_READ_ONLY_OPTIMAL} on both sides).
     */
    private long targetPass;
    /** The frame whose draws are logged ({@code -Dichor.debug.traceFrame}, or the debug command {@code trace}). */
    private long traceFrame = Config.TRACE_FRAME;
    /** The framebuffer object the game draws into, or null for the window's framebuffer. */
    private Target target;
    private final long uniformLayout;
    private final long textureLayout;
    /** Set 3: a GLSL program's loose uniforms, binding 0 the vertex stage's, 1 the fragment stage's (Programs). */
    private final long programLayout;
    private final long pipelineLayout;
    private final long vertexShader;
    private final long terrainShader;
    private final long fragmentShader;
    private final LongMap pipelines = new LongMap();
    private final LongMap samplers = new LongMap();
    private final List<Long> texturePools = new ArrayList<>();
    private final List<Long> uniformPools = new ArrayList<>();
    private int uniformSetsLeft;
    private final GpuBuffer quadIndices;
    private final Image white;
    private final long whiteSampler;
    private final long whiteSet;
    private final boolean blitToSwapchain;

    private final Frame[] frames = new Frame[FRAMES];
    private Frame frame;
    private int slot;
    /** The frame slots in use (CPU Render-Ahead): the CPU records one while the GPU may still run the others. */
    private int framesInFlight = 2;
    private long frameNumber;
    /** Whether {@link #present} ran since the game's last display update ({@link #displayUpdated}). */
    private boolean presented;
    private boolean inPass;
    private long[] renderDone = new long[0];
    private boolean swapchainStale = true;
    private int swapInterval = 1;
    /** Counts changes of the video settings that change samplers; see {@link #textureSet}. */
    private static int samplerSettings;
    /** For the statistics: when the last frame ended, the longest frame and the frames over 20 ms since the last report. */
    private long lastFrameEnd;
    private long longestFrame;
    private int slowFrames;

    // What the command buffer has bound, so draws only send what changed.
    private long boundPipeline;
    private long boundUniformSet;
    private int boundUniformOffset = -1;
    private final long[] boundTextureSet = new long[2];
    private boolean quadIndicesBound;
    private int pipelineTopology = -1;
    private long pipelineKey;
    /** The pipeline for {@link #pipelineKey}, or 0 before the first draw. */
    private long currentPipeline;
    private final float[] lastProjection = new float[16];
    private final VkViewport.Buffer viewport = VkViewport.calloc(1);
    private final VkRect2D.Buffer scissor = VkRect2D.calloc(1);
    // Views of the two structs, made once: get(0), offset() and extent() make a new object each call.
    private final VkViewport viewport0 = viewport.get(0);
    private final VkOffset2D scissorOffset = scissor.get(0).offset();
    private final VkExtent2D scissorExtent = scissor.get(0).extent();
    /** {@link #framebufferSize}'s answer and GLFW's out arrays. */
    private final int[] framebufferSize = new int[2];
    private final int[] framebufferWidth = new int[1];
    private final int[] framebufferHeight = new int[1];
    /** vkCmdBindVertexBuffers' arguments, in native memory: LWJGL's long[] overloads pin Java arrays on each call. */
    private final LongBuffer bindBuffer = MemoryUtil.memAllocLong(1);
    private final LongBuffer bindOffset = MemoryUtil.memAllocLong(1);
    /** vkCmdBindDescriptorSets' arguments, in native memory for the same reason. */
    private final LongBuffer bindSet = MemoryUtil.memAllocLong(1);
    private final IntBuffer bindDynamicOffset = MemoryUtil.memAllocInt(1);
    private final IntBuffer programOffsets = MemoryUtil.memAllocInt(2);
    /** The uniform block as the state has it now, and as the bound one has it ({@link Uniforms#SIZE} bytes each). */
    private final long uniformScratch = MemoryUtil.nmemCalloc(1, Uniforms.SIZE);
    private final long uniformBound = MemoryUtil.nmemCalloc(1, Uniforms.SIZE);
    private long boundVertexBuffer;
    private long boundVertexOffset;
    // The block of draw data bound as instance attributes, and the next draw's place in it.
    private long drawDataAddress;
    private int drawDataUsed = DRAWS_PER_BLOCK;
    /** The block of draw data at {@link #drawDataAddress}, and whether it's what vertex binding 1 reads now. */
    private long drawDataBuffer;
    private long drawDataOffset;
    private boolean drawDataBound;

    /** Chunk sections drawn by the GPU's reckoning, or null where it can't (no compute or multi-draw). */
    private final SectionDraws sections;
    /** The open run of section jobs ({@link #drawSectionOnGpu}): its first job, how many, and what they share. */
    private int sectionFirst;
    private int sectionJobs;
    private int sectionBatch;
    private long sectionBuffer;
    private int sectionFlags;
    private final float[] sectionColor = new float[4];
    private float sectionS;
    private float sectionT;
    /** Sections drawn this frame by the GPU's reckoning. */
    private int gpuSectionDraws;
    /**
     * For the statistics, where the GPU has timestamps: per frame slot, when the sections' compute work started, and when
     * the frame's commands started and ended on the GPU; and the sums of the frames read back since the last report.
     */
    private final long queryPool;
    private final boolean[] timed = new boolean[FRAMES];
    private final boolean[] computeTimed = new boolean[FRAMES];
    private double gpuFrameNanos;
    private double gpuComputeNanos;
    private int gpuTimedFrames;
    private int gpuComputeFrames;
    // Indirect commands: the block they are written to, and the batch of like draws not yet recorded.
    private long indirectBuffer;
    private long indirectOffset;
    private long indirectAddress;
    private int indirectUsed = DRAWS_PER_BLOCK * DRAW_INDEXED_COMMAND;
    private int batchStart;
    private int batchCount;
    /**
     * The last draw's indirect command while it can take more vertices ({@link #merge}), else 0; its vertex or index
     * count, the buffer and offset its vertices end at, and what it was drawn with.
     */
    private long mergeCommand;
    private int mergeCount;
    private long mergeBuffer;
    private long mergeEnd;
    private int mergeTopology;
    private boolean mergeQuads;
    private int mergeAttributes;
    private final float[] mergeModelview = new float[16];
    private final float[] mergeColor = new float[4];
    private float mergeTexCoordS;
    private float mergeTexCoordT;
    /** Draws this frame that were merged into the one before ({@link #merge}). */
    private int merged;
    /** Vertices of chunk sections face culling left out of this frame's draws ({@link #drawCompactFaces}). */
    private long culledVertices;
    /** Display lists drawn this frame as chunk sections, without running their commands ({@code Geometry}). */
    public int sectionDraws;
    private boolean batchIndexed;
    // The last staging allocation, for copyStaged.
    private long stagedBuffer;
    private long stagedOffset;

    // Statistics, for -Dichor.debug.statsEvery.
    private int draws;
    /** Draw commands recorded: fewer than draws when they're batched. */
    private int drawCalls;
    private int uploads;
    private int passes;
    // What ended batches of draws, for the statistics: a new pipeline, dynamic state (viewport, scissor, depth bias,
    // line width), uniform block, texture, vertex or index buffer, a switch between indexed and plain draws, or
    // anything else (a clear, a copy, the end of the pass, a full block of draw data).
    private static final int BREAK_PIPELINE = 0, BREAK_DYNAMIC = 1, BREAK_UNIFORMS = 2, BREAK_TEXTURES = 3,
            BREAK_VERTICES = 4, BREAK_KIND = 5, BREAK_OTHER = 6;
    private final int[] breaks = new int[7];
    /** For -Dichor.debug.statsEvery: nanoseconds since the last stats line waiting for a frame slot, acquiring, presenting, and in all. */
    private long waitNanos;
    private long acquireNanos;
    private long presentNanos;
    private long statsStart;

    /** One frame in flight's command buffer, synchronization and scratch memory. */
    private final class Frame {
        final VkCommandBuffer commands;
        final long fence;
        final long acquired;
        final Stream stream;
        final List<UniformBlock> uniformBlocks = new ArrayList<>();
        int uniformBlock;
        long uniformOffset = UNIFORM_BLOCK;
        final List<Runnable> deletions = new ArrayList<>();

        Frame(MemoryStack stack) {
            VkCommandBufferAllocateInfo allocate = VkCommandBufferAllocateInfo.calloc(stack).sType$Default()
                    .commandPool(gpu.commandPool).level(VK_COMMAND_BUFFER_LEVEL_PRIMARY).commandBufferCount(1);
            PointerBuffer handle = stack.mallocPointer(1);
            Device.check(vkAllocateCommandBuffers(gpu.device, allocate, handle), "vkAllocateCommandBuffers");
            commands = new VkCommandBuffer(handle.get(0), gpu.device);
            LongBuffer created = stack.mallocLong(1);
            VkFenceCreateInfo fenceInfo = VkFenceCreateInfo.calloc(stack).sType$Default().flags(VK_FENCE_CREATE_SIGNALED_BIT);
            Device.check(vkCreateFence(gpu.device, fenceInfo, null, created), "vkCreateFence");
            fence = created.get(0);
            acquired = semaphore(stack);
            stream = new Stream(gpu);
        }
    }

    /** A host-visible buffer of uniform blocks and the dynamic-offset descriptor set that reads it. */
    private record UniformBlock(GpuBuffer buffer, long set, long programSet) {
    }

    public Renderer(long window, State state) {
        this.window = window;
        this.state = state;
        gpu = new Device(window);
        swapchain = new Swapchain(gpu, window);
        imageMemory = new ImageMemory(gpu);
        arena = new Arena(gpu, this::moveBuffer);
        compactArena = new Arena(gpu, this::moveBuffer);
        samples = sampleCount(Options.ANTIALIASING.get());
        fxaaOn = Options.ANTIALIASING.get() == Options.Antialiasing.FXAA;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            renderPass = createRenderPass(stack);
            targetPass = createTargetPass(stack);
            uniformLayout = setLayout(stack, VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT);
            // Mods' GLSL programs may sample in the vertex stage too.
            textureLayout = setLayout(stack, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT);
            programLayout = programLayout(stack);
            // Four sets: the most Vulkan promises to bind at once.
            VkPipelineLayoutCreateInfo layoutInfo = VkPipelineLayoutCreateInfo.calloc(stack).sType$Default()
                    .pSetLayouts(stack.longs(uniformLayout, textureLayout, textureLayout, programLayout));
            LongBuffer created = stack.mallocLong(1);
            Device.check(vkCreatePipelineLayout(gpu.device, layoutInfo, null, created), "vkCreatePipelineLayout");
            pipelineLayout = created.get(0);
            vertexShader = shader(stack, "fixed.vert");
            terrainShader = shader(stack, "terrain.vert");
            fragmentShader = shader(stack, "fixed.frag");
            long fxaaVertex = shader(stack, "fxaa.vert");
            long fxaaFragment = shader(stack, "fxaa.frag");
            fxaa = new Fxaa(gpu, textureLayout, fxaaVertex, fxaaFragment, COLOR_FORMAT);
            vkDestroyShaderModule(gpu.device, fxaaVertex, null);
            vkDestroyShaderModule(gpu.device, fxaaFragment, null);
            for (int i = 0; i < FRAMES; i++) {
                frames[i] = new Frame(stack);
            }
            if (Config.STATS_EVERY > 0 && gpu.timestampPeriod > 0) {
                VkQueryPoolCreateInfo queries = VkQueryPoolCreateInfo.calloc(stack).sType$Default()
                        .queryType(VK_QUERY_TYPE_TIMESTAMP).queryCount(3 * FRAMES);
                Device.check(vkCreateQueryPool(gpu.device, queries, null, created), "vkCreateQueryPool");
                queryPool = created.get(0);
            } else {
                queryPool = VK_NULL_HANDLE;
            }
            if (gpu.multiDraw && gpu.compute && !Config.CPU_SECTIONS) {
                long computeShader = shader(stack, "sections.comp");
                sections = new SectionDraws(gpu, computeShader, deletion -> frame.deletions.add(deletion));
                vkDestroyShaderModule(gpu.device, computeShader, null);
            } else {
                sections = null;
            }
        }
        quadIndices = new GpuBuffer(gpu, QUAD_VERTICES / 4 * 6 * 4L, VK_BUFFER_USAGE_INDEX_BUFFER_BIT, GpuBuffer.Memory.UPLOAD);
        for (int quad = 0; quad < QUAD_VERTICES / 4; quad++) {
            long at = quadIndices.address + quad * 24L;
            int v = quad * 4;
            MemoryUtil.memPutInt(at, v);
            MemoryUtil.memPutInt(at + 4, v + 1);
            MemoryUtil.memPutInt(at + 8, v + 2);
            MemoryUtil.memPutInt(at + 12, v + 2);
            MemoryUtil.memPutInt(at + 16, v + 3);
            MemoryUtil.memPutInt(at + 20, v);
        }
        int swapFeatures = gpu.formatFeatures(VK_FORMAT_B8G8R8A8_UNORM, false);
        blitToSwapchain = (swapFeatures & VK_FORMAT_FEATURE_BLIT_DST_BIT) != 0;

        slot = 0;
        framesInFlight = Math.clamp(Options.RENDER_AHEAD.get(), 1, FRAMES);
        statsStart = System.nanoTime();
        beginFrame();
        int[] size = framebufferSize();
        createAttachments(Math.max(1, size[0]), Math.max(1, size[1]));
        white = createTexture(1, 1, 1, 1f);
        whiteSampler = sampler(GL_NEAREST, GL_NEAREST, GL_REPEAT, GL_REPEAT, 0f, 0f, 0f, 1f);
        whiteSet = allocateTextureSet(white, whiteSampler)[0];
    }

    // ------------------------------------------------------------------------------------------------ setup

    /** The sample count for an Antialiasing setting: its own, or the most the graphics card has below it. */
    private int sampleCount(Options.Antialiasing antialiasing) {
        for (int count = antialiasing.samples; count > 1; count >>= 1) {
            if ((gpu.sampleCounts & count) != 0) {
                return count;
            }
        }
        return VK_SAMPLE_COUNT_1_BIT;
    }

    /**
     * The game's render pass: its colour and depth attachments kept from pass to pass (OpenGL's framebuffer keeps
     * them; the frame's pass is broken for uploads and copies). With MSAA both are multisampled and each pass ends
     * resolving the colour into {@link #color}, which the copies, reads and the swapchain take.
     */
    private long createRenderPass(MemoryStack stack) {
        boolean multisampled = samples != VK_SAMPLE_COUNT_1_BIT;
        VkAttachmentDescription.Buffer attachments = VkAttachmentDescription.calloc(multisampled ? 3 : 2, stack);
        attachments.get(0).format(COLOR_FORMAT).samples(samples)
                .loadOp(VK_ATTACHMENT_LOAD_OP_LOAD).storeOp(VK_ATTACHMENT_STORE_OP_STORE)
                .stencilLoadOp(VK_ATTACHMENT_LOAD_OP_DONT_CARE).stencilStoreOp(VK_ATTACHMENT_STORE_OP_DONT_CARE)
                .initialLayout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL).finalLayout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
        attachments.get(1).format(gpu.depthFormat).samples(samples)
                .loadOp(VK_ATTACHMENT_LOAD_OP_LOAD).storeOp(VK_ATTACHMENT_STORE_OP_STORE)
                .stencilLoadOp(VK_ATTACHMENT_LOAD_OP_LOAD).stencilStoreOp(VK_ATTACHMENT_STORE_OP_STORE)
                .initialLayout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL).finalLayout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
        VkAttachmentReference.Buffer colorRef = VkAttachmentReference.calloc(1, stack);
        colorRef.get(0).attachment(0).layout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
        VkAttachmentReference depthRef = VkAttachmentReference.calloc(stack).attachment(1).layout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
        VkSubpassDescription.Buffer subpass = VkSubpassDescription.calloc(1, stack);
        subpass.get(0).pipelineBindPoint(VK_PIPELINE_BIND_POINT_GRAPHICS).colorAttachmentCount(1)
                .pColorAttachments(colorRef).pDepthStencilAttachment(depthRef);
        if (multisampled) {
            // Wholly written by the resolve, so its old contents needn't be loaded.
            attachments.get(2).format(COLOR_FORMAT).samples(VK_SAMPLE_COUNT_1_BIT)
                    .loadOp(VK_ATTACHMENT_LOAD_OP_DONT_CARE).storeOp(VK_ATTACHMENT_STORE_OP_STORE)
                    .stencilLoadOp(VK_ATTACHMENT_LOAD_OP_DONT_CARE).stencilStoreOp(VK_ATTACHMENT_STORE_OP_DONT_CARE)
                    .initialLayout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL).finalLayout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
            VkAttachmentReference.Buffer resolveRef = VkAttachmentReference.calloc(1, stack);
            resolveRef.get(0).attachment(2).layout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
            subpass.get(0).pResolveAttachments(resolveRef);
        }
        int attachmentStages = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT
                | VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT;
        int attachmentAccess = VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT
                | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT;
        VkSubpassDependency.Buffer dependencies = VkSubpassDependency.calloc(2, stack);
        // Earlier passes, copies and uploads, before this one draws.
        dependencies.get(0).srcSubpass(VK_SUBPASS_EXTERNAL).dstSubpass(0)
                .srcStageMask(attachmentStages | VK_PIPELINE_STAGE_TRANSFER_BIT)
                .dstStageMask(attachmentStages | VK_PIPELINE_STAGE_VERTEX_INPUT_BIT | VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT)
                .srcAccessMask(attachmentAccess | VK_ACCESS_TRANSFER_WRITE_BIT)
                .dstAccessMask(attachmentAccess | VK_ACCESS_SHADER_READ_BIT);
        // This pass's drawing, before what follows reads or overwrites the attachments.
        dependencies.get(1).srcSubpass(0).dstSubpass(VK_SUBPASS_EXTERNAL)
                .srcStageMask(attachmentStages)
                .dstStageMask(attachmentStages | VK_PIPELINE_STAGE_TRANSFER_BIT)
                .srcAccessMask(VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT)
                .dstAccessMask(attachmentAccess | VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT);
        VkRenderPassCreateInfo info = VkRenderPassCreateInfo.calloc(stack).sType$Default()
                .pAttachments(attachments).pSubpasses(subpass).pDependencies(dependencies);
        LongBuffer created = stack.mallocLong(1);
        Device.check(vkCreateRenderPass(gpu.device, info, null, created), "vkCreateRenderPass");
        return created.get(0);
    }

    /**
     * The render pass of the game's framebuffer objects: a texture level (or colour renderbuffer) and a depth image,
     * one sample a pixel. Its attachments are those of the window's pass without MSAA, so a pipeline made for one is
     * compatible with the other; with MSAA the targets' pipelines are made for this pass ({@link #pipelineKey}).
     */
    private long createTargetPass(MemoryStack stack) {
        VkAttachmentDescription.Buffer attachments = VkAttachmentDescription.calloc(2, stack);
        attachments.get(0).format(COLOR_FORMAT).samples(VK_SAMPLE_COUNT_1_BIT)
                .loadOp(VK_ATTACHMENT_LOAD_OP_LOAD).storeOp(VK_ATTACHMENT_STORE_OP_STORE)
                .stencilLoadOp(VK_ATTACHMENT_LOAD_OP_DONT_CARE).stencilStoreOp(VK_ATTACHMENT_STORE_OP_DONT_CARE)
                .initialLayout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL).finalLayout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
        attachments.get(1).format(gpu.depthFormat).samples(VK_SAMPLE_COUNT_1_BIT)
                .loadOp(VK_ATTACHMENT_LOAD_OP_LOAD).storeOp(VK_ATTACHMENT_STORE_OP_STORE)
                .stencilLoadOp(VK_ATTACHMENT_LOAD_OP_LOAD).stencilStoreOp(VK_ATTACHMENT_STORE_OP_STORE)
                .initialLayout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL).finalLayout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
        VkAttachmentReference.Buffer colorRef = VkAttachmentReference.calloc(1, stack);
        colorRef.get(0).attachment(0).layout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
        VkAttachmentReference depthRef = VkAttachmentReference.calloc(stack).attachment(1).layout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
        VkSubpassDescription.Buffer subpass = VkSubpassDescription.calloc(1, stack);
        subpass.get(0).pipelineBindPoint(VK_PIPELINE_BIND_POINT_GRAPHICS).colorAttachmentCount(1)
                .pColorAttachments(colorRef).pDepthStencilAttachment(depthRef);
        int attachmentStages = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT
                | VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT;
        int attachmentAccess = VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT
                | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT;
        int shaderStages = VK_PIPELINE_STAGE_VERTEX_SHADER_BIT | VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT;
        VkSubpassDependency.Buffer dependencies = VkSubpassDependency.calloc(2, stack);
        // Earlier passes (which may have sampled the texture), copies and uploads, before this one draws into it.
        dependencies.get(0).srcSubpass(VK_SUBPASS_EXTERNAL).dstSubpass(0)
                .srcStageMask(attachmentStages | shaderStages | VK_PIPELINE_STAGE_TRANSFER_BIT)
                .dstStageMask(attachmentStages | VK_PIPELINE_STAGE_VERTEX_INPUT_BIT | shaderStages)
                .srcAccessMask(VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT | VK_ACCESS_TRANSFER_WRITE_BIT)
                .dstAccessMask(attachmentAccess | VK_ACCESS_SHADER_READ_BIT);
        // This pass's drawing, before the texture is sampled, copied or read back.
        dependencies.get(1).srcSubpass(0).dstSubpass(VK_SUBPASS_EXTERNAL)
                .srcStageMask(attachmentStages)
                .dstStageMask(attachmentStages | shaderStages | VK_PIPELINE_STAGE_TRANSFER_BIT)
                .srcAccessMask(VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT)
                .dstAccessMask(attachmentAccess | VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT);
        VkRenderPassCreateInfo info = VkRenderPassCreateInfo.calloc(stack).sType$Default()
                .pAttachments(attachments).pSubpasses(subpass).pDependencies(dependencies);
        LongBuffer created = stack.mallocLong(1);
        Device.check(vkCreateRenderPass(gpu.device, info, null, created), "vkCreateRenderPass");
        return created.get(0);
    }

    private long setLayout(MemoryStack stack, int type, int stages) {
        VkDescriptorSetLayoutBinding.Buffer binding = VkDescriptorSetLayoutBinding.calloc(1, stack);
        binding.get(0).binding(0).descriptorType(type).descriptorCount(1).stageFlags(stages);
        VkDescriptorSetLayoutCreateInfo info = VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default().pBindings(binding);
        LongBuffer created = stack.mallocLong(1);
        Device.check(vkCreateDescriptorSetLayout(gpu.device, info, null, created), "vkCreateDescriptorSetLayout");
        return created.get(0);
    }

    private long programLayout(MemoryStack stack) {
        VkDescriptorSetLayoutBinding.Buffer bindings = VkDescriptorSetLayoutBinding.calloc(2, stack);
        for (int stage = 0; stage < 2; stage++) {
            bindings.get(stage).binding(stage).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC).descriptorCount(1)
                    .stageFlags(stage == 0 ? VK_SHADER_STAGE_VERTEX_BIT : VK_SHADER_STAGE_FRAGMENT_BIT);
        }
        VkDescriptorSetLayoutCreateInfo info = VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default().pBindings(bindings);
        LongBuffer created = stack.mallocLong(1);
        Device.check(vkCreateDescriptorSetLayout(gpu.device, info, null, created), "vkCreateDescriptorSetLayout");
        return created.get(0);
    }

    long shaderModule(MemoryStack stack, byte[] code) {
        ByteBuffer buffer = MemoryUtil.memAlloc(code.length);
        try {
            buffer.put(code).flip();
            VkShaderModuleCreateInfo info = VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(buffer);
            LongBuffer created = stack.mallocLong(1);
            Device.check(vkCreateShaderModule(gpu.device, info, null, created), "vkCreateShaderModule");
            return created.get(0);
        } finally {
            MemoryUtil.memFree(buffer);
        }
    }

    private long shader(MemoryStack stack, String name) {
        byte[] code;
        try (InputStream in = Renderer.class.getResourceAsStream("/dev/lich/ichor/shaders/" + name + ".spv")) {
            if (in == null) {
                throw new IllegalStateException("The mod jar has no shader " + name);
            }
            code = in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("Can't read shader " + name, e);
        }
        return shaderModule(stack, code);
    }

    private long semaphore(MemoryStack stack) {
        VkSemaphoreCreateInfo info = VkSemaphoreCreateInfo.calloc(stack).sType$Default();
        LongBuffer created = stack.mallocLong(1);
        Device.check(vkCreateSemaphore(gpu.device, info, null, created), "vkCreateSemaphore");
        return created.get(0);
    }

    /**
     * The color and depth images the game draws into (with MSAA multisampled ones too), and their framebuffer, cleared,
     * at the window's size; FXAA's image.
     */
    private void createAttachments(int width, int height) {
        color = new Image(gpu, imageMemory, width, height, 1, COLOR_FORMAT,
                VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT
                        | VK_IMAGE_USAGE_SAMPLED_BIT, VK_IMAGE_ASPECT_COLOR_BIT);
        msColor = samples == VK_SAMPLE_COUNT_1_BIT ? null : new Image(gpu, imageMemory, width, height, 1, COLOR_FORMAT,
                VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT, VK_IMAGE_ASPECT_COLOR_BIT, samples);
        int depthAspect = VK_IMAGE_ASPECT_DEPTH_BIT | (gpu.depthHasStencil ? VK_IMAGE_ASPECT_STENCIL_BIT : 0);
        depth = new Image(gpu, imageMemory, width, height, 1, gpu.depthFormat,
                VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT, depthAspect, samples);
        if (fxaaOn) {
            fxaa.attach(imageMemory, color);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkFramebufferCreateInfo info = VkFramebufferCreateInfo.calloc(stack).sType$Default().renderPass(renderPass)
                    .pAttachments(msColor != null ? stack.longs(msColor.view, depth.view, color.view) : stack.longs(color.view, depth.view))
                    .width(width).height(height).layers(1);
            LongBuffer created = stack.mallocLong(1);
            Device.check(vkCreateFramebuffer(gpu.device, info, null, created), "vkCreateFramebuffer");
            framebuffer = created.get(0);

            VkCommandBuffer cmd = frame.commands;
            barrier(stack, color.handle, VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, 0, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT);
            barrier(stack, depth.handle, depthAspect, 0, 1, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, 0, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT);
            VkImageSubresourceRange.Buffer colorRange = VkImageSubresourceRange.calloc(1, stack);
            colorRange.get(0).aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1);
            VkClearColorValue black = VkClearColorValue.calloc(stack).float32(0, 0f).float32(1, 0f).float32(2, 0f).float32(3, 1f);
            vkCmdClearColorImage(cmd, color.handle, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, black, colorRange);
            if (msColor != null) {
                barrier(stack, msColor.handle, VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                        VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, 0, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT);
                vkCmdClearColorImage(cmd, msColor.handle, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, black, colorRange);
                barrier(stack, msColor.handle, VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                        VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT,
                        VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT);
            }
            VkImageSubresourceRange.Buffer depthRange = VkImageSubresourceRange.calloc(1, stack);
            depthRange.get(0).aspectMask(depthAspect).levelCount(1).layerCount(1);
            vkCmdClearDepthStencilImage(cmd, depth.handle, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    VkClearDepthStencilValue.calloc(stack).depth(1f).stencil(0), depthRange);
            barrier(stack, color.handle, VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT,
                    VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT);
            barrier(stack, depth.handle, depthAspect, 0, 1, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL,
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT,
                    VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT | VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT,
                    VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT);
        }
        state.viewportDirty = true;
        state.scissorDirty = true;
    }

    private void destroyAttachments() {
        vkDestroyFramebuffer(gpu.device, framebuffer, null);
        fxaa.detach();
        color.destroy(gpu);
        depth.destroy(gpu);
        if (msColor != null) {
            msColor.destroy(gpu);
            msColor = null;
        }
    }

    // ------------------------------------------------------------------------------------------------ frames

    private void beginFrame() {
        frame = frames[slot];
        long waitStart = System.nanoTime();
        vkWaitForFences(gpu.device, frame.fence, true, -1L);
        waitNanos += System.nanoTime() - waitStart;
        vkResetFences(gpu.device, frame.fence);
        for (Runnable deletion : frame.deletions) {
            deletion.run();
        }
        frame.deletions.clear();
        frame.stream.reset();
        frame.uniformBlock = 0;
        frame.uniformOffset = frame.uniformBlocks.isEmpty() ? UNIFORM_BLOCK : 0;
        if (sections != null) {
            sections.frameStarted(slot);
        }
        readTimestamps();
        beginCommands();
        if (queryPool != VK_NULL_HANDLE) {
            vkCmdResetQueryPool(frame.commands, queryPool, slot * 3 + 1, 2);
            vkCmdWriteTimestamp(frame.commands, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, queryPool, slot * 3 + 1);
        }
    }

    private void beginCommands() {
        vkResetCommandBuffer(frame.commands, 0);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkCommandBufferBeginInfo begin = VkCommandBufferBeginInfo.calloc(stack).sType$Default()
                    .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT);
            Device.check(vkBeginCommandBuffer(frame.commands, begin), "vkBeginCommandBuffer");
        }
        if (sections != null) {
            SectionDraws.barrier(frame.commands);
        }
        boundPipeline = 0;
        boundUniformSet = 0;
        boundUniformOffset = -1;
        boundTextureSet[0] = boundTextureSet[1] = 0;
        boundProgram = null;
        if (pack != null) {
            pack.commandsBegun();
        }
        quadIndicesBound = false;
        boundVertexBuffer = 0;
        drawDataUsed = DRAWS_PER_BLOCK;
        drawDataBound = false;
        indirectUsed = DRAWS_PER_BLOCK * DRAW_INDEXED_COMMAND;
        batchCount = 0;
        state.viewportDirty = state.scissorDirty = state.depthBiasDirty = state.lineWidthDirty = true;
    }

    private void beginPass() {
        if (packing()) {
            if (pack.choose(state)) {
                currentPipeline = 0;
                if (inPass && !pack.inPass()) {
                    endPass();
                }
            }
            if (!inPass && !pack.current.window) {
                try (MemoryStack stack = MemoryStack.stackPush()) {
                    VkRenderPassBeginInfo begin = VkRenderPassBeginInfo.calloc(stack).sType$Default();
                    pack.beginPass(stack, begin);
                    vkCmdBeginRenderPass(frame.commands, begin, VK_SUBPASS_CONTENTS_INLINE);
                }
                inPass = true;
                passes++;
            }
        }
        if (inPass) {
            return;
        }
        long pass = renderPass;
        long into = framebuffer;
        int width = color.width;
        int height = color.height;
        if (target != null) {
            prepareTarget(target);
            pass = targetPass;
            into = target.framebuffer;
            width = target.width;
            height = target.height;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkRenderPassBeginInfo begin = VkRenderPassBeginInfo.calloc(stack).sType$Default()
                    .renderPass(pass).framebuffer(into);
            begin.renderArea().extent().set(width, height);
            vkCmdBeginRenderPass(frame.commands, begin, VK_SUBPASS_CONTENTS_INLINE);
        }
        inPass = true;
        passes++;
    }

    void endPass() {
        flushDraws();
        if (inPass) {
            vkCmdEndRenderPass(frame.commands);
            inPass = false;
        }
    }

    /** Submits what's recorded so far and waits for it: for reading pixels back. Recording then goes on. */
    private void finishAndWait() {
        endPass();
        Device.check(vkEndCommandBuffer(frame.commands), "vkEndCommandBuffer");
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkSubmitInfo submit = VkSubmitInfo.calloc(stack).sType$Default().pCommandBuffers(commandBuffers(stack));
            Device.check(vkQueueSubmit(gpu.queue, submit, frame.fence), "vkQueueSubmit");
        }
        vkWaitForFences(gpu.device, frame.fence, true, -1L);
        vkResetFences(gpu.device, frame.fence);
        beginCommands();
    }

    /**
     * After the game's display update: ends the frame if it wasn't swapped (the window is minimized, and the game's
     * {@code Display.update} swaps only when it isn't), as {@link #present} does with nothing to show it on.
     */
    public void displayUpdated() {
        if (!presented) {
            present();
        }
        presented = false;
    }

    /**
     * The end of a pass of the game's loop that drew nothing ({@code patch.FrameLimit}): what was recorded (the
     * ticks' texture uploads) is submitted and the next frame started, but nothing is shown: the swapchain keeps
     * showing the last frame drawn.
     */
    public void frameSkipped() {
        endFrame(false);
        presented = false;
    }

    /** The end of the game's frame: show it, and start the next one. */
    public void present() {
        endFrame(true);
    }

    private void endFrame(boolean show) {
        presented = true;
        endPass();
        int[] size = framebufferSize();
        boolean minimized = !show || size[0] <= 0 || size[1] <= 0;
        int image = -1;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            if (!minimized) {
                if (swapchainStale || !swapchain.isUsable()) {
                    recreateSwapchain();
                }
                if (swapchain.isUsable()) {
                    IntBuffer index = stack.mallocInt(1);
                    long acquireStart = System.nanoTime();
                    int result = vkAcquireNextImageKHR(gpu.device, swapchain.handle, -1L, frame.acquired, VK_NULL_HANDLE, index);
                    acquireNanos += System.nanoTime() - acquireStart;
                    if (result == VK_SUCCESS || result == VK_SUBOPTIMAL_KHR) {
                        image = index.get(0);
                        swapchainStale |= result == VK_SUBOPTIMAL_KHR;
                    } else if (result == VK_ERROR_OUT_OF_DATE_KHR) {
                        swapchainStale = true;
                    } else {
                        Device.check(result, "vkAcquireNextImageKHR");
                    }
                }
            }
            if (image >= 0) {
                copyToSwapchain(stack, swapchain.images[image]);
            }
            if (queryPool != VK_NULL_HANDLE) {
                vkCmdWriteTimestamp(frame.commands, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, queryPool, slot * 3 + 2);
                timed[slot] = true;
            }
            Device.check(vkEndCommandBuffer(frame.commands), "vkEndCommandBuffer");
            VkSubmitInfo submit = VkSubmitInfo.calloc(stack).sType$Default().pCommandBuffers(commandBuffers(stack));
            if (image >= 0) {
                submit.waitSemaphoreCount(1).pWaitSemaphores(stack.longs(frame.acquired))
                        .pWaitDstStageMask(stack.ints(VK_PIPELINE_STAGE_TRANSFER_BIT))
                        .pSignalSemaphores(stack.longs(renderDone[image]));
            }
            long presentStart = System.nanoTime();
            Device.check(vkQueueSubmit(gpu.queue, submit, frame.fence), "vkQueueSubmit");
            if (image >= 0) {
                VkPresentInfoKHR presentInfo = VkPresentInfoKHR.calloc(stack).sType$Default()
                        .pWaitSemaphores(stack.longs(renderDone[image])).swapchainCount(1)
                        .pSwapchains(stack.longs(swapchain.handle)).pImageIndices(stack.ints(image));
                int result = vkQueuePresentKHR(gpu.queue, presentInfo);
                if (result == VK_ERROR_OUT_OF_DATE_KHR || result == VK_SUBOPTIMAL_KHR) {
                    swapchainStale = true;
                } else {
                    Device.check(result, "vkQueuePresentKHR");
                }
            }
            presentNanos += System.nanoTime() - presentStart;
        }
        if (Config.STATS_EVERY > 0) {
            long end = System.nanoTime();
            long frameTime = lastFrameEnd == 0 ? 0 : end - lastFrameEnd;
            lastFrameEnd = end;
            longestFrame = Math.max(longestFrame, frameTime);
            if (frameTime > 20_000_000) {
                slowFrames++;
            }
        }
        if (Config.STATS_EVERY > 0 && frameNumber % Config.STATS_EVERY == 0) {
            long now = System.nanoTime();
            double frames = frameNumber == 0 ? 1 : Config.STATS_EVERY;
            double total = (now - statsStart) / frames / 1e6;
            double waits = (waitNanos + acquireNanos + presentNanos) / frames / 1e6;
            LOG.info("Ichor frame {}: {} draws ({} merged) in {} calls (batches ended by pipeline {}, dynamic state {}, uniforms {}, "
                            + "textures {}, buffers {}, draw kind {}, other {}), {} section lists drawn directly ({} by the GPU's reckoning), {} chunk vertices face-culled, {} render passes, {} uploads, {} pipelines, {} KiB streamed, display lists in {}; "
                            + "per frame {} ms: {} ms on the CPU, waiting {} ms for a frame slot, {} ms to acquire, {} ms to submit and present; "
                            + "slowest frame {} ms, {} over 20 ms; on the GPU {} ms ({} ms of it working out sections)",
                    frameNumber, draws, merged, drawCalls, breaks[BREAK_PIPELINE], breaks[BREAK_DYNAMIC], breaks[BREAK_UNIFORMS],
                    breaks[BREAK_TEXTURES], breaks[BREAK_VERTICES], breaks[BREAK_KIND], breaks[BREAK_OTHER],
                    sectionDraws, gpuSectionDraws, culledVertices, passes, uploads, pipelines.size(), frame.stream.total() >> 10, arena.describe() + ", compact terrain " + compactArena.describe(),
                    ms(total), ms(total - waits), ms(waitNanos / frames / 1e6), ms(acquireNanos / frames / 1e6), ms(presentNanos / frames / 1e6),
                    ms(longestFrame / 1e6), slowFrames,
                    gpuTimedFrames == 0 ? "?" : ms(gpuFrameNanos / gpuTimedFrames / 1e6),
                    gpuComputeFrames == 0 ? "0" : ms(gpuComputeNanos / gpuComputeFrames / 1e6));
            gpuFrameNanos = gpuComputeNanos = 0;
            gpuTimedFrames = gpuComputeFrames = 0;
            waitNanos = acquireNanos = presentNanos = 0;
            longestFrame = 0;
            slowFrames = 0;
            statsStart = now;
        }
        draws = drawCalls = uploads = passes = merged = sectionDraws = gpuSectionDraws = 0;
        culledVertices = 0;
        Arrays.fill(breaks, 0);
        frameNumber++;
        AnimatedSprites.frameEnded();
        int wanted = Math.clamp(Options.RENDER_AHEAD.get(), 1, FRAMES);
        if (wanted != framesInFlight) {
            // Slots left out of the rotation must finish their deletions now: they'd wait for their next turn.
            vkDeviceWaitIdle(gpu.device);
            for (int i = wanted; i < FRAMES; i++) {
                for (Runnable deletion : frames[i].deletions) {
                    deletion.run();
                }
                frames[i].deletions.clear();
            }
            framesInFlight = wanted;
        }
        slot = (slot + 1) % framesInFlight;
        boolean resized = !minimized && (size[0] != color.width || size[1] != color.height);
        Options.Antialiasing antialiasing = Options.ANTIALIASING.get();
        int wantedSamples = sampleCount(antialiasing);
        boolean wantedFxaa = antialiasing == Options.Antialiasing.FXAA;
        boolean antialiasingChanged = wantedSamples != samples || wantedFxaa != fxaaOn;
        int width = resized ? size[0] : color.width;
        int height = resized ? size[1] : color.height;
        if (resized || antialiasingChanged) {
            vkDeviceWaitIdle(gpu.device);
            destroyAttachments();
            swapchainStale |= resized;
        }
        if (wantedSamples != samples) {
            // The pipelines and the render pass are made for a sample count.
            for (long pipeline : pipelines.values()) {
                vkDestroyPipeline(gpu.device, pipeline, null);
            }
            pipelines.clear();
            if (pack != null) {
                pack.windowPassChanged();
            }
            currentPipeline = 0;
            vkDestroyRenderPass(gpu.device, renderPass, null);
            samples = wantedSamples;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                renderPass = createRenderPass(stack);
            }
        }
        fxaaOn = wantedFxaa;
        beginFrame();
        if (resized || antialiasingChanged) {
            createAttachments(width, height);
        }
    }

    private static String ms(double value) {
        return String.format(java.util.Locale.ROOT, "%.3f", value);
    }

    /** The frame (after FXAA's pass, with FXAA) blitted to the swapchain's image. */
    private void copyToSwapchain(MemoryStack stack, long target) {
        VkCommandBuffer cmd = frame.commands;
        Image shown = color;
        if (fxaaOn) {
            runFxaa(stack);
            shown = fxaa.target;
        } else {
            barrier(stack, color.handle, VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT,
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_READ_BIT);
        }
        barrier(stack, target, VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                VK_PIPELINE_STAGE_TRANSFER_BIT, 0, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT);
        if (blitToSwapchain || swapchain.format == COLOR_FORMAT) {
            VkImageBlit.Buffer region = VkImageBlit.calloc(1, stack);
            region.get(0).srcSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
            region.get(0).dstSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
            region.get(0).srcOffsets(1).set(shown.width, shown.height, 1);
            region.get(0).dstOffsets(1).set(swapchain.width, swapchain.height, 1);
            boolean same = shown.width == swapchain.width && shown.height == swapchain.height;
            vkCmdBlitImage(cmd, shown.handle, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, target, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    region, same ? VK_FILTER_NEAREST : VK_FILTER_LINEAR);
        }
        barrier(stack, target, VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
                VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, 0);
        if (fxaaOn) {
            return;
        }
        barrier(stack, color.handle, VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                VK_PIPELINE_STAGE_TRANSFER_BIT, 0,
                VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT);
    }

    /** FXAA's pass over the frame so far, into {@code fxaa.target} (then in {@code TRANSFER_SRC_OPTIMAL}). */
    private void runFxaa(MemoryStack stack) {
        barrier(stack, color.handle, VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT,
                VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK_ACCESS_SHADER_READ_BIT);
        fxaa.record(frame.commands, stack);
        barrier(stack, color.handle, VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, 0,
                VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT);
    }

    private void recreateSwapchain() {
        vkDeviceWaitIdle(gpu.device);
        swapchain.create(swapInterval != 0);
        swapchainStale = false;
        for (long semaphore : renderDone) {
            vkDestroySemaphore(gpu.device, semaphore, null);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            renderDone = new long[swapchain.images.length];
            for (int i = 0; i < renderDone.length; i++) {
                renderDone[i] = semaphore(stack);
            }
        }
        if (swapchain.isUsable() && !blitToSwapchain && swapchain.format != COLOR_FORMAT) {
            throw new IllegalStateException("The window's swapchain format " + swapchain.format + " can't be blitted to");
        }
    }

    /** Makes every texture choose its sampler again (a sampler setting changed). */
    public static void samplerSettingsChanged() {
        samplerSettings++;
    }

    /** Recreates the swapchain before the next frame (its present mode setting changed). */
    public void presentSettingsChanged() {
        swapchainStale = true;
    }

    public void setSwapInterval(int interval) {
        if ((interval != 0) != (swapInterval != 0)) {
            swapchainStale = true;
        }
        swapInterval = interval;
    }

    /** The window's framebuffer size in pixels, in an array of the renderer's that the next call overwrites. */
    public int[] framebufferSize() {
        GLFW.glfwGetFramebufferSize(window, framebufferWidth, framebufferHeight);
        framebufferSize[0] = framebufferWidth[0];
        framebufferSize[1] = framebufferHeight[0];
        return framebufferSize;
    }

    /** The size of the image the game draws into. */
    public int width() {
        return color.width;
    }

    public int height() {
        return color.height;
    }

    /** Whether this frame's draws are logged. */
    public boolean tracing() {
        return frameNumber == traceFrame;
    }

    /** Logs every draw of the next frame (the debug command {@code trace}). */
    public void traceNextFrame() {
        traceFrame = frameNumber + 1;
    }

    /** The size of what the game draws into now: the window's image, or the bound framebuffer object's. */
    public int targetWidth() {
        if (target == null) {
            return packing() && pack.shadowing() ? pack.shadowSize() : color.width;
        }
        target.size();
        return target.width;
    }

    public int targetHeight() {
        if (target == null) {
            return packing() && pack.shadowing() ? pack.shadowSize() : color.height;
        }
        target.size();
        return target.height;
    }

    // ------------------------------------------------------------------------------------------------ framebuffer objects

    /**
     * A framebuffer object of the game's (EXT_framebuffer_object): what the OpenGL layer attached (a texture, whose
     * level 0 is drawn into, or a colour renderbuffer, and a depth renderbuffer), and the Vulkan framebuffer made for
     * them, made again when one of the images changes (a texture defined anew gets a new image). Without a depth
     * renderbuffer it gets a depth image of its own, as the render pass has one.
     */
    public static final class Target {
        public GLTexture colorTexture;
        public Image colorBuffer;
        public Image depthBuffer;
        int width;
        int height;
        private Image builtColor;
        private Image builtDepth;
        private long colorView;
        private long framebuffer;
        private Image ownDepth;
        /**
         * The HUD's image ({@code gl.HudTarget}): colours kept premultiplied by their alpha and the alpha as coverage,
         * so the image can be blended over the frame later ({@link #premultipliedKey}).
         */
        public boolean premultiplied;
        /** A draw into a {@link #premultiplied} target blended with what was under it in a way it can't keep. */
        public boolean mixed;
        /** That draw's blend: source and destination factors and equation, for the log. */
        public int mixedSrc, mixedDst, mixedEquation;

        /** The colour image drawn into, or null when the target has none (it isn't complete, and draws do nothing). */
        public Image color() {
            return colorTexture != null ? colorTexture.image : colorBuffer;
        }

        /** OpenGL's framebuffer size: where all its attachments are. */
        void size() {
            Image c = color();
            if (c == null) {
                width = height = 0;
                return;
            }
            width = c.width;
            height = c.height;
            if (depthBuffer != null) {
                width = Math.min(width, depthBuffer.width);
                height = Math.min(height, depthBuffer.height);
            }
        }
    }

    /** Draws from now on go into the target (null: the window's framebuffer). */
    public void bindTarget(Target next) {
        if (next == target) {
            return;
        }
        endPass();
        target = next;
        state.viewportDirty = true;
        state.scissorDirty = true;
        state.pipelineDirty = true;
    }

    /** The bound target's attachments changed: the next draw begins a pass with the new ones. */
    public void targetChanged(Target changed) {
        if (changed == target) {
            endPass();
            state.viewportDirty = true;
            state.scissorDirty = true;
        }
    }

    /** The target is gone: its framebuffer is destroyed once no frame in flight uses it. */
    public void destroyTarget(Target gone) {
        if (gone == target) {
            bindTarget(null);
        }
        releaseTarget(gone);
    }

    private void releaseTarget(Target t) {
        long framebufferHandle = t.framebuffer;
        long view = t.colorView;
        Image own = t.ownDepth;
        t.framebuffer = 0;
        t.colorView = 0;
        t.ownDepth = null;
        t.builtColor = null;
        t.builtDepth = null;
        if (framebufferHandle != 0 || own != null) {
            frame.deletions.add(() -> {
                if (framebufferHandle != 0) {
                    vkDestroyFramebuffer(gpu.device, framebufferHandle, null);
                }
                if (view != 0) {
                    vkDestroyImageView(gpu.device, view, null);
                }
                if (own != null) {
                    own.destroy(gpu);
                }
            });
        }
    }

    /** Makes the target's Vulkan framebuffer for its images as they are now, if it wasn't made for them. */
    private void prepareTarget(Target t) {
        Image c = t.color();
        t.size();
        if (t.framebuffer != 0 && t.builtColor == c && t.builtDepth == t.depthBuffer
                && (t.depthBuffer != null || t.ownDepth != null && t.ownDepth.width == t.width && t.ownDepth.height == t.height)) {
            return;
        }
        releaseTarget(t);
        Image depthImage = t.depthBuffer;
        if (depthImage == null) {
            t.ownDepth = createDepthBuffer(t.width, t.height);
            depthImage = t.ownDepth;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            LongBuffer created = stack.mallocLong(1);
            VkImageViewCreateInfo viewInfo = VkImageViewCreateInfo.calloc(stack).sType$Default()
                    .image(c.handle).viewType(VK_IMAGE_VIEW_TYPE_2D).format(c.format);
            viewInfo.subresourceRange().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).baseMipLevel(0).levelCount(1).baseArrayLayer(0).layerCount(1);
            Device.check(vkCreateImageView(gpu.device, viewInfo, null, created), "vkCreateImageView");
            t.colorView = created.get(0);
            VkFramebufferCreateInfo info = VkFramebufferCreateInfo.calloc(stack).sType$Default().renderPass(targetPass)
                    .pAttachments(stack.longs(t.colorView, depthImage.view)).width(t.width).height(t.height).layers(1);
            Device.check(vkCreateFramebuffer(gpu.device, info, null, created), "vkCreateFramebuffer");
            t.framebuffer = created.get(0);
        }
        t.builtColor = c;
        t.builtDepth = t.depthBuffer;
    }

    /** A depth renderbuffer, cleared to the far plane; it stays in {@code DEPTH_STENCIL_ATTACHMENT_OPTIMAL}. */
    public Image createDepthBuffer(int width, int height) {
        endPass();
        int aspect = VK_IMAGE_ASPECT_DEPTH_BIT | (gpu.depthHasStencil ? VK_IMAGE_ASPECT_STENCIL_BIT : 0);
        Image image = new Image(gpu, imageMemory, Math.max(1, width), Math.max(1, height), 1, gpu.depthFormat,
                VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT, aspect);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            barrier(stack, image.handle, aspect, 0, 1, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, 0, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT);
            VkImageSubresourceRange.Buffer range = VkImageSubresourceRange.calloc(1, stack);
            range.get(0).aspectMask(aspect).levelCount(1).layerCount(1);
            vkCmdClearDepthStencilImage(frame.commands, image.handle, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    VkClearDepthStencilValue.calloc(stack).depth(1f).stencil(0), range);
            barrier(stack, image.handle, aspect, 0, 1, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL,
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT,
                    VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT | VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT,
                    VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT);
        }
        return image;
    }

    /**
     * Where copies and reads of "the framebuffer" come from: the window's image (in {@code COLOR_ATTACHMENT_OPTIMAL})
     * or the bound target's colour image (a texture, in {@code SHADER_READ_ONLY_OPTIMAL}).
     */
    private Image readSource() {
        return target == null ? color : target.color();
    }

    private int readSourceLayout() {
        return target == null ? VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL : VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    }

    // ------------------------------------------------------------------------------------------------ drawing

    /** Draws {@code vertices} vertices in the renderer's vertex format from CPU memory. */
    public void draw(long vertexData, int vertices, int topology, boolean quads, int attributes) {
        if (vertices <= 0 || !drawable()) {
            return;
        }
        long bytes = (long) vertices * VERTEX_SIZE;
        Stream stream = frame.stream;
        stream.allocate(bytes, VERTEX_SIZE);
        MemoryUtil.memCopy(vertexData, stream.address, bytes);
        if (frameNumber == traceFrame) {
            trace("draw", vertexData, vertices, topology, quads, attributes);
        }
        drawBuffer(stream.buffer, stream.offset, vertices, topology, quads, attributes, false);
    }

    /**
     * Room in this frame's stream for {@code vertices} vertices the caller writes in the renderer's format and then
     * draws with {@link #drawStreamed}, with no other draw in between; 0 if nothing can be drawn now. Saves the copy
     * {@link #draw} makes when the vertices can be built in place.
     */
    public long streamVertices(int vertices) {
        if (vertices <= 0 || !drawable()) {
            return 0;
        }
        frame.stream.allocate((long) vertices * VERTEX_SIZE, VERTEX_SIZE);
        return frame.stream.address;
    }

    /** Draws the vertices just written to {@link #streamVertices}'s space. */
    public void drawStreamed(int vertices, int topology, boolean quads, int attributes) {
        Stream stream = frame.stream;
        if (frameNumber == traceFrame) {
            trace("draw", stream.address, vertices, topology, quads, attributes);
        }
        drawBuffer(stream.buffer, stream.offset, vertices, topology, quads, attributes, false);
    }

    /** Draws vertices that are already in a static range (a display list's). */
    public void drawStatic(Arena.Range range, long byteOffset, int vertices, int topology, boolean quads, int attributes) {
        if (vertices <= 0 || !drawable()) {
            return;
        }
        if (frameNumber == traceFrame) {
            trace("list", range.address() + byteOffset, vertices, topology, quads, attributes);
        }
        drawBuffer(range.buffer(), range.offset + byteOffset, vertices, topology, quads, attributes, false);
    }

    /** Draws quads in the compact terrain format that are already in a static range ({@link #allocateCompact}). */
    public void drawCompact(Arena.Range range, long byteOffset, int vertices, int attributes) {
        drawCompact(range, byteOffset, vertices, attributes, state.modelview.top);
    }

    /** {@link #drawCompact} at the given modelview instead of the current one. */
    public void drawCompact(Arena.Range range, long byteOffset, int vertices, int attributes, float[] modelview) {
        if (vertices <= 0 || !drawable()) {
            return;
        }
        if (frameNumber == traceFrame) {
            LOG.info("trace compact #{}: {} vertices, attributes {}", draws, vertices, attributes);
        }
        drawBuffer(range.buffer(), range.offset + byteOffset, vertices, TRIANGLES, true, attributes, true, modelview);
    }

    /**
     * Draws the groups of compact quads ({@code Terrain.Faces}: {@code counts} vertices each, one after the other from
     * {@code byteOffset}) whose bits {@code visible} has: one draw, its data written once, with an indirect command for
     * each run of groups that lie next to each other. What face culling leaves out costs the GPU nothing, and the CPU
     * no more than a whole draw.
     */
    public void drawCompactFaces(Arena.Range range, long byteOffset, int[] counts, int visible, int attributes, float[] modelview) {
        int all = 0;
        int shown = 0;
        for (int g = 0; g < counts.length; g++) {
            all += counts[g];
            if ((visible & 1 << g) != 0) {
                shown += counts[g];
            }
        }
        culledVertices += all - shown;
        if (shown == all) {
            drawCompact(range, byteOffset, all, attributes, modelview);
            return;
        }
        if (shown == 0 || !drawable()) {
            return;
        }
        if (frameNumber == traceFrame) {
            LOG.info("trace compact faces #{}: {} of {} vertices, groups {}, attributes {}", draws, shown, all, Integer.toBinaryString(visible), attributes);
        }
        long buffer = range.buffer();
        long offset = range.offset + byteOffset;
        beginPass();
        VkCommandBuffer cmd = frame.commands;
        bindPipeline(TRIANGLES | COMPACT);
        setDynamicState();
        bindUniforms();
        bindTextures();
        bindProgram();
        int instance = drawData();
        Uniforms.writeDraw(state, modelview, attributes, drawDataAddress + (long) instance * Uniforms.DRAW_SIZE);
        long base = offset % COMPACT_VERTEX_SIZE;
        if (buffer != boundVertexBuffer || base != boundVertexOffset) {
            flushDraws(BREAK_VERTICES);
            bindBuffer.put(0, buffer);
            bindOffset.put(0, base);
            vkCmdBindVertexBuffers(cmd, 0, bindBuffer, bindOffset);
            boundVertexBuffer = buffer;
            boundVertexOffset = base;
        }
        if (!quadIndicesBound) {
            flushDraws(BREAK_VERTICES);
            vkCmdBindIndexBuffer(cmd, quadIndices.handle, 0, VK_INDEX_TYPE_UINT32);
            quadIndicesBound = true;
        }
        mergeCommand = 0;
        int first = (int) (offset / COMPACT_VERTEX_SIZE);
        int runStart = 0;
        int runLength = 0;
        int at = 0;
        for (int g = 0; g < counts.length; g++) {
            if ((visible & 1 << g) != 0 && counts[g] > 0) {
                if (runLength > 0 && runStart + runLength != at) {
                    quadCommands(cmd, first + runStart, runLength & ~3, instance);
                    runLength = 0;
                }
                if (runLength == 0) {
                    runStart = at;
                }
                runLength += counts[g];
            }
            at += counts[g];
        }
        if (runLength > 0) {
            quadCommands(cmd, first + runStart, runLength & ~3, instance);
        }
        draws++;
    }

    /**
     * A chunk section's display list called at the current modelview (see {@code Geometry}): a job for the GPU
     * ({@link SectionDraws}) in the open run of them. False where the GPU doesn't work sections out (the caller draws
     * it as any list) or this frame's jobs are full.
     */
    public boolean drawSectionOnGpu(Arena.Range range, int section, boolean faces) {
        if (sections == null || section < 0) {
            return false;
        }
        if (!drawable()) {
            return true;
        }
        beginPass();
        bindPipeline(TRIANGLES | COMPACT);
        setDynamicState();
        bindUniforms();
        bindTextures();
        bindProgram();
        if (batchCount > 0) {
            flushDraws(BREAK_KIND);
        }
        State s = state;
        long buffer = range.buffer();
        int flags = faces && Options.FACE_CULLING.on() && s.cullFace && s.cullFaceMode == GL_BACK && s.frontFace == GL_CCW ? 1 : 0;
        float[] color = s.color;
        float texS = s.texCoord[1][0];
        float texT = s.texCoord[1][1];
        if (sectionJobs > 0 && (buffer != sectionBuffer || flags != sectionFlags || texS != sectionS || texT != sectionT
                || !Arrays.equals(color, sectionColor))) {
            flushDraws(BREAK_OTHER);
        }
        if (sectionJobs == 0) {
            int batch = sections.batch(color, texS, texT, flags);
            if (batch < 0) {
                return false;
            }
            sectionBatch = batch;
            sectionBuffer = buffer;
            sectionFlags = flags;
            System.arraycopy(color, 0, sectionColor, 0, 4);
            sectionS = texS;
            sectionT = texT;
        }
        int job = sections.job(s.modelview.top, section, sectionBatch);
        if (job < 0) {
            return false;
        }
        if (sectionJobs == 0) {
            sectionFirst = job;
        }
        sectionJobs++;
        draws++;
        gpuSectionDraws++;
        return true;
    }

    /** Records the open run of section jobs: one indirect call (or a few, past the device's limit). */
    private void flushSections(int cause) {
        int jobs = sectionJobs;
        sectionJobs = 0;
        breaks[cause]++;
        VkCommandBuffer cmd = frame.commands;
        bindBuffer.put(0, sections.draws());
        bindOffset.put(0, 0L);
        vkCmdBindVertexBuffers(cmd, 1, bindBuffer, bindOffset);
        drawDataBound = false;
        if (sectionBuffer != boundVertexBuffer || boundVertexOffset != 0) {
            bindBuffer.put(0, sectionBuffer);
            bindOffset.put(0, 0L);
            vkCmdBindVertexBuffers(cmd, 0, bindBuffer, bindOffset);
            boundVertexBuffer = sectionBuffer;
            boundVertexOffset = 0;
        }
        if (!quadIndicesBound) {
            vkCmdBindIndexBuffer(cmd, quadIndices.handle, 0, VK_INDEX_TYPE_UINT32);
            quadIndicesBound = true;
        }
        int perCall = Math.max(1, gpu.maxDrawIndirectCount / SectionDraws.COMMANDS_PER_JOB);
        for (int start = 0; start < jobs; start += perCall) {
            int count = Math.min(perCall, jobs - start);
            vkCmdDrawIndexedIndirect(cmd, sections.commands(),
                    (long) (sectionFirst + start) * SectionDraws.COMMANDS_PER_JOB * SectionDraws.COMMAND_SIZE,
                    count * SectionDraws.COMMANDS_PER_JOB, SectionDraws.COMMAND_SIZE);
            drawCalls++;
        }
    }

    /** A chunk section's record for {@link #drawSectionOnGpu} (see {@link SectionDraws#add}); -1 where there are none. */
    public int addSection(float[] local, Arena.Range range, long byteOffset, int attributes, int[] counts, float[] planes, int vertices) {
        if (sections == null || range == null) {
            return -1;
        }
        return sections.add(local, (int) ((range.offset + byteOffset) / COMPACT_VERTEX_SIZE), attributes, counts, planes, vertices);
    }

    /** Frees a section's record once no frame in flight can still draw it. */
    public void releaseSection(int section) {
        if (sections != null && section >= 0) {
            frame.deletions.add(() -> sections.release(section));
        }
    }

    /**
     * The GPU's times of the frame slot's last frame (it has finished), for the statistics: from the start of the
     * sections' compute work, or of the frame's commands, to their end.
     */
    private void readTimestamps() {
        if (queryPool == VK_NULL_HANDLE || !timed[slot]) {
            return;
        }
        timed[slot] = false;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            LongBuffer times = stack.mallocLong(6);
            int result = vkGetQueryPoolResults(gpu.device, queryPool, slot * 3, 3, times, 16,
                    VK_QUERY_RESULT_64_BIT | VK_QUERY_RESULT_WITH_AVAILABILITY_BIT);
            if (result != VK_SUCCESS && result != VK_NOT_READY) {
                return;
            }
            boolean compute = computeTimed[slot] && times.get(1) != 0;
            computeTimed[slot] = false;
            if (times.get(3) != 0 && times.get(5) != 0) {
                long start = compute ? Math.min(times.get(0), times.get(2)) : times.get(2);
                gpuFrameNanos += (times.get(4) - start) * (double) gpu.timestampPeriod;
                gpuTimedFrames++;
                if (compute) {
                    gpuComputeNanos += Math.max(0, times.get(2) - times.get(0)) * (double) gpu.timestampPeriod;
                    gpuComputeFrames++;
                }
            }
        }
    }

    /** The frame's command buffers to submit: the sections' compute work first, if there is any. */
    private PointerBuffer commandBuffers(MemoryStack stack) {
        VkCommandBuffer compute = sections == null ? null : sections.record(queryPool, slot * 3);
        if (compute != null) {
            computeTimed[slot] = queryPool != VK_NULL_HANDLE;
        }
        return compute == null ? stack.pointers(frame.commands) : stack.pointers(compute, frame.commands);
    }

    /** Indexed draws of {@code vertices} quad vertices from vertex {@code first}, with the draw data {@code instance}. */
    private void quadCommands(VkCommandBuffer cmd, int first, int vertices, int instance) {
        for (int start = 0; start < vertices; start += QUAD_VERTICES) {
            int count = Math.min(QUAD_VERTICES, vertices - start);
            if (gpu.multiDraw) {
                long at = command(true);
                MemoryUtil.memPutInt(at, count / 4 * 6);
                MemoryUtil.memPutInt(at + 4, 1);
                MemoryUtil.memPutInt(at + 8, 0);
                MemoryUtil.memPutInt(at + 12, first + start);
                MemoryUtil.memPutInt(at + 16, instance);
            } else {
                vkCmdDrawIndexed(cmd, count / 4 * 6, 1, 0, first + start, instance);
                drawCalls++;
            }
        }
    }

    /** One line for -Dichor.debug.traceFrame: the draw, the state it uses, and where its first vertex lands. */
    private void trace(String what, long vertexData, int vertices, int topology, boolean quads, int attributes) {
        State s = state;
        float[] clip = new float[4];
        float[] eye = new float[4];
        dev.lich.ichor.gl.Mat4.transform(s.modelview.top, MemoryUtil.memGetFloat(vertexData),
                MemoryUtil.memGetFloat(vertexData + 4), MemoryUtil.memGetFloat(vertexData + 8), 1f, eye);
        dev.lich.ichor.gl.Mat4.transform(s.projection.top, eye[0], eye[1], eye[2], eye[3], clip);
        float w = clip[3] == 0f ? 1f : clip[3];
        GLTexture t0 = s.boundTexture[0];
        GLTexture t1 = s.boundTexture[1];
        LOG.info("trace {} #{}: {} vertices, topology {}{}, attributes {}, viewport {},{} {}x{}, scissor {}, blend {} {}/{}, "
                        + "depth {} func {} mask {}, cull {}, colorMask {}{}{}{}, alpha {} {} {}, tex0 {} {} id {}, tex1 {} id {} at {}, active {}, color {}, "
                        + "first vertex ndc ({}, {}, {}) w {}, lighting {} lights {}{} at {} {}, color material {} 0x{}, normalize {}, normal {}, env 0x{}",
                what, draws, vertices, topology, quads ? " (quads)" : "", attributes,
                s.viewportX, s.viewportY, s.viewportWidth, s.viewportHeight, s.scissorTest,
                s.blend, Integer.toHexString(s.blendSrcRgb), Integer.toHexString(s.blendDstRgb),
                s.depthTest, Integer.toHexString(s.depthFunc), s.depthMask, s.cullFace,
                s.maskRed ? 1 : 0, s.maskGreen ? 1 : 0, s.maskBlue ? 1 : 0, s.maskAlpha ? 1 : 0,
                s.alphaTest, Integer.toHexString(s.alphaFunc), s.alphaRef,
                s.texture2D[0], t0 == null ? "-" : t0.image == null ? "no image" : t0.image.width + "x" + t0.image.height,
                t0 == null ? 0 : t0.id, s.texture2D[1], t1 == null ? 0 : t1.id, Arrays.toString(s.texCoord[1]), s.activeTexture,
                Arrays.toString(s.color),
                clip[0] / w, clip[1] / w, clip[2] / w, clip[3],
                s.lighting, s.light[0] ? 1 : 0, s.light[1] ? 1 : 0, Arrays.toString(s.lightPosition[0]), Arrays.toString(s.lightPosition[1]),
                s.colorMaterial, Integer.toHexString(s.colorMaterialMode), s.normalize || s.rescaleNormal, Arrays.toString(s.normal),
                Integer.toHexString(s.envMode[0]));
    }

    private boolean drawable() {
        return state.viewportWidth > 0 && state.viewportHeight > 0 && (target == null || target.color() != null);
    }

    private void drawBuffer(long buffer, long offset, int vertices, int topology, boolean quads, int attributes, boolean compact) {
        drawBuffer(buffer, offset, vertices, topology, quads, attributes, compact, state.modelview.top);
    }

    /**
     * A draw that shows nothing and only sets the framebuffer's alpha, for later draws to blend by: 1.7.10 clears it
     * in a square around a potion's icon, so that the glint shows on the potion alone. The HUD's image keeps coverage
     * in its alpha, where that square would count as covered and fill with glint. It's left out there, its depth too:
     * the glint is then held to the icon by its depth test (GL_EQUAL), as on items without such a square.
     */
    private static boolean alphaOnly(State s) {
        return s.maskAlpha && !s.maskRed && !s.maskGreen && !s.maskBlue;
    }

    /** A draw at the given modelview (a display list's matrix applied without the matrix stack, see {@code Geometry}). */
    private void drawBuffer(long buffer, long offset, int vertices, int topology, boolean quads, int attributes, boolean compact,
                            float[] modelview) {
        if (target != null && target.premultiplied && alphaOnly(state)) {
            return;
        }
        beginPass();
        VkCommandBuffer cmd = frame.commands;
        bindPipeline((quads ? TRIANGLES : topology) | (compact ? COMPACT : 0));
        int stride = compact ? COMPACT_VERTEX_SIZE : VERTEX_SIZE;
        setDynamicState();
        bindUniforms();
        bindTextures();
        bindProgram();
        if (merge(buffer, offset, vertices, topology, quads, attributes, compact)) {
            return;
        }
        int instance = drawData();
        Uniforms.writeDraw(state, modelview, attributes, drawDataAddress + (long) instance * Uniforms.DRAW_SIZE);
        // The buffer stays bound from draw to draw and each draw picks its vertices by index: rebinding it costs
        // more than the draw itself, as the driver then sets the vertex input up again. Display lists and the
        // stream hand out whole vertices from their buffers' starts, so the offset is a vertex index.
        long base = offset % stride;
        if (buffer != boundVertexBuffer || base != boundVertexOffset) {
            flushDraws(BREAK_VERTICES);
            bindBuffer.put(0, buffer);
            bindOffset.put(0, base);
            vkCmdBindVertexBuffers(cmd, 0, bindBuffer, bindOffset);
            boundVertexBuffer = buffer;
            boundVertexOffset = base;
        }
        int first = (int) (offset / stride);
        if (quads) {
            if (!quadIndicesBound) {
                flushDraws(BREAK_VERTICES);
                vkCmdBindIndexBuffer(cmd, quadIndices.handle, 0, VK_INDEX_TYPE_UINT32);
                quadIndicesBound = true;
            }
            int whole = vertices & ~3;
            mergeCommand = 0;
            for (int start = 0; start < whole; start += QUAD_VERTICES) {
                int count = Math.min(QUAD_VERTICES, whole - start);
                if (gpu.multiDraw) {
                    long at = command(true);
                    MemoryUtil.memPutInt(at, count / 4 * 6);
                    MemoryUtil.memPutInt(at + 4, 1);
                    MemoryUtil.memPutInt(at + 8, 0);
                    MemoryUtil.memPutInt(at + 12, first + start);
                    MemoryUtil.memPutInt(at + 16, instance);
                    if (whole == vertices && whole <= QUAD_VERTICES) {
                        mergeable(at, count / 4 * 6, buffer, offset + (long) vertices * stride, topology, true, attributes, compact);
                    }
                } else {
                    vkCmdDrawIndexed(cmd, count / 4 * 6, 1, 0, first + start, instance);
                    drawCalls++;
                }
            }
        } else if (gpu.multiDraw) {
            long at = command(false);
            MemoryUtil.memPutInt(at, vertices);
            MemoryUtil.memPutInt(at + 4, 1);
            MemoryUtil.memPutInt(at + 8, first);
            MemoryUtil.memPutInt(at + 12, instance);
            mergeable(at, vertices, buffer, offset + (long) vertices * stride, topology, false, attributes, compact);
        } else {
            vkCmdDraw(cmd, vertices, 1, first, instance);
            drawCalls++;
        }
        draws++;
    }

    /**
     * Adds the draw to the one before, by raising that one's count, where the GPU would draw the two the same way:
     * the draw would join the batch the last one is in (no state changed between them: the bindings before this
     * flushed nothing), its vertices follow that one's in the same buffer, it's a list of whole primitives of the
     * same kind, and its own data (modelview, and the current color and lightmap coordinate where its vertices don't
     * have their own) is the same. The game's text is a draw per letter (a strip of four vertices, which
     * {@code Geometry} makes two triangles) and becomes a draw per string and color; the draw's data and its indirect
     * command, and the work of binding, aren't needed again.
     */
    private boolean merge(long buffer, long offset, int vertices, int topology, boolean quads, int attributes, boolean compact) {
        if (mergeCommand == 0 || batchCount == 0 || compact || buffer != mergeBuffer || offset != mergeEnd
                || topology != mergeTopology || quads != mergeQuads || attributes != mergeAttributes) {
            return false;
        }
        State s = state;
        if (!Arrays.equals(s.modelview.top, mergeModelview)
                || (attributes & 1) == 0 && !Arrays.equals(s.color, mergeColor)
                || (attributes & 4) == 0 && (s.texCoord[1][0] != mergeTexCoordS || s.texCoord[1][1] != mergeTexCoordT)) {
            return false;
        }
        int count;
        if (quads) {
            if ((vertices & 3) != 0 || mergeCount / 6 * 4 + vertices > QUAD_VERTICES) {
                return false;
            }
            count = vertices / 4 * 6;
        } else {
            if (vertices % primitiveSize(topology) != 0) {
                return false;
            }
            count = vertices;
        }
        mergeCount += count;
        MemoryUtil.memPutInt(mergeCommand, mergeCount);
        mergeEnd += (long) vertices * VERTEX_SIZE;
        draws++;
        merged++;
        return true;
    }

    /** Notes a draw just added to the batch as one {@link #merge} may add the next to. */
    private void mergeable(long command, int count, long buffer, long end, int topology, boolean quads, int attributes, boolean compact) {
        if (compact || primitiveSize(topology) == 0) {
            mergeCommand = 0;
            return;
        }
        mergeCommand = command;
        mergeCount = count;
        mergeBuffer = buffer;
        mergeEnd = end;
        mergeTopology = topology;
        mergeQuads = quads;
        mergeAttributes = attributes;
        State s = state;
        System.arraycopy(s.modelview.top, 0, mergeModelview, 0, 16);
        System.arraycopy(s.color, 0, mergeColor, 0, 4);
        mergeTexCoordS = s.texCoord[1][0];
        mergeTexCoordT = s.texCoord[1][1];
    }

    /** Vertices per primitive of a list topology; 0 for strips, which can't be joined end to end. */
    private static int primitiveSize(int topology) {
        return switch (topology) {
            case TRIANGLES -> 3;
            case LINES -> 2;
            case POINTS -> 1;
            default -> 0;
        };
    }

    /**
     * The next draw's instance index in the bound block of draw data. Push constants would be one more call into
     * the driver per draw, and would keep draws from being batched. A new block is taken from the stream when
     * the bound one is full.
     */
    private int drawData() {
        if (sectionJobs > 0) {
            flushDraws(BREAK_KIND);
        }
        if (drawDataUsed == DRAWS_PER_BLOCK) {
            flushDraws(BREAK_OTHER);
            Stream stream = frame.stream;
            stream.allocate((long) DRAWS_PER_BLOCK * Uniforms.DRAW_SIZE, Uniforms.DRAW_SIZE);
            drawDataAddress = stream.address;
            drawDataBuffer = stream.buffer;
            drawDataOffset = stream.offset;
            drawDataBound = false;
            drawDataUsed = 0;
        }
        if (!drawDataBound) {
            // A run of sections drawn by the GPU's reckoning read their data from a buffer of their own.
            flushDraws(BREAK_OTHER);
            bindBuffer.put(0, drawDataBuffer);
            bindOffset.put(0, drawDataOffset);
            vkCmdBindVertexBuffers(frame.commands, 1, bindBuffer, bindOffset);
            drawDataBound = true;
        }
        return drawDataUsed++;
    }

    /**
     * Room for one indirect command, added to the batch of draws not yet recorded. Draws in a row that change no
     * state but their own data go to the GPU in one indirect call: the game's chunks, each a display list drawn
     * at its own translation, become one call per layer instead of hundreds.
     */
    private long command(boolean indexed) {
        if (sectionJobs > 0) {
            flushDraws(BREAK_KIND);
        }
        int size = indexed ? DRAW_INDEXED_COMMAND : DRAW_COMMAND;
        if (batchCount > 0 && batchIndexed != indexed) {
            flushDraws(BREAK_KIND);
        }
        if (indirectUsed + size > DRAWS_PER_BLOCK * DRAW_INDEXED_COMMAND) {
            flushDraws(BREAK_OTHER);
            Stream stream = frame.stream;
            stream.allocate((long) DRAWS_PER_BLOCK * DRAW_INDEXED_COMMAND, 4);
            indirectBuffer = stream.buffer;
            indirectOffset = stream.offset;
            indirectAddress = stream.address;
            indirectUsed = 0;
        }
        if (batchCount == 0) {
            batchStart = indirectUsed;
            batchIndexed = indexed;
        }
        long at = indirectAddress + indirectUsed;
        indirectUsed += size;
        batchCount++;
        return at;
    }

    /** Records the batched draws: before anything else goes into the command buffer, as they come first. */
    private void flushDraws() {
        flushDraws(BREAK_OTHER);
    }

    /** {@link #flushDraws()}, counting for the statistics what ended the batch: one of the {@code BREAK_} causes. */
    private void flushDraws(int cause) {
        if (sectionJobs > 0) {
            flushSections(cause);
        }
        if (batchCount == 0) {
            return;
        }
        breaks[cause]++;
        if (batchIndexed) {
            vkCmdDrawIndexedIndirect(frame.commands, indirectBuffer, indirectOffset + batchStart, batchCount, DRAW_INDEXED_COMMAND);
        } else {
            vkCmdDrawIndirect(frame.commands, indirectBuffer, indirectOffset + batchStart, batchCount, DRAW_COMMAND);
        }
        batchCount = 0;
        mergeCommand = 0;
        drawCalls++;
    }

    private void bindPipeline(int topology) {
        // The map is only looked at when the state changed.
        if (state.pipelineDirty || topology != pipelineTopology || currentPipeline == 0) {
            long key = pipelineKey(topology);
            pipelineTopology = topology;
            state.pipelineDirty = false;
            if (key != pipelineKey || currentPipeline == 0) {
                pipelineKey = key;
                PackDraws.Program program = packing() ? pack.current : null;
                LongMap made = program != null ? program.pipelines : pipelines;
                long cached = made.get(key);
                if (cached == LongMap.MISSING) {
                    cached = createPipeline(key, program);
                    made.put(key, cached);
                }
                currentPipeline = cached;
            }
        }
        long pipeline = currentPipeline;
        if (pipeline != boundPipeline) {
            flushDraws(BREAK_PIPELINE);
            vkCmdBindPipeline(frame.commands, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);
            boundPipeline = pipeline;
        }
    }

    private void setDynamicState() {
        VkCommandBuffer cmd = frame.commands;
        State s = state;
        if (s.viewportDirty || s.scissorDirty || s.depthBiasDirty || s.lineWidthDirty) {
            flushDraws(BREAK_DYNAMIC);
        }
        int targetWidth = targetWidth();
        int targetHeight = targetHeight();
        if (s.viewportDirty) {
            float near = s.depthNear;
            float far = s.depthFar;
            viewport0.x(s.viewportX).y(upright() ? s.viewportY : targetHeight - s.viewportY - s.viewportHeight)
                    .width(s.viewportWidth).height(s.viewportHeight).minDepth(near).maxDepth(far);
            vkCmdSetViewport(cmd, 0, viewport);
            s.viewportDirty = false;
            s.scissorDirty = true;
        }
        if (s.scissorDirty) {
            int x = 0;
            int y = 0;
            int w = targetWidth;
            int h = targetHeight;
            if (s.scissorTest) {
                x = s.scissorX;
                y = upright() ? s.scissorY : targetHeight - s.scissorY - s.scissorHeight;
                w = s.scissorWidth;
                h = s.scissorHeight;
                int x1 = Math.min(targetWidth, x + w);
                int y1 = Math.min(targetHeight, y + h);
                x = Math.max(0, x);
                y = Math.max(0, y);
                w = Math.max(0, x1 - x);
                h = Math.max(0, y1 - y);
            }
            scissorOffset.set(x, y);
            scissorExtent.set(w, h);
            vkCmdSetScissor(cmd, 0, scissor);
            s.scissorDirty = false;
        }
        if (s.depthBiasDirty) {
            vkCmdSetDepthBias(cmd, s.polygonOffsetUnits, 0f, s.polygonOffsetFactor);
            s.depthBiasDirty = false;
        }
        if (s.lineWidthDirty) {
            vkCmdSetLineWidth(cmd, gpu.wideLines ? Math.max(1f, Math.min(gpu.maxLineWidth, s.lineWidth)) : 1f);
            s.lineWidthDirty = false;
        }
    }

    private void bindUniforms() {
        State s = state;
        if (s.matrixDirty) {
            if (!Arrays.equals(lastProjection, s.projection.top)) {
                System.arraycopy(s.projection.top, 0, lastProjection, 0, 16);
                s.uniformDirty = true;
            }
            s.matrixDirty = false;
        }
        if (s.uniformDirty || boundUniformOffset < 0) {
            // The block is written to the side first: OpenGL calls that change state and change it back between two
            // draws, or set what's already set, leave it as it was, and then the bound one serves and the batch goes on.
            s.uniformDirty = false;
            Uniforms.write(s, uniformScratch);
            if (boundUniformOffset >= 0 && sameBytes(uniformScratch, uniformBound, Uniforms.SIZE)) {
                return;
            }
            MemoryUtil.memCopy(uniformScratch, uniformBound, Uniforms.SIZE);
            flushDraws(BREAK_UNIFORMS);
            Frame f = frame;
            long aligned = (f.uniformOffset + gpu.uniformAlignment - 1) / gpu.uniformAlignment * gpu.uniformAlignment;
            if (aligned + Uniforms.SIZE > UNIFORM_BLOCK) {
                if (!f.uniformBlocks.isEmpty() && f.uniformOffset != UNIFORM_BLOCK) {
                    f.uniformBlock++;
                }
                if (f.uniformBlock >= f.uniformBlocks.size()) {
                    f.uniformBlocks.add(createUniformBlock());
                }
                aligned = 0;
            }
            UniformBlock block = f.uniformBlocks.get(f.uniformBlock);
            MemoryUtil.memCopy(uniformScratch, block.buffer().address + aligned, Uniforms.SIZE);
            f.uniformOffset = aligned + Uniforms.SIZE;
            boundUniformSet = block.set();
            boundUniformOffset = (int) aligned;
            bindSet.put(0, boundUniformSet);
            bindDynamicOffset.put(0, boundUniformOffset);
            vkCmdBindDescriptorSets(frame.commands, VK_PIPELINE_BIND_POINT_GRAPHICS, pipelineLayout, 0, bindSet, bindDynamicOffset);
        }
    }

    private static boolean sameBytes(long a, long b, int bytes) {
        for (int i = 0; i < bytes; i += 8) {
            if (MemoryUtil.memGetLong(a + i) != MemoryUtil.memGetLong(b + i)) {
                return false;
            }
        }
        return true;
    }

    private UniformBlock createUniformBlock() {
        GpuBuffer buffer = new GpuBuffer(gpu, UNIFORM_BLOCK, VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT, GpuBuffer.Memory.UPLOAD);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            if (uniformSetsLeft == 0) {
                VkDescriptorPoolSize.Buffer sizes = VkDescriptorPoolSize.calloc(1, stack);
                // Each block has a set for the fixed-function uniforms and one (two descriptors) for a program's.
                sizes.get(0).type(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC).descriptorCount(48);
                VkDescriptorPoolCreateInfo info = VkDescriptorPoolCreateInfo.calloc(stack).sType$Default().maxSets(32).pPoolSizes(sizes);
                LongBuffer created = stack.mallocLong(1);
                Device.check(vkCreateDescriptorPool(gpu.device, info, null, created), "vkCreateDescriptorPool");
                uniformPools.add(created.get(0));
                uniformSetsLeft = 16;
            }
            VkDescriptorSetAllocateInfo allocate = VkDescriptorSetAllocateInfo.calloc(stack).sType$Default()
                    .descriptorPool(uniformPools.get(uniformPools.size() - 1)).pSetLayouts(stack.longs(uniformLayout, programLayout));
            LongBuffer set = stack.mallocLong(2);
            Device.check(vkAllocateDescriptorSets(gpu.device, allocate, set), "vkAllocateDescriptorSets");
            uniformSetsLeft--;
            VkDescriptorBufferInfo.Buffer bufferInfo = VkDescriptorBufferInfo.calloc(1, stack);
            bufferInfo.get(0).buffer(buffer.handle).offset(0).range(Uniforms.SIZE);
            VkDescriptorBufferInfo.Buffer programInfo = VkDescriptorBufferInfo.calloc(1, stack);
            programInfo.get(0).buffer(buffer.handle).offset(0).range(Programs.MAX_UNIFORM_BYTES);
            VkWriteDescriptorSet.Buffer write = VkWriteDescriptorSet.calloc(3, stack);
            write.get(0).sType$Default().dstSet(set.get(0)).dstBinding(0).descriptorCount(1)
                    .descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC).pBufferInfo(bufferInfo);
            for (int stage = 0; stage < 2; stage++) {
                write.get(1 + stage).sType$Default().dstSet(set.get(1)).dstBinding(stage).descriptorCount(1)
                        .descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC).pBufferInfo(programInfo);
            }
            vkUpdateDescriptorSets(gpu.device, write, null);
            return new UniformBlock(buffer, set.get(0), set.get(1));
        }
    }

    /** A program's variants by id (in pipeline keys from bit 50): its code with the samplers' units patched in. */
    private record ProgramVariant(Programs.Program program, int key) {
    }

    private final Map<Integer, ProgramVariant> programVariants = new HashMap<>();
    private int nextProgramVariant = 1;
    private Programs.Program boundProgram;
    private int boundProgramVersion;
    private int boundProgramWidth;
    private int boundProgramHeight;

    /** The pipeline key's bits for the current program's variant (0: the fixed-function shaders). */
    private long programBits(Programs.Program program, boolean compact) {
        int key = program.variantKey(compact);
        Integer id = program.variants.get(key);
        if (id == null) {
            if (nextProgramVariant >= 1 << 14) {
                // Some 16,000 variants of linked programs: a mod linking in a loop. Draw as without the program.
                return 0;
            }
            id = nextProgramVariant++;
            program.variants.put(key, id);
            programVariants.put(id, new ProgramVariant(program, key));
        }
        return (long) id << 50;
    }

    /** Forgets a deleted program's variants (their pipelines stay with the others until those are made again). */
    public void programDeleted(Programs.Program program) {
        for (int id : program.variants.values()) {
            programVariants.remove(id);
        }
        program.variants.clear();
    }

    /**
     * Writes the current program's loose uniforms, and the target's size for gl_FragCoord, into the frame's
     * uniform stream and binds them as set 3: again only when a uniform or the target changed.
     */
    private void bindProgram() {
        if (packing()) {
            pack.bind(state);
            return;
        }
        Programs.Program p = state.program;
        if (p == null) {
            return;
        }
        int width = targetWidth();
        int height = targetHeight();
        if (p == boundProgram && p.version == boundProgramVersion && width == boundProgramWidth && height == boundProgramHeight) {
            return;
        }
        flushDraws(BREAK_UNIFORMS);
        boundProgram = p;
        boundProgramVersion = p.version;
        boundProgramWidth = width;
        boundProgramHeight = height;
        ByteBuffer vertex = p.block(Programs.VERTEX);
        ByteBuffer fragment = p.block(Programs.FRAGMENT);
        long alignment = gpu.uniformAlignment;
        long vertexBytes = vertex == null ? 0 : (vertex.capacity() + alignment - 1) / alignment * alignment;
        // Each stage's descriptor reaches MAX_UNIFORM_BYTES past its offset, which must stay inside the buffer.
        long reach = vertexBytes + Programs.MAX_UNIFORM_BYTES;
        Frame f = frame;
        long aligned = (f.uniformOffset + alignment - 1) / alignment * alignment;
        if (aligned + reach > UNIFORM_BLOCK) {
            if (!f.uniformBlocks.isEmpty() && f.uniformOffset != UNIFORM_BLOCK) {
                f.uniformBlock++;
            }
            if (f.uniformBlock >= f.uniformBlocks.size()) {
                f.uniformBlocks.add(createUniformBlock());
            }
            aligned = 0;
        }
        UniformBlock block = f.uniformBlocks.get(f.uniformBlock);
        long vertexAt = aligned;
        long fragmentAt = aligned + vertexBytes;
        for (int stage = 0; stage < 2; stage++) {
            ByteBuffer data = stage == 0 ? vertex : fragment;
            if (data == null) {
                continue;
            }
            int target = p.targetOffset(stage);
            if (target >= 0) {
                data.putFloat(target, width);
                data.putFloat(target + 4, height);
            }
            MemoryUtil.memCopy(MemoryUtil.memAddress(data, 0), block.buffer().address + (stage == 0 ? vertexAt : fragmentAt), data.capacity());
        }
        f.uniformOffset = fragmentAt + (fragment == null ? 0 : fragment.capacity());
        bindSet.put(0, block.programSet());
        programOffsets.put(0, (int) vertexAt).put(1, (int) fragmentAt);
        vkCmdBindDescriptorSets(frame.commands, VK_PIPELINE_BIND_POINT_GRAPHICS, pipelineLayout, 3, bindSet, programOffsets);
    }

    private void bindTextures() {
        for (int unit = 0; unit < 2; unit++) {
            // A program samples the bound texture whether or not GL_TEXTURE_2D is on, as in OpenGL.
            boolean samples = state.program != null && !packing()
                    ? state.boundTexture[unit] != null && state.boundTexture[unit].image != null
                    : Uniforms.samples(state, unit);
            long set = samples ? textureSet(state.boundTexture[unit]) : whiteSet;
            if (set != boundTextureSet[unit]) {
                flushDraws(BREAK_TEXTURES);
                bindSet.put(0, set);
                vkCmdBindDescriptorSets(frame.commands, VK_PIPELINE_BIND_POINT_GRAPHICS, pipelineLayout, 1 + unit, bindSet, null);
                boundTextureSet[unit] = set;
            }
        }
    }

    /** The texture's descriptor set for its image and sampler state, made again when either changed. */
    private long textureSet(GLTexture texture) {
        if (texture.descriptor != 0 && texture.descriptorImage == texture.image && !texture.samplerDirty
                && texture.samplerSettings == samplerSettings) {
            return texture.descriptor;
        }
        Image image = texture.image;
        if (texture.descriptorImage != image) {
            releaseTextureSets(texture);
            texture.descriptorImage = image;
        }
        int levels = image.levels;
        boolean mipmapped = texture.mipmapped() && levels > 1;
        float maxLod = mipmapped ? Math.max(0f, Math.min(texture.maxLod, levels - 1)) : 0f;
        float minLod = mipmapped ? Math.max(0f, Math.min(texture.minLod, maxLod)) : 0f;
        long sampler = sampler(texture.minFilter, texture.magFilter, texture.wrapS, texture.wrapT,
                minLod, maxLod, texture.lodBias, texture.anisotropy);
        texture.samplerDirty = false;
        texture.samplerSettings = samplerSettings;
        for (int i = 0; i < texture.descriptors; i++) {
            if (texture.descriptorSamplers[i] == sampler) {
                texture.descriptor = texture.descriptorSets[i];
                return texture.descriptor;
            }
        }
        if (texture.descriptors == GLTexture.DESCRIPTORS) {
            // The oldest goes; it may still be bound in this frame.
            freeTextureSetLater(texture.descriptorSets[0], texture.descriptorPools[0]);
            int rest = GLTexture.DESCRIPTORS - 1;
            System.arraycopy(texture.descriptorSamplers, 1, texture.descriptorSamplers, 0, rest);
            System.arraycopy(texture.descriptorSets, 1, texture.descriptorSets, 0, rest);
            System.arraycopy(texture.descriptorPools, 1, texture.descriptorPools, 0, rest);
            texture.descriptors = rest;
        }
        long[] allocated = allocateTextureSet(image, sampler);
        int i = texture.descriptors++;
        texture.descriptorSamplers[i] = sampler;
        texture.descriptorSets[i] = allocated[0];
        texture.descriptorPools[i] = allocated[1];
        texture.descriptor = allocated[0];
        return texture.descriptor;
    }

    /** Frees a texture's descriptor sets (its image changed, or it was deleted) once no frame in flight uses them. */
    public void releaseTextureSets(GLTexture texture) {
        for (int i = 0; i < texture.descriptors; i++) {
            freeTextureSetLater(texture.descriptorSets[i], texture.descriptorPools[i]);
        }
        texture.descriptors = 0;
        texture.descriptor = 0;
    }

    private void freeTextureSetLater(long set, long pool) {
        frame.deletions.add(() -> vkFreeDescriptorSets(gpu.device, pool, set));
    }

    /** A set for {@code image} with {@code sampler}, and the pool it came from. */
    private long[] allocateTextureSet(Image image, long sampler) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            LongBuffer set = stack.mallocLong(1);
            long pool = texturePools.isEmpty() ? 0 : texturePools.get(texturePools.size() - 1);
            int result = pool == 0 ? ERROR_OUT_OF_POOL_MEMORY : allocateSet(stack, pool, set);
            if (result == ERROR_OUT_OF_POOL_MEMORY || result == ERROR_FRAGMENTED_POOL) {
                VkDescriptorPoolSize.Buffer sizes = VkDescriptorPoolSize.calloc(1, stack);
                sizes.get(0).type(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(TEXTURE_SETS_PER_POOL);
                VkDescriptorPoolCreateInfo info = VkDescriptorPoolCreateInfo.calloc(stack).sType$Default()
                        .flags(VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT).maxSets(TEXTURE_SETS_PER_POOL).pPoolSizes(sizes);
                LongBuffer created = stack.mallocLong(1);
                Device.check(vkCreateDescriptorPool(gpu.device, info, null, created), "vkCreateDescriptorPool");
                pool = created.get(0);
                texturePools.add(pool);
                result = allocateSet(stack, pool, set);
            }
            Device.check(result, "vkAllocateDescriptorSets");
            VkDescriptorImageInfo.Buffer imageInfo = VkDescriptorImageInfo.calloc(1, stack);
            imageInfo.get(0).sampler(sampler).imageView(image.view).imageLayout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            VkWriteDescriptorSet.Buffer write = VkWriteDescriptorSet.calloc(1, stack);
            write.get(0).sType$Default().dstSet(set.get(0)).dstBinding(0).descriptorCount(1)
                    .descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).pImageInfo(imageInfo);
            vkUpdateDescriptorSets(gpu.device, write, null);
            return new long[]{set.get(0), pool};
        }
    }

    private int allocateSet(MemoryStack stack, long pool, LongBuffer set) {
        VkDescriptorSetAllocateInfo allocate = VkDescriptorSetAllocateInfo.calloc(stack).sType$Default()
                .descriptorPool(pool).pSetLayouts(stack.longs(textureLayout));
        return vkAllocateDescriptorSets(gpu.device, allocate, set);
    }

    private long sampler(int minFilter, int magFilter, int wrapS, int wrapT, float minLod, float maxLod, float lodBias, float anisotropy) {
        boolean mipNearest = minFilter == GL_NEAREST_MIPMAP_NEAREST || minFilter == GL_LINEAR_MIPMAP_NEAREST;
        boolean minLinear = minFilter == GL_LINEAR || minFilter == GL_LINEAR_MIPMAP_NEAREST || minFilter == GL_LINEAR_MIPMAP_LINEAR;
        boolean magLinear = magFilter == GL_LINEAR;
        // The video settings' overrides, for mipmapped textures (the block and item atlases).
        boolean mipmapped = maxLod > 0;
        if (mipmapped && Options.ANISOTROPY.get() > 0) {
            anisotropy = Math.max(anisotropy, 1 << Options.ANISOTROPY.get());
        }
        if (mipmapped && Options.MIPMAP_TYPE.get() != Options.MipmapType.DEFAULT) {
            mipNearest = Options.MIPMAP_TYPE.get() == Options.MipmapType.NEAREST;
        }
        float aniso = gpu.anisotropy ? Math.max(1f, Math.min(anisotropy, gpu.maxAnisotropy)) : 1f;
        long key = (minLinear ? 1L : 0) | (magLinear ? 2L : 0) | (mipNearest ? 4L : 0)
                | (long) address(wrapS) << 3 | (long) address(wrapT) << 6
                | (long) Math.round(minLod * 16) << 9 | (long) Math.round(maxLod * 16) << 19
                | (long) (Math.round(lodBias * 16) & 0x3FF) << 29 | (long) Math.round(aniso) << 39;
        long cached = samplers.get(key);
        if (cached != LongMap.MISSING) {
            return cached;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkSamplerCreateInfo info = VkSamplerCreateInfo.calloc(stack).sType$Default()
                    .magFilter(magLinear ? VK_FILTER_LINEAR : VK_FILTER_NEAREST)
                    .minFilter(minLinear ? VK_FILTER_LINEAR : VK_FILTER_NEAREST)
                    .mipmapMode(mipNearest ? VK_SAMPLER_MIPMAP_MODE_NEAREST : VK_SAMPLER_MIPMAP_MODE_LINEAR)
                    .addressModeU(address(wrapS)).addressModeV(address(wrapT)).addressModeW(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                    .mipLodBias(Math.max(-15f, Math.min(15f, lodBias)))
                    .anisotropyEnable(aniso > 1f).maxAnisotropy(aniso)
                    .minLod(minLod).maxLod(maxLod).borderColor(VK_BORDER_COLOR_FLOAT_TRANSPARENT_BLACK);
            LongBuffer created = stack.mallocLong(1);
            Device.check(vkCreateSampler(gpu.device, info, null, created), "vkCreateSampler");
            samplers.put(key, created.get(0));
            return created.get(0);
        }
    }

    private static int address(int wrap) {
        return switch (wrap) {
            case GL_REPEAT -> VK_SAMPLER_ADDRESS_MODE_REPEAT;
            case GL_MIRRORED_REPEAT -> VK_SAMPLER_ADDRESS_MODE_MIRRORED_REPEAT;
            case GL_CLAMP_TO_BORDER -> VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_BORDER;
            default -> VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        };
    }

    // ------------------------------------------------------------------------------------------------ pipelines

    private long pipelineKey(int topology) {
        State s = state;
        long key = topology & 7;
        if ((topology & COMPACT) != 0) {
            key |= 1L << 47;
        }
        topology &= 7;
        if (s.blend) {
            key |= 1L << 3;
            key |= (long) blendFactor(s.blendSrcRgb) << 4;
            key |= (long) blendFactor(s.blendDstRgb) << 9;
            key |= (long) blendFactor(s.blendSrcAlpha) << 14;
            key |= (long) blendFactor(s.blendDstAlpha) << 19;
            key |= (long) blendOp(s.blendEquation) << 24;
        }
        if (s.depthTest) {
            key |= 1L << 27;
            key |= (long) compareOp(s.depthFunc) << 28;
            if (s.depthMask) {
                key |= 1L << 31;
            }
        }
        if (s.cullFace) {
            key |= (long) (s.cullFaceMode == GL_FRONT ? 1 : s.cullFaceMode == GL_FRONT_AND_BACK ? 3 : 2) << 32;
        }
        if (s.frontFace == GL_CW) {
            key |= 1L << 34;
        }
        key |= (long) ((s.maskRed ? 1 : 0) | (s.maskGreen ? 2 : 0) | (s.maskBlue ? 4 : 0) | (s.maskAlpha ? 8 : 0)) << 35;
        if (s.polygonMode == GL_LINE && gpu.fillModeNonSolid) {
            key |= 1L << 39;
        } else if (s.polygonMode == GL_POINT && gpu.fillModeNonSolid) {
            key |= 2L << 39;
        }
        if (s.colorLogicOp && gpu.logicOp) {
            key |= 1L << 41;
            key |= (long) logicOp(s.logicOp) << 42;
        }
        boolean offset = topology >= TRIANGLES ? s.polygonOffsetFill : s.polygonOffsetLine;
        if (offset) {
            key |= 1L << 46;
        }
        if (target != null && samples != VK_SAMPLE_COUNT_1_BIT) {
            // A framebuffer object of the game's has one sample a pixel: its pipelines are made for its pass.
            key |= 1L << 48;
        }
        if (targetUpright()) {
            key |= 1L << 49;
        }
        if (packing()) {
            ShaderProperties.Blend blend = pack.blend();
            return blend == null ? key : packBlend(key, blend);
        }
        if (s.program != null) {
            key |= programBits(s.program, (key & (1L << 47)) != 0);
        }
        if (target != null && target.premultiplied) {
            key = premultipliedKey(key);
        }
        return key;
    }

    /**
     * A draw into the HUD's image: the alpha is written whatever the colour mask says, and blended so that it says how
     * much of what will be under the image the draw covered. Over the image's premultiplied colours a draw blending
     * with {@code GL_ONE_MINUS_SRC_ALPHA} covers by its alpha, one adding to them ({@code GL_ONE}) covers nothing more,
     * one replacing them ({@code GL_ZERO}, or blending off) writes its alpha. Another blend depends on the colours under
     * it, which the image doesn't have: noted in {@link Target#mixed}, and drawn as it is.
     */
    private long premultipliedKey(long key) {
        key |= 8L << 35;
        State s = state;
        if (!s.blend) {
            return key;
        }
        if (HudTarget.mixes(s)) {
            target.mixed = true;
            target.mixedSrc = s.blendSrcRgb;
            target.mixedDst = s.blendDstRgb;
            target.mixedEquation = s.colorLogicOp ? -1 : s.blendEquation;
            return key;
        }
        int srcAlpha = s.blendDstRgb == GL_ONE ? GL_ZERO : GL_ONE;
        int dstAlpha = s.blendDstRgb == GL_ONE_MINUS_SRC_ALPHA ? GL_ONE_MINUS_SRC_ALPHA : s.blendDstRgb == GL_ONE ? GL_ONE : GL_ZERO;
        key &= ~(31L << 14 | 31L << 19);
        return key | (long) blendFactor(srcAlpha) << 14 | (long) blendFactor(dstAlpha) << 19;
    }

    /** A pack's own blending for a program ({@code blend.<program>}) in place of the game's. */
    private static long packBlend(long key, ShaderProperties.Blend blend) {
        key &= ~(1L << 3 | (1L << 20) - 1 << 4);
        if (blend.source() == null) {
            return key;
        }
        return key | 1L << 3 | (long) blendFactor(blend.source()) << 4 | (long) blendFactor(blend.destination()) << 9
                | (long) blendFactor(blend.sourceAlpha()) << 14 | (long) blendFactor(blend.destinationAlpha()) << 19;
    }

    private static int blendFactor(String name) {
        return blendFactor(switch (name) {
            case "ONE" -> GL_ONE;
            case "SRC_COLOR" -> GL_SRC_COLOR;
            case "ONE_MINUS_SRC_COLOR" -> GL_ONE_MINUS_SRC_COLOR;
            case "DST_COLOR" -> GL_DST_COLOR;
            case "ONE_MINUS_DST_COLOR" -> GL_ONE_MINUS_DST_COLOR;
            case "SRC_ALPHA" -> GL_SRC_ALPHA;
            case "ONE_MINUS_SRC_ALPHA" -> GL_ONE_MINUS_SRC_ALPHA;
            case "DST_ALPHA" -> GL_DST_ALPHA;
            case "ONE_MINUS_DST_ALPHA" -> GL_ONE_MINUS_DST_ALPHA;
            case "CONSTANT_COLOR" -> GL_CONSTANT_COLOR;
            case "ONE_MINUS_CONSTANT_COLOR" -> GL_ONE_MINUS_CONSTANT_COLOR;
            case "CONSTANT_ALPHA" -> GL_CONSTANT_ALPHA;
            case "ONE_MINUS_CONSTANT_ALPHA" -> GL_ONE_MINUS_CONSTANT_ALPHA;
            case "SRC_ALPHA_SATURATE" -> GL_SRC_ALPHA_SATURATE;
            default -> GL_ZERO;
        });
    }

    /** The pipeline for a key: with the mod's shaders, a mod's GLSL program, or {@code packed}, a shader pack's. */
    private long createPipeline(long key, PackDraws.Program packed) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPipelineShaderStageCreateInfo.Buffer stages = VkPipelineShaderStageCreateInfo.calloc(2, stack);
            boolean compact = (key & (1L << 47)) != 0;
            long vertexModule = compact ? terrainShader : vertexShader;
            long fragmentModule = fragmentShader;
            ProgramVariant variant = programVariants.get((int) (key >>> 50));
            long[] programModules = null;
            if (packed != null) {
                programModules = new long[]{shaderModule(stack, packed.vertexCode(compact)), shaderModule(stack, packed.fragmentCode())};
                vertexModule = programModules[0];
                fragmentModule = programModules[1];
            } else if (variant != null) {
                LOG.info("Ichor: making a pipeline for GLSL program {} (variant {}, key 0x{})", variant.program().id(),
                        variant.key(), Long.toHexString(key));
                byte[] vertexCode = variant.program().code(Programs.VERTEX, variant.key());
                byte[] fragmentCode = variant.program().code(Programs.FRAGMENT, variant.key());
                if (vertexCode != null && fragmentCode != null) {
                    programModules = new long[]{shaderModule(stack, vertexCode), shaderModule(stack, fragmentCode)};
                    vertexModule = programModules[0];
                    fragmentModule = programModules[1];
                }
            }
            stages.get(0).sType$Default().stage(VK_SHADER_STAGE_VERTEX_BIT).module(vertexModule).pName(stack.UTF8("main"));
            stages.get(1).sType$Default().stage(VK_SHADER_STAGE_FRAGMENT_BIT).module(fragmentModule).pName(stack.UTF8("main"));
            // A pack's own images and framebuffer objects' are kept as OpenGL has them (Glsl's and fixed.vert's ICHOR_FLIP).
            boolean packImage = packed != null && !packed.window;
            boolean upright = packImage || (key & (1L << 49)) != 0;
            if (upright) {
                VkSpecializationMapEntry.Buffer entry = VkSpecializationMapEntry.calloc(1, stack);
                entry.get(0).constantID(0).offset(0).size(4);
                VkSpecializationInfo flip = VkSpecializationInfo.calloc(stack).pMapEntries(entry).pData(stack.calloc(4));
                stages.get(0).pSpecializationInfo(flip);
                stages.get(1).pSpecializationInfo(flip);
            }

            VkVertexInputBindingDescription.Buffer binding = VkVertexInputBindingDescription.calloc(2, stack);
            binding.get(0).binding(0).stride(compact ? COMPACT_VERTEX_SIZE : VERTEX_SIZE).inputRate(VK_VERTEX_INPUT_RATE_VERTEX);
            binding.get(1).binding(1).stride(Uniforms.DRAW_SIZE).inputRate(VK_VERTEX_INPUT_RATE_INSTANCE);
            VkVertexInputAttributeDescription.Buffer attributes = VkVertexInputAttributeDescription.calloc(compact ? 10 : 12, stack);
            int instanced;
            if (compact) {
                // Position and lightmap coordinate, colour, texture coordinate: see Geometry.compact.
                attributes.get(0).location(0).binding(0).format(VK_FORMAT_R16G16B16A16_UINT).offset(0);
                attributes.get(1).location(1).binding(0).format(VK_FORMAT_R8G8B8A8_UNORM).offset(8);
                // A shader pack has it in two shorts, and the block's id after it.
                attributes.get(2).location(2).binding(0).format(packed != null ? VK_FORMAT_R16G16_UINT : VK_FORMAT_R32G32_SFLOAT).offset(12);
                instanced = 3;
            } else {
                attributes.get(0).location(0).binding(0).format(VK_FORMAT_R32G32B32_SFLOAT).offset(0);
                attributes.get(1).location(1).binding(0).format(VK_FORMAT_R8G8B8A8_UNORM).offset(12);
                attributes.get(2).location(2).binding(0).format(VK_FORMAT_R32G32_SFLOAT).offset(16);
                attributes.get(3).location(3).binding(0).format(VK_FORMAT_R32G32_SFLOAT).offset(24);
                attributes.get(4).location(4).binding(0).format(VK_FORMAT_R8G8B8A8_SNORM).offset(32);
                instanced = 5;
            }
            // The draw's own data (Uniforms.writeDraw), one instance per draw.
            for (int column = 0; column < 4; column++) {
                attributes.get(instanced + column).location(5 + column).binding(1).format(VK_FORMAT_R32G32B32A32_SFLOAT).offset(column * 16);
            }
            attributes.get(instanced + 4).location(9).binding(1).format(VK_FORMAT_R32G32B32A32_SFLOAT).offset(Uniforms.DRAW_COLOR);
            attributes.get(instanced + 5).location(10).binding(1).format(VK_FORMAT_R32G32_SFLOAT).offset(Uniforms.DRAW_TEX_COORD_1);
            attributes.get(instanced + 6).location(11).binding(1).format(VK_FORMAT_R32_SINT).offset(Uniforms.DRAW_ATTRIBUTES);
            VkPipelineVertexInputStateCreateInfo vertexInput = VkPipelineVertexInputStateCreateInfo.calloc(stack).sType$Default()
                    .pVertexBindingDescriptions(binding).pVertexAttributeDescriptions(attributes);

            int topology = switch ((int) (key & 7)) {
                case POINTS -> VK_PRIMITIVE_TOPOLOGY_POINT_LIST;
                case LINES -> VK_PRIMITIVE_TOPOLOGY_LINE_LIST;
                case LINE_STRIP -> VK_PRIMITIVE_TOPOLOGY_LINE_STRIP;
                case TRIANGLE_STRIP -> VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP;
                default -> VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
            };
            VkPipelineInputAssemblyStateCreateInfo inputAssembly = VkPipelineInputAssemblyStateCreateInfo.calloc(stack).sType$Default()
                    .topology(topology);
            VkPipelineViewportStateCreateInfo viewportState = VkPipelineViewportStateCreateInfo.calloc(stack).sType$Default()
                    .viewportCount(1).scissorCount(1);

            int cull = (int) (key >> 32) & 3;
            int polygon = (int) (key >> 39) & 3;
            VkPipelineRasterizationStateCreateInfo rasterization = VkPipelineRasterizationStateCreateInfo.calloc(stack).sType$Default()
                    .polygonMode(polygon == 1 ? VK_POLYGON_MODE_LINE : polygon == 2 ? VK_POLYGON_MODE_POINT : VK_POLYGON_MODE_FILL)
                    .cullMode(cull == 1 ? VK_CULL_MODE_FRONT_BIT : cull == 2 ? VK_CULL_MODE_BACK_BIT : cull == 3 ? VK_CULL_MODE_FRONT_AND_BACK : VK_CULL_MODE_NONE)
                    // Vulkan's polygon area has the opposite sign of OpenGL's (its framebuffer y points down), and
                    // the shaders flip y: the two cancel, so OpenGL's winding carries over as it is.
                    .frontFace((key & (1L << 34)) != 0 != upright ? VK_FRONT_FACE_CLOCKWISE : VK_FRONT_FACE_COUNTER_CLOCKWISE)
                    .depthBiasEnable((key & (1L << 46)) != 0).lineWidth(1f);
            boolean single = (key & (1L << 48)) != 0 || packImage;
            VkPipelineMultisampleStateCreateInfo multisample = VkPipelineMultisampleStateCreateInfo.calloc(stack).sType$Default()
                    .rasterizationSamples(single ? VK_SAMPLE_COUNT_1_BIT : samples);
            boolean depthTest = (key & (1L << 27)) != 0 && (packed == null || packed.world);
            VkPipelineDepthStencilStateCreateInfo depthStencil = VkPipelineDepthStencilStateCreateInfo.calloc(stack).sType$Default()
                    .depthTestEnable(depthTest).depthWriteEnable(depthTest && (key & (1L << 31)) != 0)
                    .depthCompareOp(depthTest ? (int) (key >> 28) & 7 : VK_COMPARE_OP_ALWAYS);

            int outputs = packed == null ? 1 : packed.targets.length;
            VkPipelineColorBlendAttachmentState.Buffer blend = VkPipelineColorBlendAttachmentState.calloc(outputs, stack);
            for (int i = 0; i < outputs; i++) {
                // A shader pack may blend one of its buffers its own way.
                ShaderProperties.Blend own = packed == null ? null : packed.blend(i);
                long how = own == null ? key : packBlend(key, own);
                boolean blending = (how & (1L << 3)) != 0 && (packed == null || packed.blends(i));
                // What a program doesn't write would be anything at all: the buffer keeps what it has.
                boolean written = packed == null || (packed.writeMask & 1 << i) != 0;
                blend.get(i).blendEnable(blending).colorWriteMask(written ? (int) (key >> 35) & 15 : 0);
                if (blending) {
                    blend.get(i).srcColorBlendFactor((int) (how >> 4) & 31).dstColorBlendFactor((int) (how >> 9) & 31)
                            .srcAlphaBlendFactor((int) (how >> 14) & 31).dstAlphaBlendFactor((int) (how >> 19) & 31)
                            .colorBlendOp((int) (key >> 24) & 7).alphaBlendOp((int) (key >> 24) & 7);
                }
            }
            VkPipelineColorBlendStateCreateInfo colorBlend = VkPipelineColorBlendStateCreateInfo.calloc(stack).sType$Default()
                    .logicOpEnable((key & (1L << 41)) != 0).logicOp((int) (key >> 42) & 15).pAttachments(blend);
            VkPipelineDynamicStateCreateInfo dynamic = VkPipelineDynamicStateCreateInfo.calloc(stack).sType$Default()
                    .pDynamicStates(stack.ints(VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR,
                            VK_DYNAMIC_STATE_DEPTH_BIAS, VK_DYNAMIC_STATE_LINE_WIDTH));

            VkGraphicsPipelineCreateInfo.Buffer info = VkGraphicsPipelineCreateInfo.calloc(1, stack);
            info.get(0).sType$Default().pStages(stages).pVertexInputState(vertexInput).pInputAssemblyState(inputAssembly)
                    .pViewportState(viewportState).pRasterizationState(rasterization).pMultisampleState(multisample)
                    .pDepthStencilState(depthStencil).pColorBlendState(colorBlend).pDynamicState(dynamic)
                    .layout(packed == null ? pipelineLayout : packed.layout)
                    .renderPass(packImage ? pack.renderPass(packed) : single ? targetPass : renderPass).subpass(0);
            LongBuffer created = stack.mallocLong(1);
            try {
                Device.check(vkCreateGraphicsPipelines(gpu.device, VK_NULL_HANDLE, info, null, created), "vkCreateGraphicsPipelines");
            } finally {
                // A pipeline keeps what it needs of its modules.
                if (programModules != null) {
                    vkDestroyShaderModule(gpu.device, programModules[0], null);
                    vkDestroyShaderModule(gpu.device, programModules[1], null);
                }
            }
            return created.get(0);
        }
    }

    private static int blendFactor(int factor) {
        return switch (factor) {
            case GL_ONE -> VK_BLEND_FACTOR_ONE;
            case GL_SRC_COLOR -> VK_BLEND_FACTOR_SRC_COLOR;
            case GL_ONE_MINUS_SRC_COLOR -> VK_BLEND_FACTOR_ONE_MINUS_SRC_COLOR;
            case GL_DST_COLOR -> VK_BLEND_FACTOR_DST_COLOR;
            case GL_ONE_MINUS_DST_COLOR -> VK_BLEND_FACTOR_ONE_MINUS_DST_COLOR;
            case GL_SRC_ALPHA -> VK_BLEND_FACTOR_SRC_ALPHA;
            case GL_ONE_MINUS_SRC_ALPHA -> VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
            case GL_DST_ALPHA -> VK_BLEND_FACTOR_DST_ALPHA;
            case GL_ONE_MINUS_DST_ALPHA -> VK_BLEND_FACTOR_ONE_MINUS_DST_ALPHA;
            case GL_CONSTANT_COLOR -> VK_BLEND_FACTOR_CONSTANT_COLOR;
            case GL_ONE_MINUS_CONSTANT_COLOR -> VK_BLEND_FACTOR_ONE_MINUS_CONSTANT_COLOR;
            case GL_CONSTANT_ALPHA -> VK_BLEND_FACTOR_CONSTANT_ALPHA;
            case GL_ONE_MINUS_CONSTANT_ALPHA -> VK_BLEND_FACTOR_ONE_MINUS_CONSTANT_ALPHA;
            case GL_SRC_ALPHA_SATURATE -> VK_BLEND_FACTOR_SRC_ALPHA_SATURATE;
            default -> VK_BLEND_FACTOR_ZERO;
        };
    }

    private static int blendOp(int equation) {
        return switch (equation) {
            case GL_FUNC_SUBTRACT -> VK_BLEND_OP_SUBTRACT;
            case GL_FUNC_REVERSE_SUBTRACT -> VK_BLEND_OP_REVERSE_SUBTRACT;
            case GL_MIN -> VK_BLEND_OP_MIN;
            case GL_MAX -> VK_BLEND_OP_MAX;
            default -> VK_BLEND_OP_ADD;
        };
    }

    private static int compareOp(int function) {
        return switch (function) {
            case GL_NEVER -> VK_COMPARE_OP_NEVER;
            case GL_LESS -> VK_COMPARE_OP_LESS;
            case GL_EQUAL -> VK_COMPARE_OP_EQUAL;
            case GL_LEQUAL -> VK_COMPARE_OP_LESS_OR_EQUAL;
            case GL_GREATER -> VK_COMPARE_OP_GREATER;
            case GL_NOTEQUAL -> VK_COMPARE_OP_NOT_EQUAL;
            case GL_GEQUAL -> VK_COMPARE_OP_GREATER_OR_EQUAL;
            default -> VK_COMPARE_OP_ALWAYS;
        };
    }

    private static int logicOp(int op) {
        return switch (op) {
            case GL_CLEAR -> VK_LOGIC_OP_CLEAR;
            case GL_AND -> VK_LOGIC_OP_AND;
            case GL_AND_REVERSE -> VK_LOGIC_OP_AND_REVERSE;
            case GL_AND_INVERTED -> VK_LOGIC_OP_AND_INVERTED;
            case GL_NOOP -> VK_LOGIC_OP_NO_OP;
            case GL_XOR -> VK_LOGIC_OP_XOR;
            case GL_OR -> VK_LOGIC_OP_OR;
            case GL_NOR -> VK_LOGIC_OP_NOR;
            case GL_EQUIV -> VK_LOGIC_OP_EQUIVALENT;
            case GL_INVERT -> VK_LOGIC_OP_INVERT;
            case GL_OR_REVERSE -> VK_LOGIC_OP_OR_REVERSE;
            case GL_COPY_INVERTED -> VK_LOGIC_OP_COPY_INVERTED;
            case GL_OR_INVERTED -> VK_LOGIC_OP_OR_INVERTED;
            case GL_NAND -> VK_LOGIC_OP_NAND;
            case GL_SET -> VK_LOGIC_OP_SET;
            default -> VK_LOGIC_OP_COPY;
        };
    }

    // ------------------------------------------------------------------------------------------------ clearing

    /** glClear: the color and/or depth of the scissor box (or everything), as the write masks allow. */
    public void clear(boolean clearColor, boolean clearDepth) {
        State s = state;
        clearColor &= s.maskRed || s.maskGreen || s.maskBlue || s.maskAlpha;
        clearDepth &= s.depthMask;
        if (frameNumber == traceFrame) {
            LOG.info("trace clear color {} {} depth {}, scissor {}", clearColor, Arrays.toString(s.clearColor), clearDepth, s.scissorTest);
        }
        if (!clearColor && !clearDepth || target != null && target.color() == null) {
            return;
        }
        if (packing()) {
            // The world's clear; the game's other one, of the depth before the hand, would lose what the passes read.
            if (clearColor) {
                pack.clear(s.clearColor);
            }
            return;
        }
        beginPass();
        flushDraws();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkClearAttachment.Buffer attachments = VkClearAttachment.calloc((clearColor ? 1 : 0) + (clearDepth ? 1 : 0), stack);
            int i = 0;
            if (clearColor) {
                VkClearAttachment a = attachments.get(i++);
                a.aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).colorAttachment(0);
                a.clearValue().color().float32(0, s.clearColor[0]).float32(1, s.clearColor[1])
                        .float32(2, s.clearColor[2]).float32(3, s.clearColor[3]);
            }
            if (clearDepth) {
                VkClearAttachment a = attachments.get(i);
                a.aspectMask(VK_IMAGE_ASPECT_DEPTH_BIT);
                a.clearValue().depthStencil().depth(Math.max(0f, Math.min(1f, s.clearDepth)));
            }
            int targetWidth = targetWidth();
            int targetHeight = targetHeight();
            int x = 0;
            int y = 0;
            int w = targetWidth;
            int h = targetHeight;
            if (s.scissorTest) {
                int x1 = Math.min(targetWidth, s.scissorX + s.scissorWidth);
                int top = targetUpright() ? s.scissorY : targetHeight - s.scissorY - s.scissorHeight;
                int y1 = Math.min(targetHeight, top + s.scissorHeight);
                x = Math.max(0, s.scissorX);
                y = Math.max(0, top);
                w = x1 - x;
                h = y1 - y;
                if (w <= 0 || h <= 0) {
                    return;
                }
            }
            VkClearRect.Buffer rect = VkClearRect.calloc(1, stack);
            rect.get(0).baseArrayLayer(0).layerCount(1);
            rect.get(0).rect().offset().set(x, y);
            rect.get(0).rect().extent().set(w, h);
            vkCmdClearAttachments(frame.commands, attachments, rect);
        }
    }

    // ------------------------------------------------------------------------------------------------ textures

    /** A texture image with {@code levels} levels, every texel {@code (value, value, value, value)}. */
    public Image createTexture(int width, int height, int levels, float value) {
        return createTexture(width, height, levels, value, value, value, value);
    }

    /** A texture image with {@code levels} levels, every texel {@code (r, g, b, a)}. */
    Image createTexture(int width, int height, int levels, float r, float g, float b, float a) {
        endPass();
        // A colour attachment too: any texture can be a framebuffer object's (Target).
        Image image = new Image(gpu, imageMemory, width, height, levels, COLOR_FORMAT,
                VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT
                        | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT, VK_IMAGE_ASPECT_COLOR_BIT);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            barrier(stack, image.handle, VK_IMAGE_ASPECT_COLOR_BIT, 0, levels, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, 0, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT);
            VkImageSubresourceRange.Buffer range = VkImageSubresourceRange.calloc(1, stack);
            range.get(0).aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(levels).layerCount(1);
            vkCmdClearColorImage(frame.commands, image.handle, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    VkClearColorValue.calloc(stack).float32(0, r).float32(1, g).float32(2, b).float32(3, a), range);
            toShaderRead(stack, image, 0, levels);
        }
        return image;
    }

    /** Destroys the image once no frame in flight can still use it. */
    public void destroyLater(Image image) {
        frame.deletions.add(() -> image.destroy(gpu));
    }

    /** Scratch memory for one upload: write {@code bytes} bytes there, then call {@link #copyStaged}. */
    public long stage(long bytes) {
        Stream stream = frame.stream;
        stream.allocate(bytes, 16);
        stagedBuffer = stream.buffer;
        stagedOffset = stream.offset;
        return stream.address;
    }

    /** Copies the last {@link #stage}d RGBA8 pixels (tightly packed rows) into a rectangle of a level. */
    public void copyStaged(Image image, int level, int x, int y, int width, int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        endPass();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            toTransferDst(stack, image, level);
            VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
            region.get(0).bufferOffset(stagedOffset);
            region.get(0).imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(level).layerCount(1);
            region.get(0).imageOffset().set(x, y, 0);
            region.get(0).imageExtent().set(width, height, 1);
            vkCmdCopyBufferToImage(frame.commands, stagedBuffer, image.handle, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region);
            toShaderRead(stack, image, level, 1);
        }
        uploads++;
    }

    /**
     * RGBA8 pixels the CPU writes once and the GPU copies into textures again and again (animated sprites' frames,
     * see {@code gl.SpriteFrames}).
     */
    public static final class PixelStore {
        final GpuBuffer buffer;
        /** Where the CPU writes the pixels. */
        public final long address;

        PixelStore(GpuBuffer buffer) {
            this.buffer = buffer;
            this.address = buffer.address;
        }
    }

    public PixelStore createPixelStore(long bytes) {
        // Memory the CPU maps: written once, then only read by copies, a few kilobytes a tick.
        return new PixelStore(new GpuBuffer(gpu, Math.max(4, bytes), VK_BUFFER_USAGE_TRANSFER_SRC_BIT, GpuBuffer.Memory.UPLOAD));
    }

    /** Destroys the store once no frame in flight can still copy from it. */
    public void releasePixelStore(PixelStore store) {
        frame.deletions.add(() -> store.buffer.destroy(gpu));
    }

    /**
     * Copies {@code count} rectangles of tightly packed pixels from the store into the image: region {@code i} starts at
     * byte {@code offsets[i]} and goes to level {@code rects[5i]} at {@code (rects[5i+1], rects[5i+2])}, sized
     * {@code rects[5i+3]} by {@code rects[5i+4]}. One command and a barrier each side for all of them.
     */
    public void copyPixels(PixelStore store, Image image, long[] offsets, int[] rects, int count) {
        if (count == 0) {
            return;
        }
        endPass();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            barrier(stack, image.handle, VK_IMAGE_ASPECT_COLOR_BIT, 0, image.levels, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                    VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    VK_PIPELINE_STAGE_VERTEX_SHADER_BIT | VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,
                    VK_ACCESS_TRANSFER_WRITE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT);
            VkBufferImageCopy.Buffer regions = VkBufferImageCopy.calloc(count, stack);
            for (int i = 0; i < count; i++) {
                VkBufferImageCopy region = regions.get(i);
                region.bufferOffset(offsets[i]);
                region.imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(rects[5 * i]).layerCount(1);
                region.imageOffset().set(rects[5 * i + 1], rects[5 * i + 2], 0);
                region.imageExtent().set(rects[5 * i + 3], rects[5 * i + 4], 1);
            }
            vkCmdCopyBufferToImage(frame.commands, store.buffer.handle, image.handle, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, regions);
            toShaderRead(stack, image, 0, image.levels);
        }
        uploads++;
    }

    /** Copies level by level from {@code from} to {@code to} as far as both have them (a texture being remade). */
    public void copyLevels(Image from, Image to) {
        endPass();
        int levels = Math.min(from.levels, to.levels);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            for (int level = 0; level < levels; level++) {
                int w = Math.min(Math.max(1, from.width >> level), Math.max(1, to.width >> level));
                int h = Math.min(Math.max(1, from.height >> level), Math.max(1, to.height >> level));
                barrier(stack, from.handle, VK_IMAGE_ASPECT_COLOR_BIT, level, 1, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                        VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,
                        VK_ACCESS_TRANSFER_WRITE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_READ_BIT);
                toTransferDst(stack, to, level);
                VkImageCopy.Buffer region = VkImageCopy.calloc(1, stack);
                region.get(0).srcSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(level).layerCount(1);
                region.get(0).dstSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(level).layerCount(1);
                region.get(0).extent().set(w, h, 1);
                vkCmdCopyImage(frame.commands, from.handle, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, to.handle,
                        VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region);
                barrier(stack, from.handle, VK_IMAGE_ASPECT_COLOR_BIT, level, 1, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                        VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK_PIPELINE_STAGE_TRANSFER_BIT, 0,
                        VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK_ACCESS_SHADER_READ_BIT);
                toShaderRead(stack, to, level, 1);
            }
        }
    }

    /**
     * glCopyTexSubImage2D: the framebuffer rectangle at OpenGL window coordinates {@code (x, y)} (bottom left)
     * into the level at {@code (dx, dy)}, rows in OpenGL's bottom-up order (the window's are flipped to it).
     */
    public void copyFramebufferToTexture(Image image, int level, int dx, int dy, int x, int y, int width, int height) {
        Image source = readSource();
        if (source == null) {
            return;
        }
        int sourceWidth = targetWidth();
        int sourceHeight = targetHeight();
        boolean upright = targetUpright();
        int top = upright ? y : sourceHeight - y - height;
        if (frameNumber == traceFrame) {
            LOG.info("trace copy framebuffer ({}, {}) {}x{} to level {} at ({}, {}) of a {}x{} image",
                    x, y, width, height, level, dx, dy, image.width, image.height);
        }
        if (width <= 0 || height <= 0 || x < 0 || top < 0 || x + width > sourceWidth || y < 0) {
            return;
        }
        endPass();
        if (source == image) {
            // A texture copied into itself (its framebuffer object bound): Vulkan's blit can't, and it's undefined in OpenGL.
            return;
        }
        int layout = readSourceLayout();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            toReadable(stack, source, layout);
            toTransferDst(stack, image, level);
            VkImageBlit.Buffer region = VkImageBlit.calloc(1, stack);
            region.get(0).srcSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
            region.get(0).dstSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(level).layerCount(1);
            region.get(0).srcOffsets(0).set(x, upright ? top : top + height, 0);
            region.get(0).srcOffsets(1).set(x + width, upright ? top + height : top, 1);
            region.get(0).dstOffsets(0).set(dx, dy, 0);
            region.get(0).dstOffsets(1).set(dx + width, dy + height, 1);
            vkCmdBlitImage(frame.commands, source.handle, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, image.handle,
                    VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region, VK_FILTER_NEAREST);
            fromReadable(stack, source, layout);
            toShaderRead(stack, image, level, 1);
        }
    }

    /** The framebuffer's colour image (its level 0) from where it lives to {@code TRANSFER_SRC_OPTIMAL}, after drawing. */
    private void toReadable(MemoryStack stack, Image source, int layout) {
        barrier(stack, source.handle, VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, layout, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,
                VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_TRANSFER_WRITE_BIT,
                VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_READ_BIT);
    }

    /** And back, for drawing into (the window's) or sampling (a texture). */
    private void fromReadable(MemoryStack stack, Image source, int layout) {
        barrier(stack, source.handle, VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, layout,
                VK_PIPELINE_STAGE_TRANSFER_BIT, 0,
                VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_SHADER_READ_BIT);
    }

    /**
     * Reads a rectangle of the frame drawn so far (or of the bound framebuffer object) as RGBA8, in the image's own
     * order of rows, into {@code into}: top to bottom, or as OpenGL has them with {@link #targetUpright}. {@code y}
     * counts from the image's first row. Waits for the GPU. With FXAA, a read of the whole
     * window's frame (a screenshot) is of the frame after its pass, as it's shown.
     */
    public void readFramebuffer(int x, int y, int width, int height, long into) {
        Image source = readSource();
        if (source == null) {
            return;
        }
        x = Math.max(0, x);
        y = Math.max(0, y);
        width = Math.min(width, targetWidth() - x);
        height = Math.min(height, targetHeight() - y);
        if (width <= 0 || height <= 0) {
            return;
        }
        endPass();
        long bytes = (long) width * height * 4;
        GpuBuffer readback = new GpuBuffer(gpu, bytes, VK_BUFFER_USAGE_TRANSFER_DST_BIT, GpuBuffer.Memory.READBACK);
        if (target == null && fxaaOn && width == color.width && height == color.height) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                runFxaa(stack);
                VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
                region.get(0).imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
                region.get(0).imageExtent().set(width, height, 1);
                vkCmdCopyImageToBuffer(frame.commands, fxaa.target.handle, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, readback.handle, region);
            }
            finishAndWait();
            MemoryUtil.memCopy(readback.address, into, bytes);
            readback.destroy(gpu);
            return;
        }
        int layout = readSourceLayout();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            toReadable(stack, source, layout);
            VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
            region.get(0).imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
            region.get(0).imageOffset().set(x, y, 0);
            region.get(0).imageExtent().set(width, height, 1);
            vkCmdCopyImageToBuffer(frame.commands, source.handle, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, readback.handle, region);
            fromReadable(stack, source, layout);
        }
        finishAndWait();
        MemoryUtil.memCopy(readback.address, into, bytes);
        readback.destroy(gpu);
    }

    /** Reads a whole level of a texture as RGBA8, rows in upload order, into {@code target}. Waits for the GPU. */
    public void readTexture(Image image, int level, long target) {
        int width = Math.max(1, image.width >> level);
        int height = Math.max(1, image.height >> level);
        long bytes = (long) width * height * 4;
        endPass();
        GpuBuffer readback = new GpuBuffer(gpu, bytes, VK_BUFFER_USAGE_TRANSFER_DST_BIT, GpuBuffer.Memory.READBACK);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            barrier(stack, image.handle, VK_IMAGE_ASPECT_COLOR_BIT, level, 1, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                    VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,
                    VK_ACCESS_TRANSFER_WRITE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_READ_BIT);
            VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
            region.get(0).imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(level).layerCount(1);
            region.get(0).imageExtent().set(width, height, 1);
            vkCmdCopyImageToBuffer(frame.commands, image.handle, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, readback.handle, region);
            barrier(stack, image.handle, VK_IMAGE_ASPECT_COLOR_BIT, level, 1, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK_PIPELINE_STAGE_TRANSFER_BIT, 0,
                    VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK_ACCESS_SHADER_READ_BIT);
        }
        finishAndWait();
        MemoryUtil.memCopy(readback.address, target, bytes);
        readback.destroy(gpu);
    }

    private void toTransferDst(MemoryStack stack, Image image, int level) {
        barrier(stack, image.handle, VK_IMAGE_ASPECT_COLOR_BIT, level, 1, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                VK_PIPELINE_STAGE_VERTEX_SHADER_BIT | VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,
                VK_ACCESS_TRANSFER_WRITE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT);
    }

    private void toShaderRead(MemoryStack stack, Image image, int level, int levels) {
        barrier(stack, image.handle, VK_IMAGE_ASPECT_COLOR_BIT, level, levels, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT,
                VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_TRANSFER_READ_BIT);
    }

    void barrier(MemoryStack stack, long image, int aspect, int level, int levels, int oldLayout, int newLayout,
                         int srcStage, int srcAccess, int dstStage, int dstAccess) {
        VkImageMemoryBarrier.Buffer barrier = VkImageMemoryBarrier.calloc(1, stack);
        barrier.get(0).sType$Default().srcAccessMask(srcAccess).dstAccessMask(dstAccess)
                .oldLayout(oldLayout).newLayout(newLayout)
                .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).image(image);
        barrier.get(0).subresourceRange().aspectMask(aspect).baseMipLevel(level).levelCount(levels).baseArrayLayer(0).layerCount(1);
        vkCmdPipelineBarrier(frame.commands, srcStage, dstStage, 0, null, null, barrier);
    }

    // ------------------------------------------------------------------------------------------------ static vertex memory

    /** Memory for a display list's vertices, written through {@link Arena.Range#address}. */
    public Arena.Range allocateStatic(long bytes) {
        // Whole vertices, so that every range starts at a vertex index of its buffer (see drawBuffer).
        return arena.allocate(Math.max(1, (bytes + VERTEX_SIZE - 1) / VERTEX_SIZE) * VERTEX_SIZE);
    }

    /**
     * Copies the display lists' full buffer to its bigger replacement ({@link Arena}), and waits for that: lists
     * compiled from now on are written straight into the new buffer, some perhaps where the copy writes. That
     * happens a few times while the world first loads. Then nothing uses the old buffer any more.
     */
    private void moveBuffer(GpuBuffer from, GpuBuffer to, long bytes) {
        endPass();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkBufferCopy.Buffer region = VkBufferCopy.calloc(1, stack);
            region.get(0).size(bytes);
            vkCmdCopyBuffer(frame.commands, from.handle, to.handle, region);
            VkBufferMemoryBarrier.Buffer barrier = VkBufferMemoryBarrier.calloc(1, stack);
            barrier.get(0).sType$Default().srcAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT)
                    .dstAccessMask(VK_ACCESS_VERTEX_ATTRIBUTE_READ_BIT | VK_ACCESS_INDEX_READ_BIT)
                    .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
                    .buffer(to.handle).offset(0).size(VK_WHOLE_SIZE);
            vkCmdPipelineBarrier(frame.commands, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_VERTEX_INPUT_BIT, 0, null, barrier, null);
        }
        finishAndWait();
        from.destroy(gpu);
        LOG.debug("Ichor: display lists moved to a buffer of {} MiB", to.size >> 20);
    }

    /** Gives a display list's memory back once no frame in flight still draws from it. */
    public void releaseStatic(Arena.Range range) {
        frame.deletions.add(() -> arena.release(range));
    }

    /** Memory for a display list's vertices in the compact terrain format, written through {@link Arena.Range#address}. */
    public Arena.Range allocateCompact(long bytes) {
        // Whole quads, so that each starts at a multiple of four vertices: a shader pack's programs find its corners by it.
        int quad = COMPACT_VERTEX_SIZE * 4;
        return compactArena.allocate(Math.max(1, (bytes + quad - 1) / quad) * quad);
    }

    // ------------------------------------------------------------------------------------------------ shader packs

    /** Draws the world with a shader pack's programs (null: without) whenever that's {@link PackDraws#setActive active}. */
    public void setPack(PackDraws next) {
        if (pack != null) {
            finishAndWait();
            vkDeviceWaitIdle(gpu.device);
            pack.destroy();
        }
        pack = next;
        targetsSwitched();
    }

    /** Whether draws go to the shader pack; a mod's framebuffer object is drawn as ever. */
    private boolean packing() {
        return pack != null && pack.active && target == null;
    }

    /**
     * Whether the framebuffer object drawn into keeps its bottom row first, as OpenGL does: its texture is then read
     * like any other, whichever way it was filled. The window's images have their top row first, and so has the HUD's
     * ({@code gl.HudTarget}), which stands in for the window.
     */
    public boolean targetUpright() {
        return target != null && !target.premultiplied;
    }

    /** Whether the first row of what's drawn into is the bottom one, as in OpenGL. */
    private boolean upright() {
        return targetUpright() || packing() && !pack.current.window;
    }

    void targetsSwitched() {
        state.everythingDirty();
        currentPipeline = 0;
        boundProgram = null;
    }

    int slot() {
        return slot;
    }

    long frameNumber() {
        return frameNumber;
    }

    VkCommandBuffer commands() {
        return frame.commands;
    }

    Stream stream() {
        return frame.stream;
    }

    void later(Runnable deletion) {
        frame.deletions.add(deletion);
    }

    void flushForUniforms() {
        flushDraws(BREAK_UNIFORMS);
    }

    /** The layouts of the sets every pipeline shares, and a program's own as set 3. */
    LongBuffer gameSets(MemoryStack stack, long own) {
        return stack.longs(uniformLayout, textureLayout, textureLayout, own);
    }

    /** The buffer chunk sections' compact vertices are in. */
    long compactVertices() {
        if (compactArena.isEmpty()) {
            allocateCompact(1);
        }
        return compactArena.buffer();
    }

    /** A rectangle over the viewport given, as OptiFine draws a pack's passes: from 0 to 1, with nothing of the game's state. */
    void drawFullScreen(int x, int y, int width, int height) {
        State s = state;
        State.Saved saved = s.save(-1);
        float[][] matrices = {s.projection.top, s.modelview.top, s.texture[0].top};
        float[][] kept = new float[matrices.length][];
        for (int i = 0; i < matrices.length; i++) {
            kept[i] = matrices[i].clone();
            Mat4.identity(matrices[i]);
        }
        Mat4.ortho(s.projection.top, 0, 1, 0, 1, -1, 1, new float[16]);
        s.alphaTest = s.blend = s.depthTest = s.cullFace = s.lighting = s.fog = s.scissorTest = s.colorLogicOp = false;
        s.polygonOffsetFill = false;
        s.polygonMode = GL_FILL;
        s.maskRed = s.maskGreen = s.maskBlue = s.maskAlpha = true;
        s.viewportX = x;
        s.viewportY = y;
        s.viewportWidth = width;
        s.viewportHeight = height;
        s.depthNear = 0;
        s.depthFar = 1;
        Arrays.fill(s.color, 1);
        s.everythingDirty();
        Stream stream = frame.stream;
        stream.allocate(4 * VERTEX_SIZE, VERTEX_SIZE);
        MemoryUtil.memSet(stream.address, 0, 4 * VERTEX_SIZE);
        for (int i = 0; i < 4; i++) {
            long at = stream.address + (long) i * VERTEX_SIZE;
            float u = i == 1 || i == 2 ? 1 : 0;
            float v = i >= 2 ? 1 : 0;
            MemoryUtil.memPutFloat(at, u);
            MemoryUtil.memPutFloat(at + 4, v);
            MemoryUtil.memPutInt(at + 12, -1);
            MemoryUtil.memPutFloat(at + 16, u);
            MemoryUtil.memPutFloat(at + 20, v);
        }
        drawBuffer(stream.buffer, stream.offset, 4, TRIANGLES, true, 3, false);
        flushDraws();
        for (int i = 0; i < matrices.length; i++) {
            System.arraycopy(kept[i], 0, matrices[i], 0, 16);
        }
        s.restore(saved);
    }

    /** {@link #releaseStatic} for {@link #allocateCompact}'s memory. */
    public void releaseCompact(Arena.Range range) {
        frame.deletions.add(() -> compactArena.release(range));
    }

    // ------------------------------------------------------------------------------------------------ shutdown

    public void destroy() {
        endPass();
        vkDeviceWaitIdle(gpu.device);
        if (pack != null) {
            pack.destroy();
            pack = null;
        }
        for (Frame f : frames) {
            for (Runnable deletion : f.deletions) {
                deletion.run();
            }
            f.deletions.clear();
        }
        for (long pipeline : pipelines.values()) {
            vkDestroyPipeline(gpu.device, pipeline, null);
        }
        vkDestroyRenderPass(gpu.device, targetPass, null);
        if (sections != null) {
            sections.destroy();
        }
        if (queryPool != VK_NULL_HANDLE) {
            vkDestroyQueryPool(gpu.device, queryPool, null);
        }
        for (long sampler : samplers.values()) {
            vkDestroySampler(gpu.device, sampler, null);
        }
        LOG.info("Ichor: renderer closed after {} frames", frameNumber);
        MemoryUtil.memFree(bindBuffer);
        MemoryUtil.memFree(bindOffset);
        MemoryUtil.memFree(bindSet);
        MemoryUtil.memFree(bindDynamicOffset);
        MemoryUtil.memFree(programOffsets);
        MemoryUtil.nmemFree(uniformScratch);
        MemoryUtil.nmemFree(uniformBound);
        // The rest (images, buffers, pools) goes with the device.
        swapchain.destroy();
        gpu.destroy();
    }
}
