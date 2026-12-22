package dev.lich.ichor;

import dev.lich.compat.lwjgl2.display.WindowBackend;
import dev.lich.ichor.gl.GL;
import dev.lich.ichor.gl.State;
import dev.lich.ichor.vk.Renderer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryUtil;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Set;

/** Lich's window under Vulkan: no OpenGL context, the renderer made with the window, frames presented at the swap. */
final class Backend implements WindowBackend {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private long frames;
    /** The game's window, for the {@code minimize} debug command. */
    static long window;

    @Override
    public void windowHints() {
        GLFW.glfwWindowHint(GLFW.GLFW_CLIENT_API, GLFW.GLFW_NO_API);
    }

    @Override
    public void windowCreated(long window) {
        Backend.window = window;
        Renderer renderer = new Renderer(window, GL.state);
        GL.renderer = renderer;
        // OpenGL's initial viewport and scissor box are the window.
        State s = GL.state;
        s.viewportWidth = s.scissorWidth = renderer.width();
        s.viewportHeight = s.scissorHeight = renderer.height();
        s.everythingDirty();
    }

    @Override
    public void swapBuffers(long window) {
        Renderer renderer = GL.renderer;
        if (renderer == null) {
            return;
        }
        frames++;
        if (Config.DUMP_DIRECTORY != null && frames % Config.DUMP_EVERY == 0) {
            dump(renderer);
        }
        renderer.present();
        if (Config.EXIT_AFTER_FRAMES > 0 && frames == Config.EXIT_AFTER_FRAMES) {
            LOG.info("Ichor: {} frames drawn, quitting (-Dichor.debug.exitAfterFrames)", frames);
            DebugWorld.quit();
        }
    }

    @Override
    public void setSwapInterval(int interval) {
        if (GL.renderer != null) {
            GL.renderer.setSwapInterval(interval);
        }
    }

    @Override
    public void windowDestroyed(long window) {
        Renderer renderer = GL.renderer;
        GL.renderer = null;
        if (renderer != null) {
            renderer.destroy();
        }
    }

    @Override
    public Set<String> capabilities() {
        return GL.capabilities();
    }

    private void dump(Renderer renderer) {
        int width = renderer.width();
        int height = renderer.height();
        long pixels = MemoryUtil.nmemAlloc((long) width * height * 4);
        try {
            renderer.readFramebuffer(0, 0, width, height, pixels);
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int v = MemoryUtil.memGetInt(pixels + ((long) y * width + x) * 4);
                    image.setRGB(x, y, (v & 0xFF) << 16 | (v & 0xFF00) | (v >> 16) & 0xFF);
                }
            }
            File directory = new File(Config.DUMP_DIRECTORY);
            directory.mkdirs();
            File file = new File(directory, "frame-" + frames + ".png");
            ImageIO.write(image, "png", file);
            LOG.info("Ichor: wrote {}", file.getAbsolutePath());
        } catch (IOException e) {
            LOG.warn("Ichor: couldn't write a frame dump", e);
        } finally {
            MemoryUtil.nmemFree(pixels);
        }
    }
}
