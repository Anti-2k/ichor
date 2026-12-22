package dev.lich.ichor.vk;

import dev.lich.ichor.Config;
import dev.lich.ichor.lwjgl.vulkan.VK;
import dev.lich.ichor.lwjgl.vulkan.VkApplicationInfo;
import dev.lich.ichor.lwjgl.vulkan.VkCommandPoolCreateInfo;
import dev.lich.ichor.lwjgl.vulkan.VkDevice;
import dev.lich.ichor.lwjgl.vulkan.VkDeviceCreateInfo;
import dev.lich.ichor.lwjgl.vulkan.VkDeviceQueueCreateInfo;
import dev.lich.ichor.lwjgl.vulkan.VkExtensionProperties;
import dev.lich.ichor.lwjgl.vulkan.VkFormatProperties;
import dev.lich.ichor.lwjgl.vulkan.VkInstance;
import dev.lich.ichor.lwjgl.vulkan.VkInstanceCreateInfo;
import dev.lich.ichor.lwjgl.vulkan.VkMemoryAllocateInfo;
import dev.lich.ichor.lwjgl.vulkan.VkMemoryRequirements;
import dev.lich.ichor.lwjgl.vulkan.VkPhysicalDevice;
import dev.lich.ichor.lwjgl.vulkan.VkPhysicalDeviceFeatures;
import dev.lich.ichor.lwjgl.vulkan.VkPhysicalDeviceMemoryProperties;
import dev.lich.ichor.lwjgl.vulkan.VkPhysicalDeviceProperties;
import dev.lich.ichor.lwjgl.vulkan.VkQueue;
import dev.lich.ichor.lwjgl.vulkan.VkQueueFamilyProperties;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.Configuration;
import org.lwjgl.system.JNI;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static dev.lich.ichor.lwjgl.vulkan.KHRSurface.vkDestroySurfaceKHR;
import static dev.lich.ichor.lwjgl.vulkan.KHRSurface.vkGetPhysicalDeviceSurfaceSupportKHR;
import static dev.lich.ichor.lwjgl.vulkan.VK10.*;

/**
 * The Vulkan instance, the window's surface, the GPU and the logical device, with one queue that both draws
 * and presents. Only Vulkan 1.0 and {@code VK_KHR_swapchain} are required.
 */
public final class Device {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    /** How much mappable video memory makes it worth using for vertex data (see {@link #uploadMemoryType}). */
    private static final long MAPPABLE_VIDEO_MEMORY = 1L << 30;

    public final VkInstance instance;
    public final long surface;
    public final VkPhysicalDevice physical;
    public final VkDevice device;
    public final VkQueue queue;
    public final int queueFamily;
    public final long commandPool;
    public final String name;
    public final String driver;

    public final boolean anisotropy;
    public final float maxAnisotropy;
    public final boolean wideLines;
    public final float maxLineWidth;
    public final boolean logicOp;
    public final boolean fillModeNonSolid;
    /** Many draws in one indirect call, each with its own first instance: what batching draws needs. */
    public final boolean multiDraw;
    /** Each colour attachment blended its own way: shader packs mix integer buffers with others. */
    public final boolean independentBlend;
    /** Programs of every kind can write images and buffers, as shader packs' do, and there are compute shaders. */
    public final boolean storage;
    /** The PCI id of the GPU's maker. */
    public final int vendorId;
    /** Draws one indirect call may make. */
    public final int maxDrawIndirectCount;
    /** The queue runs compute shaders too (chunk sections' draws are worked out by one, see {@link SectionDraws}). */
    public final boolean compute;
    /** Nanoseconds per timestamp tick, or 0 where the queue has no timestamps. */
    public final float timestampPeriod;
    public final int maxTextureSize;
    /** The sample counts an attachment pair of ours can have ({@code VK_SAMPLE_COUNT_*} bits), for MSAA. */
    public final int sampleCounts;
    public final int uniformAlignment;
    public final int depthFormat;
    public final boolean depthHasStencil;

    private final VkPhysicalDeviceMemoryProperties memoryProperties;

    public Device(long window) {
        loadVulkan();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            instance = createInstance(stack);
            surface = createSurface(stack, window);
            physical = pickPhysicalDevice(stack);

            VkPhysicalDeviceProperties properties = VkPhysicalDeviceProperties.calloc(stack);
            vkGetPhysicalDeviceProperties(physical, properties);
            name = properties.deviceNameString();
            int api = properties.apiVersion();
            driver = "Vulkan " + VK_VERSION_MAJOR(api) + "." + VK_VERSION_MINOR(api) + "." + VK_VERSION_PATCH(api);
            maxTextureSize = properties.limits().maxImageDimension2D();
            sampleCounts = properties.limits().framebufferColorSampleCounts() & properties.limits().framebufferDepthSampleCounts();
            uniformAlignment = (int) Math.max(16, properties.limits().minUniformBufferOffsetAlignment());

            VkPhysicalDeviceFeatures supported = VkPhysicalDeviceFeatures.calloc(stack);
            vkGetPhysicalDeviceFeatures(physical, supported);
            anisotropy = supported.samplerAnisotropy();
            maxAnisotropy = anisotropy ? properties.limits().maxSamplerAnisotropy() : 1f;
            wideLines = supported.wideLines();
            maxLineWidth = wideLines ? properties.limits().lineWidthRange(1) : 1f;
            logicOp = supported.logicOp();
            fillModeNonSolid = supported.fillModeNonSolid();
            independentBlend = supported.independentBlend();
            vendorId = properties.vendorID();
            multiDraw = supported.multiDrawIndirect() && supported.drawIndirectFirstInstance();
            maxDrawIndirectCount = (int) Math.min(Integer.MAX_VALUE, properties.limits().maxDrawIndirectCount() & 0xFFFFFFFFL);

            queueFamily = queueFamily(stack, physical);
            IntBuffer familyCount = stack.mallocInt(1);
            vkGetPhysicalDeviceQueueFamilyProperties(physical, familyCount, null);
            VkQueueFamilyProperties.Buffer families = VkQueueFamilyProperties.malloc(familyCount.get(0), stack);
            vkGetPhysicalDeviceQueueFamilyProperties(physical, familyCount, families);
            compute = (families.get(queueFamily).queueFlags() & VK_QUEUE_COMPUTE_BIT) != 0;
            storage = compute && supported.vertexPipelineStoresAndAtomics() && supported.fragmentStoresAndAtomics()
                    && supported.shaderStorageImageWriteWithoutFormat() && supported.shaderStorageImageExtendedFormats();
            timestampPeriod = families.get(queueFamily).timestampValidBits() > 0 ? properties.limits().timestampPeriod() : 0f;
            VkDeviceQueueCreateInfo.Buffer queues = VkDeviceQueueCreateInfo.calloc(1, stack);
            queues.get(0).sType$Default().queueFamilyIndex(queueFamily).pQueuePriorities(stack.floats(1f));
            VkPhysicalDeviceFeatures enabled = VkPhysicalDeviceFeatures.calloc(stack)
                    .samplerAnisotropy(anisotropy).wideLines(wideLines).logicOp(logicOp).fillModeNonSolid(fillModeNonSolid)
                    .independentBlend(independentBlend).multiDrawIndirect(multiDraw).drawIndirectFirstInstance(multiDraw)
                    .vertexPipelineStoresAndAtomics(storage).fragmentStoresAndAtomics(storage)
                    .shaderStorageImageWriteWithoutFormat(storage).shaderStorageImageExtendedFormats(storage);
            List<String> extensions = List.of("VK_KHR_swapchain");
            VkDeviceCreateInfo info = VkDeviceCreateInfo.calloc(stack).sType$Default()
                    .pQueueCreateInfos(queues).pEnabledFeatures(enabled).ppEnabledExtensionNames(strings(stack, extensions));
            PointerBuffer handle = stack.mallocPointer(1);
            check(vkCreateDevice(physical, info, null, handle), "vkCreateDevice");
            device = new VkDevice(handle.get(0), physical, info);

            vkGetDeviceQueue(device, queueFamily, 0, handle);
            queue = new VkQueue(handle.get(0), device);

            VkCommandPoolCreateInfo pool = VkCommandPoolCreateInfo.calloc(stack).sType$Default()
                    .flags(VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT).queueFamilyIndex(queueFamily);
            LongBuffer poolHandle = stack.mallocLong(1);
            check(vkCreateCommandPool(device, pool, null, poolHandle), "vkCreateCommandPool");
            commandPool = poolHandle.get(0);

            memoryProperties = VkPhysicalDeviceMemoryProperties.malloc();
            vkGetPhysicalDeviceMemoryProperties(physical, memoryProperties);

            int depth = 0;
            for (int format : new int[]{VK_FORMAT_D24_UNORM_S8_UINT, VK_FORMAT_D32_SFLOAT_S8_UINT, VK_FORMAT_D32_SFLOAT}) {
                if ((formatFeatures(format, false) & VK_FORMAT_FEATURE_DEPTH_STENCIL_ATTACHMENT_BIT) != 0) {
                    depth = format;
                    break;
                }
            }
            if (depth == 0) {
                throw new IllegalStateException(name + " has no usable depth buffer format");
            }
            depthFormat = depth;
            depthHasStencil = depth != VK_FORMAT_D32_SFLOAT;
        }
        LOG.info("Ichor: {} ({}); vertex data in {} memory", name, driver,
                uploadMemoryType(-1) >= 0 ? "video" : "system");
    }

    /**
     * Before the window exists: whether Vulkan loads and lists a GPU. Returns what's wrong, or {@code null}, so
     * the game can stay on OpenGL instead of failing once its window has no OpenGL context.
     */
    public static String probe() {
        try {
            loadVulkan();
        } catch (RuntimeException | LinkageError e) {
            return e.getMessage();
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkApplicationInfo application = VkApplicationInfo.calloc(stack).sType$Default().apiVersion(VK_API_VERSION_1_0);
            VkInstanceCreateInfo info = VkInstanceCreateInfo.calloc(stack).sType$Default().pApplicationInfo(application);
            PointerBuffer handle = stack.mallocPointer(1);
            int result = vkCreateInstance(info, null, handle);
            if (result != VK_SUCCESS) {
                return "vkCreateInstance failed (" + result + ")";
            }
            VkInstance instance = new VkInstance(handle.get(0), info);
            try {
                IntBuffer count = stack.callocInt(1);
                vkEnumeratePhysicalDevices(instance, count, null);
                return count.get(0) == 0 ? "Vulkan lists no GPU" : null;
            } finally {
                vkDestroyInstance(instance, null);
            }
        } catch (RuntimeException | LinkageError e) {
            return e.toString();
        }
    }

    /** Loads the system's Vulkan, or the library {@code -Dichor.vulkanLibrary} names. */
    private static void loadVulkan() {
        String library = Config.VULKAN_LIBRARY;
        if (library != null) {
            Configuration.VULKAN_LIBRARY_NAME.set(library);
        }
        try {
            // Loads the library through VK's static initializer; does nothing if it's already there.
            VK.getFunctionProvider();
        } catch (IllegalStateException | UnsatisfiedLinkError e) {
            throw new IllegalStateException("No Vulkan on this system: update the graphics driver"
                    + (library == null ? "" : " (tried " + library + ")"), e);
        }
    }

    private static VkInstance createInstance(MemoryStack stack) {
        // GLFW's Vulkan functions by address: LWJGL's GLFWVulkan names org.lwjgl.vulkan classes, which aren't there.
        long required = GLFW.getLibrary().getFunctionAddress("glfwGetRequiredInstanceExtensions");
        IntBuffer count = stack.callocInt(1);
        long names = JNI.invokePP(MemoryUtil.memAddress(count), required);
        if (names == 0) {
            throw new IllegalStateException("GLFW found no Vulkan to create a window surface with");
        }
        List<String> extensions = new ArrayList<>();
        for (int i = 0; i < count.get(0); i++) {
            extensions.add(MemoryUtil.memASCII(MemoryUtil.memGetAddress(names + (long) i * org.lwjgl.system.Pointer.POINTER_SIZE)));
        }
        VkApplicationInfo application = VkApplicationInfo.calloc(stack).sType$Default()
                .pApplicationName(stack.UTF8("Minecraft")).pEngineName(stack.UTF8("Ichor"))
                .apiVersion(VK_API_VERSION_1_0);
        VkInstanceCreateInfo info = VkInstanceCreateInfo.calloc(stack).sType$Default()
                .pApplicationInfo(application).ppEnabledExtensionNames(strings(stack, extensions));
        PointerBuffer handle = stack.mallocPointer(1);
        check(vkCreateInstance(info, null, handle), "vkCreateInstance");
        return new VkInstance(handle.get(0), info);
    }

    private long createSurface(MemoryStack stack, long window) {
        long create = GLFW.getLibrary().getFunctionAddress("glfwCreateWindowSurface");
        LongBuffer handle = stack.mallocLong(1);
        check(JNI.invokePPPPI(instance.address(), window, 0L, MemoryUtil.memAddress(handle), create), "glfwCreateWindowSurface");
        return handle.get(0);
    }

    /** The GPU that can present to the window: the one {@code -Dichor.device} names, else a discrete one first. */
    private VkPhysicalDevice pickPhysicalDevice(MemoryStack stack) {
        IntBuffer count = stack.mallocInt(1);
        check(vkEnumeratePhysicalDevices(instance, count, null), "vkEnumeratePhysicalDevices");
        PointerBuffer handles = stack.mallocPointer(count.get(0));
        check(vkEnumeratePhysicalDevices(instance, count, handles), "vkEnumeratePhysicalDevices");
        VkPhysicalDevice best = null;
        int bestScore = -1;
        List<String> seen = new ArrayList<>();
        VkPhysicalDeviceProperties properties = VkPhysicalDeviceProperties.calloc(stack);
        for (int i = 0; i < handles.capacity(); i++) {
            VkPhysicalDevice candidate = new VkPhysicalDevice(handles.get(i), instance);
            vkGetPhysicalDeviceProperties(candidate, properties);
            String deviceName = properties.deviceNameString();
            seen.add(deviceName);
            if (queueFamily(stack, candidate) < 0 || !deviceExtensions(stack, candidate).contains("VK_KHR_swapchain")) {
                continue;
            }
            int score = switch (properties.deviceType()) {
                case VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU -> 3;
                case VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU -> 2;
                case VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU -> 1;
                default -> 0;
            };
            String wanted = Config.DEVICE;
            if (wanted != null && (wanted.equals(Integer.toString(i))
                    || deviceName.toLowerCase(Locale.ROOT).contains(wanted.toLowerCase(Locale.ROOT)))) {
                score = 10;
            }
            if (score > bestScore) {
                best = candidate;
                bestScore = score;
            }
        }
        if (best == null) {
            throw new IllegalStateException("No GPU here can draw to the window with Vulkan (found: " + seen + ")");
        }
        return best;
    }

    /** The first queue family that draws and presents to the surface, or -1. */
    private int queueFamily(MemoryStack stack, VkPhysicalDevice candidate) {
        IntBuffer count = stack.mallocInt(1);
        vkGetPhysicalDeviceQueueFamilyProperties(candidate, count, null);
        VkQueueFamilyProperties.Buffer families = VkQueueFamilyProperties.malloc(count.get(0), stack);
        vkGetPhysicalDeviceQueueFamilyProperties(candidate, count, families);
        IntBuffer presents = stack.mallocInt(1);
        for (int i = 0; i < families.capacity(); i++) {
            if ((families.get(i).queueFlags() & VK_QUEUE_GRAPHICS_BIT) == 0) {
                continue;
            }
            if (vkGetPhysicalDeviceSurfaceSupportKHR(candidate, i, surface, presents) == VK_SUCCESS && presents.get(0) == VK_TRUE) {
                return i;
            }
        }
        return -1;
    }

    private static Set<String> deviceExtensions(MemoryStack stack, VkPhysicalDevice candidate) {
        IntBuffer count = stack.mallocInt(1);
        Set<String> names = new HashSet<>();
        if (vkEnumerateDeviceExtensionProperties(candidate, (ByteBuffer) null, count, null) != VK_SUCCESS || count.get(0) == 0) {
            return names;
        }
        VkExtensionProperties.Buffer properties = VkExtensionProperties.malloc(count.get(0));
        try {
            vkEnumerateDeviceExtensionProperties(candidate, (ByteBuffer) null, count, properties);
            for (int i = 0; i < count.get(0); i++) {
                names.add(properties.get(i).extensionNameString());
            }
        } finally {
            properties.free();
        }
        return names;
    }

    private static PointerBuffer strings(MemoryStack stack, List<String> values) {
        PointerBuffer pointers = stack.mallocPointer(values.size());
        for (String value : values) {
            pointers.put(stack.UTF8(value));
        }
        return pointers.flip();
    }

    /** The format's features as a sampled or attached image ({@code buffer} false) or as vertex data. */
    public int formatFeatures(int format, boolean buffer) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkFormatProperties properties = VkFormatProperties.malloc(stack);
            vkGetPhysicalDeviceFormatProperties(physical, format, properties);
            return buffer ? properties.bufferFeatures() : properties.optimalTilingFeatures();
        }
    }

    /** The memory type among {@code typeBits} that has all of {@code flags}, or -1. */
    public int memoryType(int typeBits, int flags) {
        for (int i = 0; i < memoryProperties.memoryTypeCount(); i++) {
            if ((typeBits & (1 << i)) != 0 && (memoryProperties.memoryTypes(i).propertyFlags() & flags) == flags) {
                return i;
            }
        }
        return -1;
    }

    /** Allocates memory for {@code requirements} with {@code flags}, falling back to {@code fallbackFlags}. */
    public long allocate(VkMemoryRequirements requirements, int flags, int fallbackFlags) {
        int type = memoryType(requirements.memoryTypeBits(), flags);
        if (type < 0) {
            type = memoryType(requirements.memoryTypeBits(), fallbackFlags);
        }
        if (type < 0) {
            throw new IllegalStateException("No memory type for flags " + flags);
        }
        return allocate(requirements.size(), type);
    }

    /**
     * Memory for a buffer the CPU writes and the GPU reads (see {@link GpuBuffer.Memory#UPLOAD}): the
     * {@link #uploadMemoryType} if there is one and it still has room, otherwise host-visible system memory.
     */
    long allocateUpload(VkMemoryRequirements requirements) {
        int host = VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
        int type = uploadMemoryType(requirements.memoryTypeBits());
        if (type >= 0) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkMemoryAllocateInfo info = VkMemoryAllocateInfo.calloc(stack).sType$Default()
                        .allocationSize(requirements.size()).memoryTypeIndex(type);
                LongBuffer handle = stack.mallocLong(1);
                int result = vkAllocateMemory(device, info, null, handle);
                if (result == VK_SUCCESS) {
                    return handle.get(0);
                }
                if (result != VK_ERROR_OUT_OF_DEVICE_MEMORY) {
                    check(result, "vkAllocateMemory (" + requirements.size() + " bytes)");
                }
            }
        }
        return allocate(requirements, host, host);
    }

    /**
     * Video memory the CPU can map, if the device has at least {@link #MAPPABLE_VIDEO_MEMORY} of it: with resizable
     * BAR all of a discrete GPU's memory, and on integrated GPUs the shared memory. Without resizable BAR only a
     * 256 MiB window is mappable, which the driver needs too, so it is left alone. -1 if there is none.
     */
    int uploadMemoryType(int typeBits) {
        int flags = VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT | VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
        for (int i = 0; i < memoryProperties.memoryTypeCount(); i++) {
            int properties = memoryProperties.memoryTypes(i).propertyFlags();
            long heap = memoryProperties.memoryHeaps(memoryProperties.memoryTypes(i).heapIndex()).size();
            if ((typeBits & (1 << i)) != 0 && (properties & flags) == flags && heap >= MAPPABLE_VIDEO_MEMORY) {
                return i;
            }
        }
        return -1;
    }

    public long allocate(long size, int memoryType) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkMemoryAllocateInfo info = VkMemoryAllocateInfo.calloc(stack).sType$Default().allocationSize(size).memoryTypeIndex(memoryType);
            LongBuffer handle = stack.mallocLong(1);
            check(vkAllocateMemory(device, info, null, handle), "vkAllocateMemory (" + size + " bytes)");
            return handle.get(0);
        }
    }

    public void destroy() {
        vkDestroyCommandPool(device, commandPool, null);
        vkDestroyDevice(device, null);
        vkDestroySurfaceKHR(instance, surface, null);
        vkDestroyInstance(instance, null);
        memoryProperties.free();
    }

    public static void check(int result, String what) {
        if (result < 0) {
            throw new IllegalStateException(what + " failed: " + describe(result));
        }
    }

    private static String describe(int result) {
        return switch (result) {
            case VK_ERROR_OUT_OF_HOST_MEMORY -> "out of memory";
            case VK_ERROR_OUT_OF_DEVICE_MEMORY -> "out of video memory";
            case VK_ERROR_INITIALIZATION_FAILED -> "initialization failed";
            case VK_ERROR_DEVICE_LOST -> "the GPU was reset or removed (device lost)";
            case VK_ERROR_EXTENSION_NOT_PRESENT -> "a required extension is missing";
            case VK_ERROR_FEATURE_NOT_PRESENT -> "a required feature is missing";
            case VK_ERROR_INCOMPATIBLE_DRIVER -> "the driver doesn't support Vulkan 1.0";
            case VK_ERROR_TOO_MANY_OBJECTS -> "too many objects";
            case VK_ERROR_FORMAT_NOT_SUPPORTED -> "format not supported";
            case -1000000000 -> "the window surface is gone";
            case -1000000001 -> "the window is in use by another graphics API";
            case -1000001004 -> "the swapchain is out of date";
            default -> "error " + result;
        };
    }
}
