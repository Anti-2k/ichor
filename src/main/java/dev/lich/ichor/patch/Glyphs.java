package dev.lich.ichor.patch;

import dev.lich.ichor.gl.GL;
import org.lwjgl.opengl.GL11;

/**
 * The game's letters: {@code FontRenderer} draws each as a strip of four vertices between glBegin and glEnd, and
 * its {@code renderDefaultChar} and {@code renderUnicodeChar} call these instead. With Vulkan the four vertices are
 * kept here and handed to the renderer as one quad ({@link GL#glyph}), written straight into its stream: no vertex
 * goes through the current state one call at a time, and a string of letters is one draw. Otherwise (OpenGL, or a
 * display list being compiled) the calls are made as the game made them.
 */
public final class Glyphs {
    /** x, y, z, s, t of each vertex, in the strip's order. */
    private static final float[] quad = new float[4 * 5];
    private static boolean capturing;
    private static int count;
    private static float s;
    private static float t;

    private Glyphs() {
    }

    public static void begin(int mode) {
        if (mode == GL11.GL_TRIANGLE_STRIP && GL.glyphs()) {
            capturing = true;
            count = 0;
            return;
        }
        GL11.glBegin(mode);
    }

    public static void texCoord(float s, float t) {
        if (!capturing) {
            GL11.glTexCoord2f(s, t);
            return;
        }
        Glyphs.s = s;
        Glyphs.t = t;
    }

    public static void vertex(float x, float y, float z) {
        if (!capturing) {
            GL11.glVertex3f(x, y, z);
            return;
        }
        if (count < 4) {
            float[] q = quad;
            int at = count * 5;
            q[at] = x;
            q[at + 1] = y;
            q[at + 2] = z;
            q[at + 3] = s;
            q[at + 4] = t;
        }
        count++;
    }

    public static void end() {
        if (!capturing) {
            GL11.glEnd();
            return;
        }
        capturing = false;
        GL.glyph(quad, count);
    }
}
