package dev.lich.ichor.patch;

import dev.lich.compat.lwjgl2.display.WindowState;
import dev.lich.ichor.DebugWorld;
import dev.lich.ichor.gl.GL;
import dev.lich.ichor.options.Options;
import dev.lich.ichor.vk.Renderer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWCursorPosCallbackI;
import org.lwjgl.glfw.GLFWKeyCallbackI;
import org.lwjgl.glfw.GLFWMouseButtonCallbackI;
import org.lwjgl.glfw.GLFWScrollCallbackI;
import org.lwjgl.opengl.Display;

import java.util.Locale;

/**
 * Frame limits while nobody is looking (as the Dynamic FPS mod): while the window is minimized the game draws
 * nothing, while it doesn't have the focus it draws Unfocused Frame Rate frames a second, and after Idle After
 * minutes without a key, click or mouse movement Idle Frame Rate.
 * <p>
 * The game's loop still runs (each version's {@code MinecraftMixin}): it ticks, processes the window's messages and
 * its input, and the server's packets, at least 20 times a second (the loop sleeps a tick at most, so the game ticks on
 * time and wakes within one when the window is brought back); only the frames that aren't due are left out, the
 * world and HUD ({@code EntityRenderer.updateCameraAndRender}) and the swap. Limiting through the game's own
 * {@code Display.sync} instead would slow the game down below 2 fps, as its timer runs at most 10 ticks a frame.
 * The swapchain (or OpenGL's front buffer) keeps showing the last frame drawn.
 */
public final class FrameLimit {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final long SECOND = 1_000_000_000L;
    private static final long TICK = SECOND / 20;
    /** A frame due within this is drawn now rather than after another sleep. */
    private static final long SLACK = 1_000_000L;

    /** What the debug world's {@code frameLimit} command makes the window seem to be. */
    public enum State {
        AUTO, FOCUSED, UNFOCUSED, IDLE, MINIMIZED
    }

    /** The last key, click, wheel turn or mouse movement (GLFW's callbacks, on the main thread). */
    private static long lastInput = System.nanoTime();
    private static boolean listening;
    /**
     * The debug world plays scenes in a window that hardly ever has the focus or input, and that whoever uses the
     * desktop may minimize: there the window counts as focused and shown unless its {@code frameLimit} command says
     * otherwise, so that its screenshots don't depend on the desktop.
     */
    private static State forced = DebugWorld.active() ? State.FOCUSED : State.AUTO;
    private static boolean drawing = true;
    private static long lastDrawn;
    private static boolean wasMinimized;

    private FrameLimit() {
    }

    /** Whether this pass of the game's loop draws a frame. */
    public static boolean drawing() {
        return drawing;
    }

    /**
     * In place of the game's {@code Minecraft.updateDisplay} in its loop: true lets it update the display as usual;
     * on a pass that drew nothing, the window's messages and the input are processed without a swap, and what the
     * renderer recorded (the ticks' texture uploads) is submitted without being shown.
     */
    public static boolean display() {
        if (drawing) {
            return true;
        }
        Display.processMessages();
        Renderer renderer = GL.renderer;
        if (renderer != null) {
            renderer.frameSkipped();
        }
        DebugWorld.frameEnded();
        return false;
    }

    /** At the end of the game's loop: sleeps while no frame is due (a tick at most), and decides the next pass. */
    public static void loopEnded() {
        listen();
        long now = System.nanoTime();
        if (drawing) {
            lastDrawn = now;
        }
        int rate = rate(now);
        if (rate < 0) {
            drawing = true;
            return;
        }
        long due = rate == 0 ? Long.MAX_VALUE : lastDrawn + SECOND / rate;
        long wake = Math.min(due, now + TICK);
        if (wake - now > SLACK) {
            try {
                Thread.sleep((wake - now) / 1_000_000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        drawing = rate > 0 && System.nanoTime() >= due - SLACK;
    }

    /** Frames a second for the window as it is now: -1 for no limit, 0 for none drawn. */
    private static int rate(long now) {
        boolean minimized;
        boolean unfocused;
        boolean idle;
        if (forced == State.AUTO) {
            minimized = !Display.isVisible();
            unfocused = !Display.isActive();
            idle = Options.IDLE_FRAME_RATE.get() > 0 && now - lastInput > Options.IDLE_AFTER.get() * 60L * SECOND;
        } else {
            minimized = forced == State.MINIMIZED;
            unfocused = forced == State.UNFOCUSED;
            idle = forced == State.IDLE;
        }
        if (minimized != wasMinimized) {
            wasMinimized = minimized;
            LOG.info(minimized ? "Ichor: the window is minimized: no frames are drawn until it's back"
                    : "Ichor: the window is back: drawing frames again");
        }
        if (minimized) {
            return 0;
        }
        int rate = -1;
        if (unfocused) {
            rate = lower(rate, Options.UNFOCUSED_FRAME_RATE.get());
        }
        if (idle) {
            rate = lower(rate, Options.IDLE_FRAME_RATE.get());
        }
        return rate;
    }

    /** The lower of two limits, where -1 (no limit) and an option's 0 (OFF) are no limit. */
    private static int lower(int rate, int option) {
        if (option <= 0) {
            return rate;
        }
        return rate < 0 ? option : Math.min(rate, option);
    }

    /**
     * Notes input as GLFW reports it, ahead of Lich's own callbacks (set once, when the window is made), which are
     * called on: the game's input classes hand on events that the game then reads only in some states.
     */
    private static void listen() {
        if (listening) {
            return;
        }
        long window = WindowState.handle();
        if (window == 0) {
            return;
        }
        listening = true;
        GLFWKeyCallbackI[] key = new GLFWKeyCallbackI[1];
        key[0] = GLFW.glfwSetKeyCallback(window, (w, k, scancode, action, mods) -> {
            lastInput = System.nanoTime();
            if (key[0] != null) {
                key[0].invoke(w, k, scancode, action, mods);
            }
        });
        GLFWMouseButtonCallbackI[] button = new GLFWMouseButtonCallbackI[1];
        button[0] = GLFW.glfwSetMouseButtonCallback(window, (w, b, action, mods) -> {
            lastInput = System.nanoTime();
            if (button[0] != null) {
                button[0].invoke(w, b, action, mods);
            }
        });
        GLFWCursorPosCallbackI[] cursor = new GLFWCursorPosCallbackI[1];
        cursor[0] = GLFW.glfwSetCursorPosCallback(window, (w, x, y) -> {
            lastInput = System.nanoTime();
            if (cursor[0] != null) {
                cursor[0].invoke(w, x, y);
            }
        });
        GLFWScrollCallbackI[] scroll = new GLFWScrollCallbackI[1];
        scroll[0] = GLFW.glfwSetScrollCallback(window, (w, x, y) -> {
            lastInput = System.nanoTime();
            if (scroll[0] != null) {
                scroll[0].invoke(w, x, y);
            }
        });
    }

    /** The debug world's {@code frameLimit <auto|focused|unfocused|idle|minimized>}. */
    public static void force(String state) {
        forced = State.valueOf(state.toUpperCase(Locale.ROOT));
        lastInput = System.nanoTime();
        LOG.info("Ichor: frame limit as if the window were {} (it has the focus: {}, minimized: {})",
                forced.name().toLowerCase(Locale.ROOT), Display.isActive(), !Display.isVisible());
    }
}
