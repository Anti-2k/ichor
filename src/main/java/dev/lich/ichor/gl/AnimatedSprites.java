package dev.lich.ichor.gl;

import dev.lich.ichor.options.Options;

import java.util.Arrays;

import static org.lwjgl.system.MemoryUtil.memGetFloat;

/**
 * Animate Only Visible Textures (as Sodium's): an atlas's animated sprites move on at a tick only if something drawn
 * since the last one showed them. What's drawn is found from texture coordinates: a quad's middle (between two
 * opposite corners) lies in the sprite it shows. Chunk sections' quads are looked at once, when the section is built
 * or its list compiled ({@link #mask}), and the section's list then notes its sprites each time it's drawn
 * ({@link #listDrawn}); immediate draws (items, held blocks, burning mobs' fire, the portal overlay) are looked at as
 * they're drawn with an atlas bound ({@link #drawn}). Only with the Vulkan renderer (the GL layer sees the draws); the
 * first 64 animated sprites of an atlas are tracked, any more always move.
 */
public final class AnimatedSprites {
    /** Sprites tracked per atlas: the bits of a long. */
    private static final int TRACKED = 64;

    /** An atlas's animated sprites: where they are, a grid to find one by texture coordinates, and what was drawn. */
    static final class Atlas {
        final int texture;
        final int width;
        final int height;
        /** Per tracked sprite: x, y, width, height in texels. */
        final int[] rects;
        final int count;
        /** Per grid cell ({@link #CELL} texels a side): 1 + the sprite in it, 0 for none, -1 for more than one. */
        final byte[] grid;
        final int gridWidth;
        final int gridHeight;
        /** Sprites drawn since the last tick, and those the last tick moved on. Render thread. */
        long seen;
        long shown = -1L;
        int framesSinceTick;

        Atlas(int texture, int width, int height, int[] rects) {
            this.texture = texture;
            this.width = width;
            this.height = height;
            this.count = Math.min(TRACKED, rects.length / 4);
            this.rects = Arrays.copyOf(rects, count * 4);
            gridWidth = Math.max(1, (width + CELL - 1) / CELL);
            gridHeight = Math.max(1, (height + CELL - 1) / CELL);
            grid = new byte[gridWidth * gridHeight];
            for (int i = 0; i < count; i++) {
                int x0 = rects[4 * i] / CELL;
                int y0 = rects[4 * i + 1] / CELL;
                int x1 = Math.min(gridWidth - 1, (rects[4 * i] + rects[4 * i + 2] - 1) / CELL);
                int y1 = Math.min(gridHeight - 1, (rects[4 * i + 1] + rects[4 * i + 3] - 1) / CELL);
                for (int y = y0; y <= y1; y++) {
                    for (int x = x0; x <= x1; x++) {
                        int cell = y * gridWidth + x;
                        grid[cell] = grid[cell] == 0 ? (byte) (i + 1) : (byte) -1;
                    }
                }
            }
        }

        /** The bit of the tracked sprite at texture coordinates {@code u, v}, or 0. */
        long sprite(float u, float v) {
            float x = u * width;
            float y = v * height;
            if (!(x >= 0 && y >= 0 && x < width && y < height)) {
                return 0;
            }
            int cell = grid[(int) y / CELL * gridWidth + (int) x / CELL];
            if (cell == 0) {
                return 0;
            }
            if (cell > 0) {
                return inside(cell - 1, x, y) ? 1L << (cell - 1) : 0;
            }
            for (int i = 0; i < count; i++) {
                if (inside(i, x, y)) {
                    return 1L << i;
                }
            }
            return 0;
        }

        private boolean inside(int i, float x, float y) {
            int rx = rects[4 * i];
            int ry = rects[4 * i + 1];
            return x >= rx && y >= ry && x < rx + rects[4 * i + 2] && y < ry + rects[4 * i + 3];
        }
    }

    /** The grid's cell size in texels: smaller than any sprite, so few cells hold two. */
    private static final int CELL = 8;

    /** The block atlas, which chunk sections are drawn with; read by the chunk builder threads. */
    private static volatile Atlas blocks;
    /** Every tracked atlas, by texture. Render thread. */
    private static final java.util.Map<Integer, Atlas> ATLASES = new java.util.HashMap<>();
    /** Whether any atlas is tracked and the setting is on, for the draws' quick check. Render thread. */
    static boolean watching;

    private AnimatedSprites() {
    }

    /**
     * An atlas was stitched with these animated sprites ({@code rects}: x, y, width, height in texels each, in the order
     * {@link #animate} will name them by their place); {@code blockAtlas}: the one chunk sections are drawn with.
     * Render thread.
     */
    public static void stitched(int texture, boolean blockAtlas, int width, int height, int[] rects) {
        if (GL.renderer == null) {
            return;
        }
        GLTexture glTexture = Textures.get(texture);
        Atlas atlas = new Atlas(texture, width, height, rects);
        if (glTexture != null) {
            glTexture.animated = atlas;
        }
        ATLASES.put(texture, atlas);
        if (blockAtlas) {
            blocks = atlas;
        }
        watching = true;
    }

    private static boolean on() {
        return GL.renderer != null && Options.ANIMATE_VISIBLE.on();
    }

    /**
     * At the start of the game's texture tick of {@code texture}: what was drawn since the last one is what this one
     * moves on (or, with no frame drawn since, what the last one moved on).
     */
    public static void tickStarted(int texture) {
        GLTexture glTexture = GL.renderer == null ? null : Textures.get(texture);
        if (glTexture != null && glTexture.animated instanceof Atlas atlas && atlas.framesSinceTick > 0) {
            atlas.shown = atlas.seen;
            atlas.seen = 0;
            atlas.framesSinceTick = 0;
        }
    }

    /** Whether the animated sprite at {@code x, y} of atlas {@code texture} moves on at this tick. */
    public static boolean animate(int texture, int x, int y) {
        if (!on()) {
            return true;
        }
        GLTexture glTexture = Textures.get(texture);
        if (glTexture == null || !(glTexture.animated instanceof Atlas atlas)) {
            return true;
        }
        for (int i = 0; i < atlas.count; i++) {
            if (atlas.rects[4 * i] == x && atlas.rects[4 * i + 1] == y) {
                return (atlas.shown >>> i & 1) != 0;
            }
        }
        return true;
    }

    /** A frame was finished. Render thread. */
    public static void frameEnded() {
        if (!watching) {
            return;
        }
        for (Atlas atlas : ATLASES.values()) {
            atlas.framesSinceTick++;
        }
    }

    /**
     * The block atlas's animated sprites that a chunk section's quads show, from their texture coordinates: {@code data}
     * holds {@code vertices} vertices of {@code stride} ints, u and v as floats at {@code uv} and {@code uv + 1}. 0
     * when nothing is tracked. Any thread.
     */
    public static long mask(int[] data, int vertices, int stride, int uv) {
        Atlas atlas = blocks;
        if (atlas == null) {
            return 0;
        }
        long mask = 0;
        for (int q = 0, at = 0; q + 3 < vertices; q += 4, at += 4 * stride) {
            int opposite = at + 2 * stride;
            float u = (Float.intBitsToFloat(data[at + uv]) + Float.intBitsToFloat(data[opposite + uv])) * 0.5f;
            float v = (Float.intBitsToFloat(data[at + uv + 1]) + Float.intBitsToFloat(data[opposite + uv + 1])) * 0.5f;
            mask |= atlas.sprite(u, v);
        }
        return mask;
    }

    /** {@link #mask(int[], int, int, int)} for the GL layer's vertices ({@link Vertices#SIZE} bytes each) at {@code address}. */
    static long mask(long address, int vertices, boolean quads) {
        Atlas atlas = blocks;
        return atlas == null ? 0 : mask(atlas, address + 16, Vertices.SIZE, vertices, quads);
    }

    /** The sprites of {@code vertices} whose u, v floats are at {@code uv}, {@code stride} bytes apart. */
    private static long mask(Atlas atlas, long uv, long stride, int vertices, boolean quads) {
        long mask = 0;
        if (quads) {
            for (int q = 0; q + 3 < vertices; q += 4) {
                long a = uv + q * stride;
                long c = a + 2 * stride;
                mask |= atlas.sprite((memGetFloat(a) + memGetFloat(c)) * 0.5f, (memGetFloat(a + 4) + memGetFloat(c + 4)) * 0.5f);
            }
        } else {
            for (int t = 0; t + 2 < vertices; t += 3) {
                long a = uv + t * stride;
                long b = a + stride;
                long c = b + stride;
                mask |= atlas.sprite((memGetFloat(a) + memGetFloat(b) + memGetFloat(c)) / 3f,
                        (memGetFloat(a + 4) + memGetFloat(b + 4) + memGetFloat(c + 4)) / 3f);
            }
        }
        return mask;
    }

    /**
     * A display list's draw whose quads show {@code sprites} of the block atlas (see {@link #mask}) is drawn with the
     * texture bound to unit 0: noted if that's the block atlas; any other atlas counts as wholly seen, as the list's
     * sprites were looked up in the block atlas.
     */
    static void listDrawn(long sprites) {
        if (!watching) {
            return;
        }
        GLTexture texture = GL.state.boundTexture[0];
        if (texture == null || !(texture.animated instanceof Atlas atlas)) {
            return;
        }
        if (atlas == blocks) {
            atlas.seen |= sprites;
        } else {
            atlas.seen = -1L;
        }
    }

    /**
     * An immediate draw of {@code vertices} ({@code quads}, or triangles) whose u, v floats are at {@code uv},
     * {@code stride} bytes apart: its sprites seen. Read them where the game left them, not in the renderer's stream:
     * that's mapped GPU memory, written combined and read uncached, and reading every particle's coordinates back from
     * it was a fifth of the frame with a few thousand particles.
     */
    static void drawn(long uv, long stride, int vertices, boolean quads, boolean triangles) {
        if (!watching || !Options.ANIMATE_VISIBLE.on()) {
            return;
        }
        GLTexture texture = GL.state.boundTexture[0];
        if (texture == null || !(texture.animated instanceof Atlas atlas) || atlas.seen == -1L) {
            return;
        }
        if (quads || triangles) {
            atlas.seen |= mask(atlas, uv, stride, vertices, quads);
        } else {
            atlas.seen = -1L;
        }
    }
}
