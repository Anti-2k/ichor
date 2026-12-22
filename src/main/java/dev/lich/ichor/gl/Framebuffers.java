package dev.lich.ichor.gl;

import dev.lich.ichor.vk.Image;
import dev.lich.ichor.vk.Renderer;

import java.util.HashMap;
import java.util.Map;

import static dev.lich.ichor.gl.GLC.*;

/**
 * EXT_framebuffer_object: the game's framebuffer and renderbuffer objects. A framebuffer object is a
 * {@link Renderer.Target}, which the renderer draws into while it's bound; its colour attachment is a texture's level
 * 0 (or a colour renderbuffer, a texture of its own), its depth attachment a depth renderbuffer. Mods draw into one to
 * make an image they then read back or draw with (VoxelMap's mob icons and its minimap).
 *
 * <p>The game itself doesn't see the extension ({@code GlRedirect} hides it from {@code OpenGlHelper}): with it the
 * game would draw the whole world into a framebuffer object and copy that to the window every frame, without MSAA.
 */
final class Framebuffers {
    private Framebuffers() {
    }

    private static final class Framebuffer {
        final Renderer.Target target = new Renderer.Target();
        int colorTexture;
        Renderbuffer colorBuffer;
        Renderbuffer depthBuffer;
    }

    private static final class Renderbuffer {
        int format;
        int width;
        int height;
        Image image;
        boolean depth;
    }

    private static final Map<Integer, Framebuffer> framebuffers = new HashMap<>();
    private static final Map<Integer, Renderbuffer> renderbuffers = new HashMap<>();
    private static int nextFramebuffer = 1;
    private static int nextRenderbuffer = 1;
    private static int boundId;
    private static Framebuffer bound;
    private static int boundRenderbufferId;
    /** What framebuffer 0 draws into: the window (null), or the HUD's image while it's drawn ({@link HudTarget}). */
    static Renderer.Target windowTarget;

    static int genFramebuffer() {
        int id = nextFramebuffer++;
        framebuffers.put(id, null);
        return id;
    }

    static boolean isFramebuffer(int id) {
        return framebuffers.get(id) != null;
    }

    static void bindFramebuffer(int target, int id) {
        if (target != GL_FRAMEBUFFER && target != GL_DRAW_FRAMEBUFFER && target != GL_READ_FRAMEBUFFER) {
            return;
        }
        Framebuffer framebuffer = null;
        if (id != 0) {
            // As glBindTexture, a name not made by glGenFramebuffers becomes one.
            framebuffer = framebuffers.get(id);
            if (framebuffer == null) {
                framebuffer = new Framebuffer();
                framebuffers.put(id, framebuffer);
                nextFramebuffer = Math.max(nextFramebuffer, id + 1);
            }
        }
        boundId = id;
        bound = framebuffer;
        if (GL.renderer != null) {
            GL.renderer.bindTarget(framebuffer == null ? windowTarget : framebuffer.target);
        }
    }

    static int boundFramebuffer() {
        return boundId;
    }

    static int boundRenderbuffer() {
        return boundRenderbufferId;
    }

    static void deleteFramebuffer(int id) {
        if (!framebuffers.containsKey(id)) {
            return;
        }
        Framebuffer framebuffer = framebuffers.remove(id);
        if (framebuffer == null) {
            return;
        }
        if (framebuffer == bound) {
            bindFramebuffer(GL_FRAMEBUFFER, 0);
        }
        if (GL.renderer != null) {
            GL.renderer.destroyTarget(framebuffer.target);
        }
    }

    static void framebufferTexture2D(int target, int attachment, int textureTarget, int texture, int level) {
        Framebuffer framebuffer = bound;
        if (framebuffer == null || attachment != GL_COLOR_ATTACHMENT0) {
            if (framebuffer != null && texture != 0) {
                Textures.report("a texture as a framebuffer object's attachment 0x" + Integer.toHexString(attachment));
            }
            return;
        }
        if (texture != 0 && level != 0) {
            Textures.report("a texture's level " + level + " as a framebuffer object's colour");
        }
        framebuffer.colorTexture = texture;
        framebuffer.colorBuffer = null;
        framebuffer.target.colorTexture = texture == 0 ? null : Textures.get(texture);
        framebuffer.target.colorBuffer = null;
        changed(framebuffer);
    }

    static void framebufferRenderbuffer(int target, int attachment, int renderbufferTarget, int renderbuffer) {
        Framebuffer framebuffer = bound;
        if (framebuffer == null) {
            return;
        }
        Renderbuffer buffer = renderbuffer == 0 ? null : renderbuffers.get(renderbuffer);
        switch (attachment) {
            case GL_COLOR_ATTACHMENT0 -> {
                framebuffer.colorTexture = 0;
                framebuffer.colorBuffer = buffer;
                framebuffer.target.colorTexture = null;
                framebuffer.target.colorBuffer = buffer == null || buffer.depth ? null : buffer.image;
            }
            case GL_DEPTH_ATTACHMENT, GL_DEPTH_STENCIL_ATTACHMENT -> {
                framebuffer.depthBuffer = buffer;
                framebuffer.target.depthBuffer = buffer == null || !buffer.depth ? null : buffer.image;
            }
            default -> {
                // The stencil attachment: the depth image has the stencil bits, where there are any.
                return;
            }
        }
        changed(framebuffer);
    }

    static int checkFramebufferStatus(int target) {
        Framebuffer framebuffer = bound;
        if (framebuffer == null) {
            return GL_FRAMEBUFFER_COMPLETE;
        }
        return framebuffer.target.color() != null ? GL_FRAMEBUFFER_COMPLETE : GL_FRAMEBUFFER_INCOMPLETE_MISSING_ATTACHMENT;
    }

    static int genRenderbuffer() {
        int id = nextRenderbuffer++;
        renderbuffers.put(id, null);
        return id;
    }

    static boolean isRenderbuffer(int id) {
        return renderbuffers.get(id) != null;
    }

    static void bindRenderbuffer(int target, int id) {
        if (id != 0 && renderbuffers.get(id) == null) {
            renderbuffers.put(id, new Renderbuffer());
            nextRenderbuffer = Math.max(nextRenderbuffer, id + 1);
        }
        boundRenderbufferId = id;
    }

    static void renderbufferStorage(int target, int internalFormat, int width, int height) {
        Renderbuffer buffer = boundRenderbufferId == 0 ? null : renderbuffers.get(boundRenderbufferId);
        Renderer renderer = GL.renderer;
        if (buffer == null || renderer == null || width <= 0 || height <= 0) {
            return;
        }
        if (buffer.image != null) {
            renderer.destroyLater(buffer.image);
        }
        buffer.format = internalFormat;
        buffer.width = width;
        buffer.height = height;
        buffer.depth = switch (internalFormat) {
            case GL_DEPTH_COMPONENT, GL_DEPTH_COMPONENT16, GL_DEPTH_COMPONENT24, GL_DEPTH_COMPONENT32,
                 GL_DEPTH24_STENCIL8, 0x84F9 /* DEPTH_STENCIL */, 0x8D48 /* STENCIL_INDEX8 */ -> true;
            default -> false;
        };
        buffer.image = buffer.depth ? renderer.createDepthBuffer(width, height) : renderer.createTexture(width, height, 1, 0f);
        // The framebuffer objects it's attached to get the new image.
        for (Framebuffer framebuffer : framebuffers.values()) {
            if (framebuffer == null) {
                continue;
            }
            boolean uses = false;
            if (framebuffer.colorBuffer == buffer) {
                framebuffer.target.colorBuffer = buffer.depth ? null : buffer.image;
                uses = true;
            }
            if (framebuffer.depthBuffer == buffer) {
                framebuffer.target.depthBuffer = buffer.depth ? buffer.image : null;
                uses = true;
            }
            if (uses) {
                changed(framebuffer);
            }
        }
    }

    static void deleteRenderbuffer(int id) {
        Renderbuffer buffer = renderbuffers.remove(id);
        if (boundRenderbufferId == id) {
            boundRenderbufferId = 0;
        }
        if (buffer == null) {
            return;
        }
        // Detached from the bound framebuffer object, as OpenGL does; others keep drawing into it until it's gone.
        for (Framebuffer framebuffer : framebuffers.values()) {
            if (framebuffer == null) {
                continue;
            }
            if (framebuffer.colorBuffer == buffer) {
                framebuffer.colorBuffer = null;
                framebuffer.target.colorBuffer = null;
                changed(framebuffer);
            }
            if (framebuffer.depthBuffer == buffer) {
                framebuffer.depthBuffer = null;
                framebuffer.target.depthBuffer = null;
                changed(framebuffer);
            }
        }
        if (buffer.image != null && GL.renderer != null) {
            GL.renderer.destroyLater(buffer.image);
        }
    }

    /** A texture was deleted: framebuffer objects drawing into it have no colour from now on. */
    static void textureDeleted(GLTexture texture) {
        for (Framebuffer framebuffer : framebuffers.values()) {
            if (framebuffer != null && framebuffer.target.colorTexture == texture) {
                framebuffer.colorTexture = 0;
                framebuffer.target.colorTexture = null;
                changed(framebuffer);
            }
        }
    }

    private static void changed(Framebuffer framebuffer) {
        if (GL.renderer != null) {
            GL.renderer.targetChanged(framebuffer.target);
        }
    }
}
