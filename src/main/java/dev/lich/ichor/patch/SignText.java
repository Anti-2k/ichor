package dev.lich.ichor.patch;

import dev.lich.ichor.options.Options;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.List;

/**
 * A sign's text kept as a display list (Fast Sign Text, as ImmediatelyFast): the game lays every line out and draws it
 * letter by letter in every frame. Each sign keeps one of these ({@link Holder}), built again when its lines, its
 * colour or the font change; what draws the text is the version's {@code Signs}. Also which signs' text is drawn at
 * all (Sign Text Distance). Render thread only.
 */
public final class SignText {
    /** What the Mixin keeps on each sign. */
    public interface Holder {
        SignText ichor$text();

        void ichor$setText(SignText text);
    }

    /** Signs not drawn for this long lose their lists when others are built. */
    private static final long KEEP_NANOS = 30_000_000_000L;
    private static final List<SignText> LIVE = new ArrayList<>();
    private static int fonts;
    private static long swept = System.nanoTime();

    /** The lines it was built from, compared by identity: the game puts new ones in a sign whose text changes. */
    private Object[] lines;
    private int color;
    private boolean unicode;
    private int built = -1;
    private int list;
    private boolean drawable;
    private boolean cached;
    private boolean ready;
    private long drawn;

    /** The fonts or their colours changed (a resource reload): every sign's text is built again. */
    public static void fontsChanged() {
        fonts++;
    }

    /** Whether these are the lines, colour and font it was last {@link #seen} with. */
    public boolean current(Object[] text, int color, boolean unicode) {
        if (built != fonts || this.color != color || this.unicode != unicode || lines.length != text.length) {
            return false;
        }
        for (int i = 0; i < text.length; i++) {
            if (lines[i] != text[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Notes a new text, which the game draws itself this once: that loads the font's textures it uses. In a list's
     * compile their binding would only be recorded but their upload done, into whatever texture is bound.
     */
    public void seen(Object[] text, int color, boolean unicode) {
        lines = text.clone();
        this.color = color;
        this.unicode = unicode;
        built = fonts;
        ready = false;
    }

    /** Whether {@link #build} was called for the text last seen. */
    public boolean ready() {
        return ready;
    }

    /**
     * Builds it: {@code strings} are the lines as drawn. Text with obfuscated letters, which change in every frame,
     * isn't kept; {@code draw} draws the lines into the list otherwise, if {@code visible} says there's any.
     */
    public void build(String[] strings, boolean visible, Runnable draw) {
        ready = true;
        cached = true;
        drawable = visible;
        for (String s : strings) {
            // The section sign and k, the obfuscated style's code.
            if (s != null && (s.contains("\247k") || s.contains("\247K"))) {
                cached = false;
            }
        }
        if (!cached || !visible) {
            free();
            LIVE.remove(this);
            return;
        }
        sweep();
        if (list == 0) {
            list = GL11.glGenLists(1);
            if (list == 0) {
                cached = false;
                return;
            }
            LIVE.add(this);
        }
        drawn = System.nanoTime();
        GL11.glNewList(list, GL11.GL_COMPILE);
        try {
            draw.run();
        } finally {
            GL11.glEndList();
        }
    }

    /** Whether the list stands for the text (an empty one for no text), or the game has to draw it. */
    public boolean cached() {
        return cached;
    }

    /** Whether there's a list to call. */
    public boolean drawable() {
        return drawable;
    }

    /** Draws the text. */
    public void draw() {
        drawn = System.nanoTime();
        GL11.glCallList(list);
    }

    private void free() {
        if (list != 0) {
            GL11.glDeleteLists(list, 1);
            list = 0;
        }
    }

    private static void sweep() {
        long now = System.nanoTime();
        if (now - swept < KEEP_NANOS) {
            return;
        }
        swept = now;
        LIVE.removeIf(text -> {
            if (now - text.drawn < KEEP_NANOS) {
                return false;
            }
            text.free();
            text.built = -1;
            return true;
        });
    }

    /**
     * Whether the text of a sign at x, y, z from the camera is drawn: within Sign Text Distance, and not with the
     * camera well behind the board (a block at least, so that a sign drawn elsewhere than in the world, with a matrix
     * of its own, keeps its text). {@code angle}: how far the renderer turns it, in degrees.
     */
    public static boolean visible(double x, double y, double z, float angle) {
        double cx = x + 0.5;
        double cy = y + 0.5;
        double cz = z + 0.5;
        int range = Options.SIGN_TEXT.get();
        if (range < Options.SIGN_TEXT.max && cx * cx + cy * cy + cz * cz > (double) range * range) {
            return false;
        }
        double radians = Math.toRadians(angle);
        return cz * Math.cos(radians) - cx * Math.sin(radians) < 1;
    }

    /** How far the game's renderer turns a sign, from its metadata. */
    public static float angle(boolean standing, int meta) {
        if (standing) {
            return meta * 360 / 16.0F;
        }
        return switch (meta) {
            case 2 -> 180.0F;
            case 4 -> 90.0F;
            case 5 -> -90.0F;
            default -> 0.0F;
        };
    }
}
