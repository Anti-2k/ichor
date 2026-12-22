package dev.lich.ichor.vk;

import dev.lich.ichor.lwjgl.vulkan.*;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;

import java.nio.LongBuffer;
import java.util.function.Consumer;

import static dev.lich.ichor.lwjgl.vulkan.VK10.*;
import static org.lwjgl.system.MemoryUtil.*;

/**
 * Chunk sections drawn by the GPU's own reckoning. Every display list that is a chunk section's (a matrix and one
 * draw of compact quads, see {@code gl.Geometry}) has a record in a table here, written once when it's compiled: its
 * matrix, where its vertices are, and its groups of quads by the way they face ({@code gl.Terrain.Faces}). When the
 * game calls such a list, the renderer writes only a job (the current modelview and the record's slot); before the
 * frame's commands run, a compute shader ({@code sections.comp}) turns each job into the draw's own data and seven
 * indexed indirect commands, those of the groups the camera can't see the fronts of with no indices, and a run of
 * sections is one indirect call. The matrix product, the camera's position in the section, face culling and the
 * commands were most of what a section cost the render thread.
 *
 * <p>The jobs of a frame (and of each submit before its end: a read back submits early) are dispatched in a command
 * buffer of their own, submitted just before the frame's, which waits for it at its start ({@link #barrier}).
 */
final class SectionDraws {
    static final int SECTION_SIZE = 128;
    static final int JOB_SIZE = 80;
    static final int BATCH_SIZE = 32;
    static final int COMMANDS_PER_JOB = 7;
    static final int COMMAND_SIZE = 20;
    private static final int GROUP = 64;

    /** One frame in flight's jobs and what the shader makes of them. */
    private final class Frame {
        GpuBuffer jobs;
        GpuBuffer batches;
        GpuBuffer draws;
        GpuBuffer commands;
        int capacity;
        int batchCapacity;
        int jobCount;
        int batchCount;
        /** Jobs before this one were dispatched by an earlier submit of the frame. */
        int dispatched;
        /** A job or batch didn't fit: the buffers are made bigger when the frame comes round again. */
        boolean full;
        final long set;
        /** The table the set reads, to see when it has to be pointed at a bigger one. */
        GpuBuffer setTable;
        final VkCommandBuffer compute;

        Frame(MemoryStack stack, long set) {
            this.set = set;
            PointerBuffer handle = stack.mallocPointer(1);
            VkCommandBufferAllocateInfo allocate = VkCommandBufferAllocateInfo.calloc(stack).sType$Default()
                    .commandPool(gpu.commandPool).level(VK_COMMAND_BUFFER_LEVEL_PRIMARY).commandBufferCount(1);
            Device.check(vkAllocateCommandBuffers(gpu.device, allocate, handle), "vkAllocateCommandBuffers");
            compute = new VkCommandBuffer(handle.get(0), gpu.device);
            allocate(1 << 13, 1 << 8);
        }

        void allocate(int jobs, int batches) {
            destroyBuffers();
            capacity = jobs;
            batchCapacity = batches;
            this.jobs = new GpuBuffer(gpu, (long) jobs * JOB_SIZE, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, GpuBuffer.Memory.UPLOAD);
            this.batches = new GpuBuffer(gpu, (long) batches * BATCH_SIZE, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, GpuBuffer.Memory.UPLOAD);
            draws = new GpuBuffer(gpu, (long) jobs * Uniforms.DRAW_SIZE,
                    VK_BUFFER_USAGE_STORAGE_BUFFER_BIT | VK_BUFFER_USAGE_VERTEX_BUFFER_BIT, GpuBuffer.Memory.VIDEO);
            commands = new GpuBuffer(gpu, (long) jobs * COMMANDS_PER_JOB * COMMAND_SIZE,
                    VK_BUFFER_USAGE_STORAGE_BUFFER_BIT | VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT, GpuBuffer.Memory.VIDEO);
            setTable = null;
        }

        void destroyBuffers() {
            if (jobs != null) {
                jobs.destroy(gpu);
                batches.destroy(gpu);
                draws.destroy(gpu);
                commands.destroy(gpu);
            }
        }
    }

    private final Device gpu;
    /** Defers a destruction until no frame in flight can use what it destroys. */
    private final Consumer<Runnable> later;
    private final long setLayout;
    private final long pipelineLayout;
    private final long pipeline;
    private final long pool;
    private final Frame[] frames = new Frame[Renderer.FRAMES];
    private Frame frame;

    private GpuBuffer table;
    private int tableCapacity;
    private int tableUsed;
    private int[] freeSlots = new int[256];
    private int freeCount;

    SectionDraws(Device gpu, long shader, Consumer<Runnable> later) {
        this.gpu = gpu;
        this.later = later;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorSetLayoutBinding.Buffer bindings = VkDescriptorSetLayoutBinding.calloc(5, stack);
            for (int i = 0; i < 5; i++) {
                bindings.get(i).binding(i).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(1)
                        .stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
            }
            LongBuffer created = stack.mallocLong(1);
            Device.check(vkCreateDescriptorSetLayout(gpu.device, VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default()
                    .pBindings(bindings), null, created), "vkCreateDescriptorSetLayout");
            setLayout = created.get(0);
            VkPushConstantRange.Buffer push = VkPushConstantRange.calloc(1, stack);
            push.get(0).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT).offset(0).size(8);
            Device.check(vkCreatePipelineLayout(gpu.device, VkPipelineLayoutCreateInfo.calloc(stack).sType$Default()
                    .pSetLayouts(stack.longs(setLayout)).pPushConstantRanges(push), null, created), "vkCreatePipelineLayout");
            pipelineLayout = created.get(0);
            VkComputePipelineCreateInfo.Buffer info = VkComputePipelineCreateInfo.calloc(1, stack);
            info.get(0).sType$Default().layout(pipelineLayout).stage().sType$Default().stage(VK_SHADER_STAGE_COMPUTE_BIT)
                    .module(shader).pName(stack.UTF8("main"));
            Device.check(vkCreateComputePipelines(gpu.device, VK_NULL_HANDLE, info, null, created), "vkCreateComputePipelines");
            pipeline = created.get(0);
            VkDescriptorPoolSize.Buffer sizes = VkDescriptorPoolSize.calloc(1, stack);
            sizes.get(0).type(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(5 * Renderer.FRAMES);
            Device.check(vkCreateDescriptorPool(gpu.device, VkDescriptorPoolCreateInfo.calloc(stack).sType$Default()
                    .maxSets(Renderer.FRAMES).pPoolSizes(sizes), null, created), "vkCreateDescriptorPool");
            pool = created.get(0);
            LongBuffer layouts = stack.mallocLong(Renderer.FRAMES);
            for (int i = 0; i < Renderer.FRAMES; i++) {
                layouts.put(i, setLayout);
            }
            LongBuffer sets = stack.mallocLong(Renderer.FRAMES);
            Device.check(vkAllocateDescriptorSets(gpu.device, VkDescriptorSetAllocateInfo.calloc(stack).sType$Default()
                    .descriptorPool(pool).pSetLayouts(layouts), sets), "vkAllocateDescriptorSets");
            for (int i = 0; i < Renderer.FRAMES; i++) {
                frames[i] = new Frame(stack, sets.get(i));
            }
        }
        tableCapacity = 1 << 12;
        table = new GpuBuffer(gpu, (long) tableCapacity * SECTION_SIZE, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, GpuBuffer.Memory.UPLOAD);
        frame = frames[0];
    }

    // ------------------------------------------------------------------------------------------------ the table

    /**
     * A section's record: its list's matrix ({@code local}, affine), its first vertex in the compact terrain buffer, its
     * draw's attribute bits, and its groups ({@code counts} and {@code planes}, or null: then all {@code vertices} are
     * one group, always drawn). Its slot.
     */
    int add(float[] local, int firstVertex, int attributes, int[] counts, float[] planes, int vertices) {
        int slot;
        if (freeCount > 0) {
            slot = freeSlots[--freeCount];
        } else {
            if (tableUsed == tableCapacity) {
                grow();
            }
            slot = tableUsed++;
        }
        long a = table.address + (long) slot * SECTION_SIZE;
        for (int column = 0; column < 4; column++) {
            memPutFloat(a + column * 16L, local[column * 4]);
            memPutFloat(a + column * 16L + 4, local[column * 4 + 1]);
            memPutFloat(a + column * 16L + 8, local[column * 4 + 2]);
            memPutFloat(a + column * 16L + 12, 0f);
        }
        for (int i = 0; i < 6; i++) {
            memPutFloat(a + 64 + i * 4L, counts == null ? 0f : planes[i]);
        }
        memPutInt(a + 88, firstVertex);
        memPutInt(a + 92, attributes);
        for (int group = 0; group < 8; group++) {
            int count = counts == null ? (group == 6 ? vertices : 0) : group < 7 ? counts[group] : 0;
            memPutInt(a + 96 + group * 4L, count);
        }
        return slot;
    }

    /** The slot is free again: only once no frame in flight has a job for it. */
    void release(int slot) {
        if (freeCount == freeSlots.length) {
            freeSlots = java.util.Arrays.copyOf(freeSlots, freeCount * 2);
        }
        freeSlots[freeCount++] = slot;
    }

    /** A table twice the size, with the records copied over; the old one goes once no frame in flight reads it. */
    private void grow() {
        GpuBuffer old = table;
        tableCapacity *= 2;
        table = new GpuBuffer(gpu, (long) tableCapacity * SECTION_SIZE, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, GpuBuffer.Memory.UPLOAD);
        memCopy(old.address, table.address, (long) tableUsed * SECTION_SIZE);
        later.accept(() -> old.destroy(gpu));
    }

    // ------------------------------------------------------------------------------------------------ frames

    /** A frame starts on frame slot {@code slot}, whose last frame the GPU has finished. */
    void frameStarted(int slot) {
        frame = frames[slot];
        if (frame.full) {
            frame.full = false;
            frame.allocate(frame.jobCount >= frame.capacity ? frame.capacity * 2 : frame.capacity,
                    frame.batchCount >= frame.batchCapacity ? frame.batchCapacity * 2 : frame.batchCapacity);
        }
        frame.jobCount = 0;
        frame.batchCount = 0;
        frame.dispatched = 0;
    }

    /** A batch's shared data: the current colour, lightmap coordinate and flags. Its index, or -1 when full. */
    int batch(float[] color, float s, float t, int flags) {
        Frame f = frame;
        if (f.batchCount == f.batchCapacity) {
            f.full = true;
            return -1;
        }
        long a = f.batches.address + (long) f.batchCount * BATCH_SIZE;
        memPutFloat(a, color[0]);
        memPutFloat(a + 4, color[1]);
        memPutFloat(a + 8, color[2]);
        memPutFloat(a + 12, color[3]);
        memPutFloat(a + 16, s);
        memPutFloat(a + 20, t);
        memPutInt(a + 24, flags);
        memPutInt(a + 28, 0);
        return f.batchCount++;
    }

    /** A section drawn at {@code modelview}: the job's index (its draw data's and commands'), or -1 when full. */
    int job(float[] modelview, int section, int batch) {
        Frame f = frame;
        if (f.jobCount == f.capacity) {
            f.full = true;
            return -1;
        }
        long a = f.jobs.address + (long) f.jobCount * JOB_SIZE;
        for (int i = 0; i < 16; i++) {
            memPutFloat(a + i * 4L, modelview[i]);
        }
        memPutInt(a + 64, section);
        memPutInt(a + 68, batch);
        memPutLong(a + 72, 0L);
        return f.jobCount++;
    }

    /** The buffer the jobs' draw data is read from (vertex binding 1, an instance per job). */
    long draws() {
        return frame.draws.handle;
    }

    /** The buffer of the jobs' indirect commands, {@link #COMMANDS_PER_JOB} each from job 0. */
    long commands() {
        return frame.commands.handle;
    }

    /**
     * The command buffer that works out the jobs since the last submit, to submit before the frame's; null if there are
     * none. Where {@code queryPool} isn't null, it writes the time it starts at {@code query} there.
     */
    VkCommandBuffer record(long queryPool, int query) {
        Frame f = frame;
        int count = f.jobCount - f.dispatched;
        if (count <= 0) {
            return null;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            if (f.setTable != table) {
                VkDescriptorBufferInfo.Buffer infos = VkDescriptorBufferInfo.calloc(5, stack);
                GpuBuffer[] buffers = {table, f.jobs, f.batches, f.draws, f.commands};
                VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(5, stack);
                for (int i = 0; i < 5; i++) {
                    infos.get(i).buffer(buffers[i].handle).offset(0).range(VK_WHOLE_SIZE);
                    writes.get(i).sType$Default().dstSet(f.set).dstBinding(i).descriptorCount(1)
                            .descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).pBufferInfo(VkDescriptorBufferInfo.create(infos.address(i), 1));
                }
                vkUpdateDescriptorSets(gpu.device, writes, null);
                f.setTable = table;
            }
            VkCommandBuffer cmd = f.compute;
            vkResetCommandBuffer(cmd, 0);
            Device.check(vkBeginCommandBuffer(cmd, VkCommandBufferBeginInfo.calloc(stack).sType$Default()
                    .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)), "vkBeginCommandBuffer");
            if (queryPool != VK_NULL_HANDLE) {
                vkCmdResetQueryPool(cmd, queryPool, query, 1);
                vkCmdWriteTimestamp(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, queryPool, query);
            }
            vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline);
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, pipelineLayout, 0, stack.longs(f.set), null);
            vkCmdPushConstants(cmd, pipelineLayout, VK_SHADER_STAGE_COMPUTE_BIT, 0, stack.ints(f.dispatched, count));
            vkCmdDispatch(cmd, (count + GROUP - 1) / GROUP, 1, 1);
            Device.check(vkEndCommandBuffer(cmd), "vkEndCommandBuffer");
            f.dispatched = f.jobCount;
            return cmd;
        }
    }

    /**
     * At the start of each of the frame's command buffers: the draws wait for the compute shader that wrote their data
     * and commands, submitted just before.
     */
    static void barrier(VkCommandBuffer cmd) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkMemoryBarrier.Buffer barrier = VkMemoryBarrier.calloc(1, stack);
            barrier.get(0).sType$Default().srcAccessMask(VK_ACCESS_SHADER_WRITE_BIT)
                    .dstAccessMask(VK_ACCESS_INDIRECT_COMMAND_READ_BIT | VK_ACCESS_VERTEX_ATTRIBUTE_READ_BIT);
            vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                    VK_PIPELINE_STAGE_DRAW_INDIRECT_BIT | VK_PIPELINE_STAGE_VERTEX_INPUT_BIT, 0, barrier, null, null);
        }
    }

    void destroy() {
        for (Frame f : frames) {
            f.destroyBuffers();
        }
        table.destroy(gpu);
        vkDestroyDescriptorPool(gpu.device, pool, null);
        vkDestroyPipeline(gpu.device, pipeline, null);
        vkDestroyPipelineLayout(gpu.device, pipelineLayout, null);
        vkDestroyDescriptorSetLayout(gpu.device, setLayout, null);
    }
}
