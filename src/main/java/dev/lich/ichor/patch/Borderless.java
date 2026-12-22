package dev.lich.ichor.patch;

import dev.lich.compat.lwjgl2.display.WindowState;
import dev.lich.ichor.options.Options;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.LWJGLException;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWVidMode;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.DisplayMode;

/**
 * Borderless Fullscreen: the game's fullscreen (F11, its option, {@code --fullscreen}) as a window without a border
 * that covers the main monitor, instead of one that takes the monitor over: switching to another window is instant,
 * and the game stays in view on one monitor while another is used.
 * <p>
 * The game's own code for fullscreen runs on (each version's {@code MinecraftMixin}). Only the display mode it picks
 * is replaced by {@link #enter}: one made with {@link DisplayMode}'s constructor sizes a window whatever
 * {@code Display.setFullscreen} is told, and the display reads {@code org.lwjgl.opengl.Window.undecorated}, as
 * LWJGL 2 did, whenever it sets a window's mode.
 */
public final class Borderless {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final String UNDECORATED = "org.lwjgl.opengl.Window.undecorated";

    private static boolean active;
    /** The window was maximized before, and is again when it leaves fullscreen. */
    private static boolean maximized;

    private Borderless() {
    }

    /** Whether the game is fullscreen without a border now (the setting may have changed since). */
    public static boolean active() {
        return active;
    }

    /**
     * Where the game picks its fullscreen mode (also before it has made its window): with the setting on, makes the
     * window cover the monitor instead, and returns true.
     */
    public static boolean enter() throws LWJGLException {
        if (!Options.BORDERLESS_FULLSCREEN.on()) {
            return false;
        }
        // The display's desktop mode is the one at the game's start; the monitor's may have changed since.
        DisplayMode desktop = Display.getDesktopDisplayMode();
        GLFWVidMode now = GLFW.glfwGetVideoMode(GLFW.glfwGetPrimaryMonitor());
        int width = now != null ? now.width() : desktop.getWidth();
        int height = now != null ? now.height() : desktop.getHeight();
        long window = WindowState.handle();
        if (!active && window != 0 && GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_MAXIMIZED) == GLFW.GLFW_TRUE) {
            maximized = true;
            GLFW.glfwRestoreWindow(window);
        }
        active = true;
        System.setProperty(UNDECORATED, "true");
        Display.setLocation(0, 0);
        Display.setDisplayMode(new DisplayMode(width, height));
        LOG.info("Ichor: borderless fullscreen, {}x{}", width, height);
        return true;
    }

    /** Before the game toggles fullscreen: the window it goes back to has its border again and is centered, as the game's is. */
    public static void leave() {
        if (active) {
            active = false;
            System.setProperty(UNDECORATED, "false");
            Display.setLocation(-1, -1);
        }
    }

    /** After the game has toggled fullscreen. */
    public static void toggled() {
        if (maximized && !active) {
            maximized = false;
            GLFW.glfwMaximizeWindow(WindowState.handle());
        }
    }
}
