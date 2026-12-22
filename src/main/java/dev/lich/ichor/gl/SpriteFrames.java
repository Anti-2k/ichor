package dev.lich.ichor.gl;

import dev.lich.ichor.vk.Image;
import dev.lich.ichor.vk.Renderer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static dev.lich.ichor.gl.GLC.*;
import static org.lwjgl.system.MemoryUtil.memPutInt;

/**
 * Animated sprites' frames kept by the GPU. When an atlas is stitched, every frame of its animated sprites (each with
 * its mip levels) is written once into a buffer of the renderer's; when the game then uploads one of those frames into
 * the atlas ({@code TextureUtil.uploadTextureMipmap}, from a sprite's {@code updateAnimation}), the GPU copies it from
 * there instead. That saves the game copying the frame into its upload buffer row by row, the conversion of every pixel
 * to RGBA and the staging, and the frames of one tick go into the atlas as one command with one barrier each side
 * instead of a command and two barriers per mip level of each sprite. Frames the game works out as it goes (1.8.9's
 * interpolated animations) aren't known here and are uploaded as before.
 */
public final class SpriteFrames {
    private static final Logger LOG = LogManager.getLogger("Ichor");

    /** A frame's pixels in the store: level {@code n} at {@code offsets[n]}, {@code width >> n} by {@code height >> n}. */
    private record Frame(long[] offsets, int width, int height) {
    }

    private static final class Atlas {
        Renderer.PixelStore store;
        final IdentityHashMap<int[][], Frame> frames = new IdentityHashMap<>();
    }

    /** By texture name. */
    private static final Map<Integer, Atlas> ATLASES = new HashMap<>();

    private static int registering = -1;
    private static final List<int[][]> pending = new ArrayList<>();
    private static final List<int[]> pendingSizes = new ArrayList<>();

    /** The copies of a tick, recorded together when it ends. */
    private static boolean batching;
    private static GLTexture batchTexture;
    private static Atlas batchAtlas;
    private static long[] offsets = new long[64];
    private static int[] rects = new int[64 * 5];
    private static int count;

    private SpriteFrames() {
    }

    /** An atlas is stitched anew: its old frames are dropped, and {@link #frame}s up to {@link #end} are its new ones. */
    public static void begin(int texture) {
        Renderer renderer = GL.renderer;
        if (renderer == null) {
            return;
        }
        drop(texture);
        registering = texture;
        pending.clear();
        pendingSizes.clear();
    }

    /** A frame of an animated sprite in the atlas: ARGB pixels, {@code levels[n]} of level {@code n}. */
    public static void frame(int[][] levels, int width, int height) {
        if (registering < 0 || levels == null || levels.length == 0 || width <= 0 || height <= 0) {
            return;
        }
        for (int level = 0; level < levels.length; level++) {
            // A frame whose levels aren't the sizes the game will upload them as stays with the game.
            if (levels[level] == null || levels[level].length != (width >> level) * (height >> level) || (width >> level) == 0
                    || (height >> level) == 0) {
                return;
            }
        }
        pending.add(levels);
        pendingSizes.add(new int[]{width, height});
    }

    /** Writes the atlas's frames into a store of their own. */
    public static void end() {
        Renderer renderer = GL.renderer;
        int texture = registering;
        registering = -1;
        if (renderer == null || texture < 0 || pending.isEmpty()) {
            return;
        }
        long bytes = 0;
        for (int[][] levels : pending) {
            for (int[] level : levels) {
                bytes += 4L * level.length;
            }
        }
        Atlas atlas = new Atlas();
        atlas.store = renderer.createPixelStore(bytes);
        long at = 0;
        for (int i = 0; i < pending.size(); i++) {
            int[][] levels = pending.get(i);
            if (atlas.frames.containsKey(levels)) {
                continue;
            }
            long[] levelOffsets = new long[levels.length];
            for (int level = 0; level < levels.length; level++) {
                levelOffsets[level] = at;
                int[] pixels = levels[level];
                long address = atlas.store.address + at;
                for (int p = 0; p < pixels.length; p++) {
                    // ARGB ints to R, G, B, A bytes, as Textures converts the game's uploads.
                    int v = pixels[p];
                    memPutInt(address + 4L * p, (v & 0xFF00FF00) | ((v >> 16) & 0xFF) | ((v & 0xFF) << 16));
                }
                at += 4L * pixels.length;
            }
            int[] size = pendingSizes.get(i);
            atlas.frames.put(levels, new Frame(levelOffsets, size[0], size[1]));
        }
        pending.clear();
        pendingSizes.clear();
        ATLASES.put(texture, atlas);
        LOG.info("Ichor: {} frames of animated textures ({} KiB) kept by the GPU for texture {}", atlas.frames.size(),
                bytes >> 10, texture);
    }

    /** The texture is deleted: its frames go too. */
    static void drop(int texture) {
        Atlas atlas = ATLASES.remove(texture);
        if (atlas != null && GL.renderer != null) {
            if (batchAtlas == atlas) {
                flush();
            }
            GL.renderer.releasePixelStore(atlas.store);
        }
    }

    /**
     * The game uploads {@code levels} into the bound texture at {@code (x, y)}, setting the filters and wrapping as
     * {@code TextureUtil.uploadTextureSub} does first; whether it's a frame kept here, which the GPU copies instead.
     */
    public static boolean upload(int[][] levels, int x, int y, boolean blur, boolean clamp) {
        if (GL.renderer == null || ATLASES.isEmpty()) {
            return false;
        }
        GLTexture texture = Textures.bound(GL_TEXTURE_2D);
        Atlas atlas = texture == null ? null : ATLASES.get(texture.id);
        Frame frame = atlas == null ? null : atlas.frames.get(levels);
        Image image = texture == null ? null : texture.image;
        if (frame == null || image == null || x < 0 || y < 0) {
            return false;
        }
        int levelCount = Math.min(levels.length, image.levels);
        for (int level = 0; level < levelCount; level++) {
            if ((x >> level) + (frame.width >> level) > Math.max(1, image.width >> level)
                    || (y >> level) + (frame.height >> level) > Math.max(1, image.height >> level)) {
                return false;
            }
        }
        boolean mipmap = levels.length > 1;
        GL.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, blur ? (mipmap ? GL_LINEAR_MIPMAP_LINEAR : GL_LINEAR)
                : (mipmap ? GL_NEAREST_MIPMAP_LINEAR : GL_NEAREST));
        GL.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, blur ? GL_LINEAR : GL_NEAREST);
        GL.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, clamp ? GL_CLAMP : GL_REPEAT);
        GL.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, clamp ? GL_CLAMP : GL_REPEAT);
        if (batchTexture != null && (batchTexture != texture || batchAtlas != atlas || batchTexture.image != image)) {
            flush();
        }
        batchTexture = texture;
        batchAtlas = atlas;
        for (int level = 0; level < levelCount; level++) {
            if (count == offsets.length) {
                offsets = Arrays.copyOf(offsets, count * 2);
                rects = Arrays.copyOf(rects, count * 2 * 5);
            }
            offsets[count] = frame.offsets[level];
            rects[5 * count] = level;
            rects[5 * count + 1] = x >> level;
            rects[5 * count + 2] = y >> level;
            rects[5 * count + 3] = frame.width >> level;
            rects[5 * count + 4] = frame.height >> level;
            count++;
        }
        if (!batching) {
            flush();
        }
        return true;
    }

    /** The game's animated textures move on (TextureMap.updateAnimations): the copies wait for {@link #tickEnded}. */
    public static void tickStarted() {
        batching = GL.renderer != null;
    }

    public static void tickEnded() {
        batching = false;
        flush();
    }

    private static void flush() {
        if (count > 0 && GL.renderer != null && batchTexture != null && batchTexture.image != null) {
            GL.renderer.copyPixels(batchAtlas.store, batchTexture.image, offsets, rects, count);
        }
        count = 0;
        batchTexture = null;
        batchAtlas = null;
    }
}
