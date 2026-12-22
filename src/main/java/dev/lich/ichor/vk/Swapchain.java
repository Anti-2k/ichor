package dev.lich.ichor.vk;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.lwjgl.vulkan.VkExtent2D;
import dev.lich.ichor.lwjgl.vulkan.VkSurfaceCapabilitiesKHR;
import dev.lich.ichor.lwjgl.vulkan.VkSurfaceFormatKHR;
import dev.lich.ichor.lwjgl.vulkan.VkSwapchainCreateInfoKHR;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryStack;

import java.nio.IntBuffer;
import java.nio.LongBuffer;

import static dev.lich.ichor.lwjgl.vulkan.KHRSurface.*;
import static dev.lich.ichor.lwjgl.vulkan.KHRSwapchain.*;
import static dev.lich.ichor.lwjgl.vulkan.VK10.*;

/**
 * The window's swapchain. The game's frame is drawn into an image of the renderer's own and copied here at
 * the end, so the swapchain images are only ever the target of that copy.
 */
final class Swapchain {
    private final Device gpu;
    private final long window;
    long handle;
    long[] images = new long[0];
    int format;
    int width;
    int height;
    /** The present mode it was made with: {@code vsync} as asked. */
    boolean vsync;

    Swapchain(Device gpu, long window) {
        this.gpu = gpu;
        this.window = window;
    }

    /** False while the window has no area (minimized): there is nothing to present to. */
    boolean isUsable() {
        return handle != 0;
    }

    /** (Re)creates the swapchain for the window's current size. The device must be idle. */
    void create(boolean wantVsync) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkSurfaceCapabilitiesKHR capabilities = VkSurfaceCapabilitiesKHR.malloc(stack);
            Device.check(vkGetPhysicalDeviceSurfaceCapabilitiesKHR(gpu.physical, gpu.surface, capabilities), "surface capabilities");

            int[] fbWidth = new int[1];
            int[] fbHeight = new int[1];
            GLFW.glfwGetFramebufferSize(window, fbWidth, fbHeight);
            VkExtent2D current = capabilities.currentExtent();
            int newWidth = current.width() != 0xFFFFFFFF ? current.width()
                    : clamp(fbWidth[0], capabilities.minImageExtent().width(), capabilities.maxImageExtent().width());
            int newHeight = current.height() != 0xFFFFFFFF ? current.height()
                    : clamp(fbHeight[0], capabilities.minImageExtent().height(), capabilities.maxImageExtent().height());
            long old = handle;
            if (newWidth <= 0 || newHeight <= 0) {
                destroy();
                return;
            }

            IntBuffer count = stack.mallocInt(1);
            vkGetPhysicalDeviceSurfaceFormatsKHR(gpu.physical, gpu.surface, count, null);
            VkSurfaceFormatKHR.Buffer formats = VkSurfaceFormatKHR.malloc(count.get(0), stack);
            vkGetPhysicalDeviceSurfaceFormatsKHR(gpu.physical, gpu.surface, count, formats);
            // The game's colors are already display values: a UNORM format shows them unchanged.
            VkSurfaceFormatKHR chosen = formats.get(0);
            for (int i = 0; i < formats.capacity(); i++) {
                VkSurfaceFormatKHR candidate = formats.get(i);
                if (candidate.colorSpace() == VK_COLOR_SPACE_SRGB_NONLINEAR_KHR
                        && (candidate.format() == VK_FORMAT_B8G8R8A8_UNORM || candidate.format() == VK_FORMAT_R8G8B8A8_UNORM)) {
                    chosen = candidate;
                    break;
                }
            }

            vkGetPhysicalDeviceSurfacePresentModesKHR(gpu.physical, gpu.surface, count, null);
            IntBuffer modes = stack.mallocInt(count.get(0));
            vkGetPhysicalDeviceSurfacePresentModesKHR(gpu.physical, gpu.surface, count, modes);
            int presentMode = VK_PRESENT_MODE_FIFO_KHR;
            if (!wantVsync) {
                // Uncapped: tearing if the driver has it, else the newest finished frame at each refresh.
                boolean immediate = false;
                boolean mailbox = false;
                for (int i = 0; i < modes.capacity(); i++) {
                    immediate |= modes.get(i) == VK_PRESENT_MODE_IMMEDIATE_KHR;
                    mailbox |= modes.get(i) == VK_PRESENT_MODE_MAILBOX_KHR;
                }
                boolean preferMailbox = Options.UNCAPPED.get() == Options.Uncapped.MAILBOX;
                presentMode = preferMailbox && mailbox ? VK_PRESENT_MODE_MAILBOX_KHR
                        : immediate ? VK_PRESENT_MODE_IMMEDIATE_KHR : mailbox ? VK_PRESENT_MODE_MAILBOX_KHR : VK_PRESENT_MODE_FIFO_KHR;
            }

            if ((capabilities.supportedUsageFlags() & VK_IMAGE_USAGE_TRANSFER_DST_BIT) == 0) {
                throw new IllegalStateException("The window's swapchain can't be copied to (no TRANSFER_DST usage)");
            }
            int imageCount = capabilities.minImageCount() + 1;
            if (capabilities.maxImageCount() > 0) {
                imageCount = Math.min(imageCount, capabilities.maxImageCount());
            }
            int alpha = VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR;
            if ((capabilities.supportedCompositeAlpha() & alpha) == 0) {
                alpha = Integer.lowestOneBit(capabilities.supportedCompositeAlpha());
            }
            VkSwapchainCreateInfoKHR info = VkSwapchainCreateInfoKHR.calloc(stack).sType$Default()
                    .surface(gpu.surface).minImageCount(imageCount)
                    .imageFormat(chosen.format()).imageColorSpace(chosen.colorSpace())
                    .imageArrayLayers(1).imageUsage(VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT)
                    .imageSharingMode(VK_SHARING_MODE_EXCLUSIVE)
                    .preTransform(capabilities.currentTransform()).compositeAlpha(alpha)
                    .presentMode(presentMode).clipped(true).oldSwapchain(old);
            info.imageExtent().set(newWidth, newHeight);
            LongBuffer created = stack.mallocLong(1);
            Device.check(vkCreateSwapchainKHR(gpu.device, info, null, created), "vkCreateSwapchainKHR");
            if (old != 0) {
                vkDestroySwapchainKHR(gpu.device, old, null);
            }
            handle = created.get(0);
            format = chosen.format();
            width = newWidth;
            height = newHeight;
            vsync = wantVsync;

            Device.check(vkGetSwapchainImagesKHR(gpu.device, handle, count, null), "vkGetSwapchainImagesKHR");
            LongBuffer handles = stack.mallocLong(count.get(0));
            Device.check(vkGetSwapchainImagesKHR(gpu.device, handle, count, handles), "vkGetSwapchainImagesKHR");
            images = new long[count.get(0)];
            handles.get(images);
        }
    }

    void destroy() {
        if (handle != 0) {
            vkDestroySwapchainKHR(gpu.device, handle, null);
            handle = 0;
            images = new long[0];
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
