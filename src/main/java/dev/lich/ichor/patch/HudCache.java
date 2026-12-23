package dev.lich.ichor.patch;

import dev.lich.ichor.gl.GL;
import dev.lich.ichor.gl.HudTarget;
import dev.lich.ichor.options.Options;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * HUD Frame Rate (as the Exordium mod): the game's HUD drawn into an image ({@link HudTarget}) only so many times a
 * second, or at once when what each version's {@code Hud.key} sums up changes (the window's size, the selected slot,
 * F3, ...), and that image drawn over the frame in the frames between. What blends with the colours under it is drawn
 * in every frame instead: the vignette (each version's {@code renderVignette}) and the crosshair (a textured rectangle
 * drawn while the blend inverts, {@link #defer}). Anything else that does (a mod's overlay) puts the HUD back to being
 * drawn in every frame for a while, as the image can't show it. Render thread.
 */
public final class HudCache {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    /** The HUD is drawn straight into the frame, as the game does. */
    public static final int LIVE = 0;
    /** The HUD is drawn into the image, which is then drawn. */
    public static final int CAPTURE = 1;
    /** The HUD isn't drawn: the image is. */
    public static final int CACHED = 2;
    private static final long LIVE_AFTER_MIXED = 10_000_000_000L;

    /** A textured rectangle left out of the image, drawn in every frame: the Gui that drew it, the texture, x, y, u, v, w, h. */
    public record Rect(Object gui, int texture, int x, int y, int u, int v, int width, int height) {
    }

    private static final List<Rect> RECTS = new ArrayList<>();
    private static boolean capturing;
    private static boolean cached;
    private static boolean vignette;
    private static long lastCapture;
    private static long lastKey;
    private static int width;
    private static int height;
    private static long liveUntil;
    private static boolean warned;

    private HudCache() {
    }

    /** Before the game's HUD: what this frame does with it ({@link #LIVE}, {@link #CAPTURE} or {@link #CACHED}). */
    public static int begin(int w, int h, long key) {
        int rate = Options.HUD_FRAME_RATE.get();
        long now = System.nanoTime();
        if (rate == 0 || GL.renderer == null || now < liveUntil) {
            if (cached) {
                HudTarget.release();
                cached = false;
            }
            return LIVE;
        }
        if (cached && key == lastKey && w == width && h == height && now - lastCapture < 1_000_000_000L / rate) {
            return CACHED;
        }
        if (!HudTarget.begin(w, h)) {
            return LIVE;
        }
        lastCapture = now;
        lastKey = key;
        width = w;
        height = h;
        RECTS.clear();
        vignette = false;
        capturing = true;
        return CAPTURE;
    }

    /** After the game's HUD, when {@link #begin} said {@link #CAPTURE}. */
    public static void end() {
        capturing = false;
        cached = true;
        if (!HudTarget.end()) {
            liveUntil = System.nanoTime() + LIVE_AFTER_MIXED;
            if (!warned) {
                warned = true;
                LOG.info("Ichor: something in the HUD blends with the colours under it ({}), which HUD Frame Rate's"
                        + " image can't show; the HUD is drawn in every frame for 10 s from each time it's seen",
                        HudTarget.mixedBlend());
            }
        }
    }

    /**
     * How many of a GUI item's glint layers to draw on 1.7.10, of the game's {@code layers}. Each blends by the alpha
     * under it and leaves 0 there, so in the window only the first one shows. The image's alpha is coverage and stays,
     * which would show them all: a glint brighter than the same item's in the inventory.
     */
    public static int glintLayers(int layers) {
        return capturing ? 1 : layers;
    }

    /** The image's texture name. */
    public static int texture() {
        return HudTarget.texture();
    }

    /**
     * A {@code Gui.drawTexturedModalRect} call: true to leave it out of the image, as it blends with what's under it
     * (the crosshair), noted to be drawn in every frame ({@link #rects}).
     */
    public static boolean defer(Object gui, int x, int y, int u, int v, int w, int h) {
        if (!capturing || !HudTarget.mixes(GL.state)) {
            return false;
        }
        RECTS.add(new Rect(gui, HudTarget.boundTexture(), x, y, u, v, w, h));
        return true;
    }

    /** The rectangles left out of the image the last time it was drawn. */
    public static List<Rect> rects() {
        return RECTS;
    }

    /** A {@code renderVignette} call: true to leave it out of the image (it's drawn in every frame, {@link #vignette()}). */
    public static boolean deferVignette() {
        if (!capturing) {
            return false;
        }
        vignette = true;
        return true;
    }

    /** Whether the HUD drew the vignette the last time it was drawn into the image. */
    public static boolean vignette() {
        return vignette;
    }
}
