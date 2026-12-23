package dev.lich.ichor.gl;

import dev.lich.ichor.vk.Renderer;

import static dev.lich.ichor.gl.GLC.*;

/**
 * The image HUD Frame Rate draws the HUD into ({@code patch.HudCache}): a texture of the window's size as the colour
 * of a {@link Renderer.Target}. While the HUD is drawn into it, it stands in for the window's framebuffer (a mod that
 * binds framebuffer 0 after drawing into its own draws into it too), and the renderer keeps its colours premultiplied
 * by their alpha, with the alpha as how much of what's under the HUD is covered ({@link #premultiplied}): drawn over
 * the frame with {@code GL_ONE, GL_ONE_MINUS_SRC_ALPHA}, it gives what the HUD's draws would have given straight on
 * the frame. A draw whose blend depends on the colours under it in another way (the crosshair's inversion, the
 * vignette's darkening) can't be kept like that: the renderer notes it ({@link Renderer.Target#mixed}). Render thread.
 */
public final class HudTarget {
    private static int texture;
    private static Renderer.Target target;
    private static int width;
    private static int height;

    private HudTarget() {
    }

    /**
     * Draws go into the image from now on, cleared to nothing, until {@link #end}; made (or made again) for this
     * size. False without the Vulkan renderer.
     */
    public static boolean begin(int w, int h) {
        Renderer renderer = GL.renderer;
        if (renderer == null || w <= 0 || h <= 0 || Geometry.compiling != null) {
            return false;
        }
        if (target == null || w != width || h != height) {
            define(w, h);
        }
        target.mixed = false;
        Framebuffers.windowTarget = target;
        if (Framebuffers.boundFramebuffer() == 0) {
            renderer.bindTarget(target);
        }
        // A clear of everything, whatever the masks, the scissor and the clear colour say.
        State s = GL.state;
        float[] clear = s.clearColor.clone();
        boolean red = s.maskRed;
        boolean green = s.maskGreen;
        boolean blue = s.maskBlue;
        boolean alpha = s.maskAlpha;
        boolean depth = s.depthMask;
        boolean scissor = s.scissorTest;
        float clearDepth = s.clearDepth;
        java.util.Arrays.fill(s.clearColor, 0f);
        s.maskRed = s.maskGreen = s.maskBlue = s.maskAlpha = s.depthMask = true;
        s.scissorTest = false;
        s.clearDepth = 1f;
        renderer.clear(true, true);
        System.arraycopy(clear, 0, s.clearColor, 0, 4);
        s.maskRed = red;
        s.maskGreen = green;
        s.maskBlue = blue;
        s.maskAlpha = alpha;
        s.depthMask = depth;
        s.scissorTest = scissor;
        s.clearDepth = clearDepth;
        return true;
    }

    /** Draws go to the window again. False when a draw blended with what was under it in a way the image can't keep. */
    public static boolean end() {
        Framebuffers.windowTarget = null;
        if (Framebuffers.boundFramebuffer() == 0 && GL.renderer != null) {
            GL.renderer.bindTarget(null);
        }
        return target == null || !target.mixed;
    }

    /** The blend of the draw that {@link #end} found mixing, for the log. */
    public static String mixedBlend() {
        if (target == null) {
            return "";
        }
        return target.mixedEquation == -1 ? "a logic op" : String.format("0x%x, 0x%x (equation 0x%x)", target.mixedSrc,
                target.mixedDst, target.mixedEquation);
    }

    /** The image's texture name, to draw it with. */
    public static int texture() {
        return texture;
    }

    /** The image is no longer needed (the setting is off). */
    public static void release() {
        if (target == null) {
            return;
        }
        if (GL.renderer != null) {
            GL.renderer.destroyTarget(target);
        }
        Textures.delete(texture);
        target = null;
        texture = 0;
    }

    /** Whether a draw with the blend as it is now can't go into the image (see the class comment). */
    public static boolean mixes(State s) {
        if (!s.blend) {
            return false;
        }
        if (s.blendEquation != GL_FUNC_ADD || s.colorLogicOp) {
            return true;
        }
        // GL_DST_ALPHA: 1.7.10's item glint (GL_DST_ALPHA, GL_ONE), only on the item's own pixels (a depth test of
        // GL_EQUAL), where the image's alpha is 1 as the window's is. The square 1.7.10 clears the alpha in around a
        // potion is left out of the image (Renderer.alphaOnly).
        boolean source = switch (s.blendSrcRgb) {
            case GL_ZERO, GL_ONE, GL_SRC_COLOR, GL_ONE_MINUS_SRC_COLOR, GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_DST_ALPHA -> true;
            default -> false;
        };
        boolean dest = switch (s.blendDstRgb) {
            case GL_ZERO, GL_ONE, GL_ONE_MINUS_SRC_ALPHA -> true;
            default -> false;
        };
        return !source || !dest;
    }

    /** The texture bound on the active unit, by name (0: none). */
    public static int boundTexture() {
        State s = GL.state;
        GLTexture t = s.boundTexture[s.activeTexture];
        return t == null ? 0 : t.id;
    }

    private static void define(int w, int h) {
        State s = GL.state;
        GLTexture bound = s.boundTexture[s.activeTexture];
        if (texture == 0) {
            texture = Textures.gen();
        }
        Textures.bind(GL_TEXTURE_2D, texture);
        Textures.parameter(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 0);
        Textures.parameter(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        Textures.parameter(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        Textures.parameter(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        Textures.parameter(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        Textures.texImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, GL_RGBA, GL_UNSIGNED_BYTE, 0);
        s.boundTexture[s.activeTexture] = bound;
        s.uniformDirty = true;
        if (target == null) {
            target = new Renderer.Target();
            target.premultiplied = true;
        }
        target.colorTexture = Textures.get(texture);
        GL.renderer.targetChanged(target);
        width = w;
        height = h;
    }
}
