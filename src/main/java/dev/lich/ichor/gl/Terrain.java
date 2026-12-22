package dev.lich.ichor.gl;

import dev.lich.ichor.options.Options;

import java.nio.IntBuffer;

/**
 * Marks the display lists of chunk sections while the game compiles them ({@link #begin}, {@link #end}, called by the
 * game patches around the compile), so that their quads are kept in the renderer's compact terrain format
 * ({@link Geometry}): 20 bytes a vertex instead of 36, positions as 16-bit fixed point within a section, the lightmap
 * coordinate as two bytes and no normal, which chunk meshes don't have. Lists that aren't chunks keep the full format,
 * as do chunk vertices out of the compact range (a mod's block far outside its section).
 * <p>
 * The flag is all the game patches need with OpenGL, which they call it with too. With Vulkan a chunk builder thread
 * can also put a section's quads in the compact format itself ({@link #pack}), so that compiling the list on the
 * render thread is a copy ({@link #add}) instead of the Tessellator's draw and two conversions of every vertex.
 * <p>
 * Face culling: a builder thread also puts a section's opaque quads in order of the way they face ({@link #group}), so
 * that the draw can leave out those facing away from the camera ({@link Faces}), which the GPU would only cull after
 * running their vertices.
 * <p>
 * Shader packs' block ids ({@code mc_Entity}): while a pack draws the world ({@link #blocks}), the builder threads put
 * each block's state into the upper bytes of its vertices' lightmap coordinates, which are 0 to 240, as it's drawn
 * ({@link #stamp}), so that it stays with a quad however they are sorted. The compact format then has the pack's id for
 * it in place of half of the texture coordinate, which is kept in 1/65536 of the atlas: whole sections only, so all
 * are built again when that changes, and Compact Terrain is on whatever its setting.
 */
public final class Terrain {
    /** Whether a chunk section's display list is being compiled. Render thread only. */
    static boolean compiling;

    /** What the shader pack's programs get for each block state ({@link #blocks}), or null without a pack. */
    private static volatile int[] blocks;

    private Terrain() {
    }

    /**
     * What a shader pack's programs are told of a block, by its state (id << 4 | metadata): the pack's id for it, the
     * game's render type << 16 (12 bits) and the metadata << 28; null when no pack draws the world. The sections have to
     * be built again after it. Render thread.
     */
    public static void blocks(int[] table) {
        blocks = table;
    }

    /** Whether blocks are to be {@link #stamp}ed as they are drawn into a section. Any thread. */
    public static boolean stamping() {
        return blocks != null;
    }

    /**
     * Puts a block's state (id << 4 | metadata) into the lightmap coordinates (the int at {@code from}, and every
     * {@code stride} on, before {@code to}) of the vertices it was drawn as. Any thread.
     */
    public static void stamp(int[] raw, int from, int to, int stride, int state) {
        for (int i = from; i < to; i += stride) {
            raw[i] = stamped(raw[i], state);
        }
    }

    /** {@link #stamp(int[], int, int, int, int)} for 1.8.9's buffers. */
    public static void stamp(IntBuffer raw, int from, int to, int stride, int state) {
        for (int i = from; i < to; i += stride) {
            raw.put(i, stamped(raw.get(i), state));
        }
    }

    private static int stamped(int light, int state) {
        return light & 0x00FF00FF | (state & 0xFF) << 8 | (state >> 8 & 0xFF) << 24;
    }

    /** What the pack gets for a vertex stamped so: its two lightmap shorts as they come, signs and all. */
    static int block(int[] table, int blockLight, int skyLight) {
        return table[blockLight >> 8 & 0xFF | skyLight & 0xFF00];
    }

    /** A texture coordinate in the atlas as two 16-bit fractions, 65536 being 1: sprites' edges come out exact. */
    static int texCoord(float u, float v) {
        return fraction(u) | fraction(v) << 16;
    }

    private static int fraction(float at) {
        return Math.clamp(Math.round(at * 65536F), 0, 0xFFFF);
    }

    public static int[] blocks() {
        return blocks;
    }

    private static boolean on() {
        return Options.COMPACT_TERRAIN.on() || blocks != null;
    }

    /** Faces for the next draw of the list being compiled ({@link #faces}); null if none. Render thread only. */
    static Faces pending;

    /** Before the game draws a section's vertices into its display list. */
    public static void begin() {
        compiling = on();
    }

    /** After. */
    public static void end() {
        compiling = false;
        pending = null;
    }

    /**
     * The order of the quads the game is about to draw into the section's display list, as {@link #group} put them;
     * between {@link #begin} and {@link #end}. Render thread.
     */
    public static void faces(Faces faces) {
        pending = faces;
    }

    /**
     * Which way a section's quads face, as {@link #group} found and ordered them: down (-Y), up (+Y), north (-Z),
     * south (+Z), west (-X), east (+X), and the rest (slanted, or of no area), so many vertices each, in that order.
     * <p>
     * A quad facing +X is drawn only from where its front is seen: the camera's x past its plane, as OpenGL culls back
     * faces (counter-clockwise front). So with the lowest such plane of the section's quads kept, all its +X quads
     * can be left out of the draw when the camera is at or below it, and the same for the other five ways.
     */
    public static final class Faces {
        static final int GROUPS = 7;
        /** Vertices in each group. */
        final int[] counts = new int[GROUPS];
        /**
         * For each of the six ways: where its quads can be seen from, in the section's coordinates: for down the highest
         * of their planes (seen from below it), for up the lowest (from above), and so on.
         */
        final float[] planes = {Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY,
                Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY};
        final int vertices;

        private Faces(int vertices) {
            this.vertices = vertices;
        }

        /**
         * The groups seen from {@code x, y, z} (in the section's coordinates), as bits; {@code margin} widens each test
         * (the camera's position is only known so well).
         */
        int visible(float x, float y, float z, float margin) {
            int mask = 1 << 6;
            if (y < planes[0] + margin) {
                mask |= 1;
            }
            if (y > planes[1] - margin) {
                mask |= 1 << 1;
            }
            if (z < planes[2] + margin) {
                mask |= 1 << 2;
            }
            if (z > planes[3] - margin) {
                mask |= 1 << 3;
            }
            if (x < planes[4] + margin) {
                mask |= 1 << 4;
            }
            if (x > planes[5] - margin) {
                mask |= 1 << 5;
            }
            return mask;
        }
    }

    /**
     * Puts the quads of {@code data} ({@code stride} ints a vertex, x, y and z as floats first: the Tessellator's or
     * {@code WorldRenderer}'s buffer) in order of the way they face, keeping the order of the quads within each group,
     * and says where each group is ({@link Faces}). Only for quads drawn in any order (the opaque passes: the
     * translucent one is sorted back to front); the quads of one block that lie on each other face the same way, so
     * the one drawn over the other still is. Any thread.
     */
    public static Faces group(int[] data, int vertices, int stride) {
        int quads = vertices / 4;
        Faces faces = new Faces(quads * 4);
        if (quads == 0) {
            return faces;
        }
        byte[] kinds = new byte[quads];
        boolean ordered = true;
        int last = 0;
        for (int q = 0; q < quads; q++) {
            int a = q * 4 * stride;
            int b = a + stride;
            int c = b + stride;
            int d = c + stride;
            float x0 = Float.intBitsToFloat(data[a]), y0 = Float.intBitsToFloat(data[a + 1]), z0 = Float.intBitsToFloat(data[a + 2]);
            float x1 = Float.intBitsToFloat(data[b]), y1 = Float.intBitsToFloat(data[b + 1]), z1 = Float.intBitsToFloat(data[b + 2]);
            float x2 = Float.intBitsToFloat(data[c]), y2 = Float.intBitsToFloat(data[c + 1]), z2 = Float.intBitsToFloat(data[c + 2]);
            float x3 = Float.intBitsToFloat(data[d]), y3 = Float.intBitsToFloat(data[d + 1]), z3 = Float.intBitsToFloat(data[d + 2]);
            int kind = 6;
            float plane = 0;
            if (y0 == y1 && y0 == y2 && y0 == y3) {
                float n = normal(z1 - z0, x1 - x0, z2 - z0, x2 - x0, z3 - z0, x3 - x0);
                kind = n > 0 ? 1 : n < 0 ? 0 : 6;
                plane = y0;
            } else if (z0 == z1 && z0 == z2 && z0 == z3) {
                float n = normal(x1 - x0, y1 - y0, x2 - x0, y2 - y0, x3 - x0, y3 - y0);
                kind = n > 0 ? 3 : n < 0 ? 2 : 6;
                plane = z0;
            } else if (x0 == x1 && x0 == x2 && x0 == x3) {
                float n = normal(y1 - y0, z1 - z0, y2 - y0, z2 - z0, y3 - y0, z3 - z0);
                kind = n > 0 ? 5 : n < 0 ? 4 : 6;
                plane = x0;
            }
            if (kind < 6) {
                // Even kinds face the negative way: seen from below their highest plane; odd ones from above their lowest.
                faces.planes[kind] = (kind & 1) == 0 ? Math.max(faces.planes[kind], plane) : Math.min(faces.planes[kind], plane);
            }
            kinds[q] = (byte) kind;
            faces.counts[kind] += 4;
            ordered &= kind >= last;
            last = kind;
        }
        if (!ordered) {
            int[] starts = new int[Faces.GROUPS];
            for (int g = 1; g < Faces.GROUPS; g++) {
                starts[g] = starts[g - 1] + faces.counts[g - 1] * stride;
            }
            int[] sorted = new int[quads * 4 * stride];
            int quad = 4 * stride;
            for (int q = 0; q < quads; q++) {
                System.arraycopy(data, q * quad, sorted, starts[kinds[q]], quad);
                starts[kinds[q]] += quad;
            }
            System.arraycopy(sorted, 0, data, 0, sorted.length);
        }
        return faces;
    }

    /**
     * The normal's component along the quad's own axis, from its corners relative to the first in the other two axes
     * (u, v in the order that makes u x v that axis): from the first triangle, or the second where that has no area.
     */
    private static float normal(float u1, float v1, float u2, float v2, float u3, float v3) {
        float n = u1 * v2 - v1 * u2;
        return n != 0 ? n : u2 * v3 - v2 * u3;
    }

    /** Quads in the compact format, made by {@link #pack} on any thread: 5 ints a vertex, as they go to the GPU. */
    public static final class Packed {
        final int[] data;
        final int vertices;
        /** How they face, if they were {@link #group grouped}. */
        final Faces faces;
        /** The block atlas's animated sprites they show ({@link AnimatedSprites#mask}). */
        final long sprites;

        private Packed(int[] data, int vertices, Faces faces, long sprites) {
            this.data = data;
            this.vertices = vertices;
            this.faces = faces;
            this.sprites = sprites;
        }
    }

    /**
     * Whether sections' quads are worth packing ahead of compiling: the Vulkan renderer draws and Compact Terrain is
     * on. Render thread; {@link #add} asks again, as the setting may change before the list is compiled.
     */
    public static boolean packing() {
        return GL.renderer != null && on();
    }

    /**
     * The quads of a Tessellator's buffer ({@code raw}, 8 ints a vertex: x, y, z, u, v as floats, colour, normal, and
     * the lightmap coordinate as two shorts) in the compact format, as {@code Geometry} makes them from the arrays
     * {@code Tessellator.draw} hands to OpenGL, bit for bit; null if a vertex doesn't fit the format, as then the
     * list keeps them in full. With {@code opaque}, the quads are first put in order of the way they face
     * ({@link #group}; in {@code raw} too). Any thread: it reads nothing else.
     */
    public static Packed pack(int[] raw, int vertices, boolean opaque) {
        vertices &= ~3;
        Faces faces = opaque ? group(raw, vertices, 8) : null;
        long sprites = AnimatedSprites.mask(raw, vertices, 8, 3);
        int[] table = blocks;
        int[] data = new int[vertices * 5];
        for (int i = 0, from = 0, to = 0; i < vertices; i++, from += 8, to += 5) {
            int x = Math.round((Float.intBitsToFloat(raw[from]) + 8f) * 2048f);
            int y = Math.round((Float.intBitsToFloat(raw[from + 1]) + 8f) * 2048f);
            int z = Math.round((Float.intBitsToFloat(raw[from + 2]) + 8f) * 2048f);
            int light = raw[from + 7];
            // The two shorts as OpenGL reads GL_SHORT texture coordinates: signed.
            int block = (short) light;
            int sky = light >> 16;
            int stamp = 0;
            if (table != null) {
                stamp = block(table, block, sky);
                block &= 0xFF;
                sky &= 0xFF;
            }
            if ((x | y | z) >>> 16 != 0 || (block | sky) >>> 8 != 0) {
                return null;
            }
            data[to] = x | y << 16;
            data[to + 1] = z | (block | sky << 8) << 16;
            data[to + 2] = raw[from + 5];
            if (table != null) {
                data[to + 3] = texCoord(Float.intBitsToFloat(raw[from + 3]), Float.intBitsToFloat(raw[from + 4]));
                data[to + 4] = stamp;
            } else {
                data[to + 3] = raw[from + 3];
                data[to + 4] = raw[from + 4];
            }
        }
        return new Packed(data, vertices, faces, sprites);
    }

    /**
     * Adds packed quads to the chunk section's display list being compiled, as the Tessellator's draw of them would
     * (the game patches call this between the game's glNewList and glEndList). False if they can't be: no list is
     * being compiled, or Compact Terrain is off now; then the caller draws them the game's way. Render thread.
     */
    public static boolean add(Packed packed) {
        return on() && Geometry.addCompact(packed.data, packed.vertices, packed.faces, packed.sprites);
    }
}
