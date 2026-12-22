package dev.lich.ichor.vk;

import dev.lich.ichor.lwjgl.vulkan.VkImageCreateInfo;
import dev.lich.ichor.lwjgl.vulkan.VkImageViewCreateInfo;
import dev.lich.ichor.lwjgl.vulkan.VkMemoryRequirements;
import org.lwjgl.system.MemoryStack;

import java.nio.LongBuffer;

import static dev.lich.ichor.lwjgl.vulkan.VK10.*;

/**
 * A 2D image with all its mip levels and a view of them: a texture (RGBA8, sampled, copied to and from) or one
 * of the renderer's attachments (multisampled with MSAA). A texture lives in {@code SHADER_READ_ONLY_OPTIMAL} between the commands that
 * write it ({@link #rest}).
 */
public final class Image {
    public final int width;
    public final int height;
    public final int levels;
    public final int format;
    final long handle;
    final long view;
    private final ImageMemory.Allocation memory;
    private final ImageMemory pool;
    /** The layout it's in between the commands that write it: {@code GENERAL} for one programs write as an image. */
    int rest = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    /** Whether the frame being recorded has drawn with it (an upload then has to end the render pass). */
    int usedInFrame = -1;

    Image(Device gpu, ImageMemory pool, int width, int height, int levels, int format, int usage, int aspect) {
        this(gpu, pool, width, height, levels, format, usage, aspect, VK_SAMPLE_COUNT_1_BIT);
    }

    /** An attachment with {@code samples} samples a pixel (a {@code VK_SAMPLE_COUNT_*} bit), for MSAA. */
    Image(Device gpu, ImageMemory pool, int width, int height, int levels, int format, int usage, int aspect, int samples) {
        this(gpu, pool, width, height, 0, levels, format, usage, aspect, samples);
    }

    /** A 3D image, one level. */
    static Image volume(Device gpu, ImageMemory pool, int width, int height, int depth, int format, int usage) {
        return new Image(gpu, pool, width, height, depth, 1, format, usage, VK_IMAGE_ASPECT_COLOR_BIT, VK_SAMPLE_COUNT_1_BIT);
    }

    /** A 1D image, one level. */
    static Image line(Device gpu, ImageMemory pool, int width, int format, int usage) {
        return new Image(gpu, pool, width, 1, -1, 1, format, usage, VK_IMAGE_ASPECT_COLOR_BIT, VK_SAMPLE_COUNT_1_BIT);
    }

    /** {@code depth} 0: a 2D image; -1: a 1D one. */
    private Image(Device gpu, ImageMemory pool, int width, int height, int depth, int levels, int format, int usage, int aspect, int samples) {
        this.width = width;
        this.height = height;
        this.levels = levels;
        this.format = format;
        this.pool = pool;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkImageCreateInfo info = VkImageCreateInfo.calloc(stack).sType$Default()
                    .imageType(depth > 0 ? VK_IMAGE_TYPE_3D : depth < 0 ? VK_IMAGE_TYPE_1D : VK_IMAGE_TYPE_2D).format(format).mipLevels(levels).arrayLayers(1)
                    .samples(samples).tiling(VK_IMAGE_TILING_OPTIMAL).usage(usage)
                    .sharingMode(VK_SHARING_MODE_EXCLUSIVE).initialLayout(VK_IMAGE_LAYOUT_UNDEFINED);
            info.extent().set(width, height, Math.max(1, depth));
            LongBuffer created = stack.mallocLong(1);
            Device.check(vkCreateImage(gpu.device, info, null, created), "vkCreateImage (" + width + "x" + height + ")");
            handle = created.get(0);
            VkMemoryRequirements requirements = VkMemoryRequirements.malloc(stack);
            vkGetImageMemoryRequirements(gpu.device, handle, requirements);
            memory = pool.allocate(requirements);
            Device.check(vkBindImageMemory(gpu.device, handle, memory.memory, memory.offset), "vkBindImageMemory");
            VkImageViewCreateInfo viewInfo = VkImageViewCreateInfo.calloc(stack).sType$Default()
                    .image(handle).format(format)
                    .viewType(depth > 0 ? VK_IMAGE_VIEW_TYPE_3D : depth < 0 ? VK_IMAGE_VIEW_TYPE_1D : VK_IMAGE_VIEW_TYPE_2D);
            viewInfo.subresourceRange().aspectMask(aspect).baseMipLevel(0).levelCount(levels).baseArrayLayer(0).layerCount(1);
            Device.check(vkCreateImageView(gpu.device, viewInfo, null, created), "vkCreateImageView");
            view = created.get(0);
        }
    }

    void destroy(Device gpu) {
        vkDestroyImageView(gpu.device, view, null);
        vkDestroyImage(gpu.device, handle, null);
        pool.release(memory);
    }
}
