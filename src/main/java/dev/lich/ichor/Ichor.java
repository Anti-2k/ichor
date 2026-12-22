package dev.lich.ichor;

import dev.lich.api.entrypoint.PreLaunchEntrypoint;
import dev.lich.compat.lwjgl2.display.WindowBackend;
import dev.lich.ichor.gl.GL;
import dev.lich.ichor.options.Options;
import dev.lich.ichor.vk.Device;
import dev.lich.ichor.vk.Renderer;
import net.minecraft.launchwrapper.IClassTransformer;
import net.minecraft.launchwrapper.Launch;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.net.URL;

/**
 * The mod's start: before the window exists, checks that Vulkan works here, then takes the window from OpenGL
 * ({@link Backend}) and sends the game's OpenGL calls to the renderer ({@link GlRedirect}). Without Vulkan, on macOS,
 * or with OpenGL replaced by something the mod doesn't support (OptiFine), the game stays on OpenGL.
 */
public final class Ichor implements PreLaunchEntrypoint {
    private static final Logger LOG = LogManager.getLogger("Ichor");

    @Override
    public void onPreLaunch() {
        DebugWorld.start(Launch.classLoader);
        if (!Config.ENABLED) {
            LOG.info("Ichor is off (-Dichor.enabled=false); the game draws with OpenGL");
            return;
        }
        if (System.getProperty("os.name").startsWith("Mac")) {
            // macOS has no Vulkan of its own, only Metal, which the mod doesn't draw with (yet). Not LWJGL's Platform:
            // this runs before the check that LWJGL 3 is there.
            LOG.info("Ichor doesn't support macOS; the game draws with OpenGL");
            return;
        }
        String optiFine = optiFine();
        if (optiFine != null) {
            LOG.warn("Ichor doesn't support OptiFine ({}); the game draws with OpenGL. Remove OptiFine to draw with Vulkan", optiFine);
            return;
        }
        try {
            Class.forName("org.lwjgl.glfw.GLFW", false, Ichor.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            LOG.warn("Ichor needs the game on LWJGL 3 (Lich's default); it draws with OpenGL");
            return;
        }
        String problem = Device.probe();
        if (problem != null) {
            LOG.warn("Ichor can't use Vulkan here ({}); the game draws with OpenGL", problem);
            return;
        }
        Launch.classLoader.registerTransformer(GlRedirect.class.getName());
        WindowBackend.install(new Backend());
        Options.ANISOTROPY.onChange(Renderer::samplerSettingsChanged);
        Options.MIPMAP_TYPE.onChange(Renderer::samplerSettingsChanged);
        Options.UNCAPPED.onChange(() -> {
            if (GL.renderer != null) {
                GL.renderer.presentSettingsChanged();
            }
        });
        LOG.info("Ichor: the game will draw with Vulkan");
    }

    /**
     * Where OptiFine was found, or {@code null}. OptiFine rewrites the game's renderer (its own chunk rendering, shaders,
     * framebuffers, OpenGL extension checks), which the mod doesn't follow. By {@code preLaunch} every tweaker has run, so
     * under Forge OptiFine's jar is on the class loader and its transformer is registered.
     */
    public static String optiFine() {
        for (IClassTransformer transformer : Launch.classLoader.getTransformers()) {
            if (transformer.getClass().getName().startsWith("optifine.")) {
                return transformer.getClass().getName();
            }
        }
        URL jar = Launch.classLoader.getResource("optifine/OptiFineClassTransformer.class");
        return jar != null ? jar.toString() : null;
    }
}
