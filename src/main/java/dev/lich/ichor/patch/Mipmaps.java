package dev.lich.ichor.patch;

/**
 * The game's mipmap levels of a sprite ({@code TextureUtil.generateMipmapData}, the same on both versions), to the same
 * bits: each pixel is four of the level above averaged with the gamma taken out, twenty {@code Math.pow} a pixel in the
 * game. The sixteen of them that take the gamma out only ever see 256 values, so they come from a table here, as does
 * the result for four equal components. It also shares no buffer, as the game's does.
 */
public final class Mipmaps {
    private static final float[] LINEAR = new float[256];
    /** {@link #average} of four equal components. */
    private static final int[] EQUAL = new int[256];

    static {
        for (int i = 0; i < 256; i++) {
            LINEAR[i] = (float) Math.pow((float) i / 255.0F, 2.2);
        }
        for (int i = 0; i < 256; i++) {
            EQUAL[i] = average(LINEAR[i], LINEAR[i], LINEAR[i], LINEAR[i]);
        }
    }

    private Mipmaps() {
    }

    /** The levels 0 to {@code count} of an image {@code width} wide; those {@code given} (a pack's own) are kept. */
    public static int[][] generate(int count, int width, int[][] given) {
        int[][] levels = new int[count + 1][];
        levels[0] = given[0];
        if (count <= 0) {
            return levels;
        }
        // As the game has it: only as many pixels as there are levels are looked at for a transparent one.
        boolean transparent = false;
        for (int i = 0; i < given.length; i++) {
            if (given[0][i] >> 24 == 0) {
                transparent = true;
                break;
            }
        }
        for (int level = 1; level <= count; level++) {
            if (given[level] != null) {
                levels[level] = given[level];
                continue;
            }
            int[] above = levels[level - 1];
            int[] pixels = new int[above.length >> 2];
            int w = width >> level;
            int h = pixels.length / w;
            int row = w << 1;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int at = 2 * (x + y * row);
                    int a = above[at];
                    int b = above[at + 1];
                    int c = above[at + row];
                    int d = above[at + 1 + row];
                    pixels[x + y * w] = transparent ? blendTransparent(a, b, c, d)
                            : component(a, b, c, d, 24) << 24 | component(a, b, c, d, 16) << 16 | component(a, b, c, d, 8) << 8 | component(a, b, c, d, 0);
                }
            }
            levels[level] = pixels;
        }
        return levels;
    }

    private static int component(int a, int b, int c, int d, int shift) {
        int ca = a >> shift & 255;
        int cb = b >> shift & 255;
        int cc = c >> shift & 255;
        int cd = d >> shift & 255;
        if (ca == cb && ca == cc && ca == cd) {
            return EQUAL[ca];
        }
        return average(LINEAR[ca], LINEAR[cb], LINEAR[cc], LINEAR[cd]);
    }

    private static int average(float a, float b, float c, float d) {
        float mean = (float) Math.pow((double) (a + b + c + d) * 0.25, 0.45454545454545453);
        return (int) ((double) mean * 255.0);
    }

    /** With transparent pixels, which add nothing to the colour but still count, and a faint result made transparent. */
    private static int blendTransparent(int a, int b, int c, int d) {
        if ((a >> 24 | b >> 24 | c >> 24 | d >> 24) == 0) {
            return 0;
        }
        float alpha = 0;
        float red = 0;
        float green = 0;
        float blue = 0;
        for (int i = 0; i < 4; i++) {
            int pixel = i == 0 ? a : i == 1 ? b : i == 2 ? c : d;
            if (pixel >> 24 != 0) {
                alpha += LINEAR[pixel >> 24 & 255];
                red += LINEAR[pixel >> 16 & 255];
                green += LINEAR[pixel >> 8 & 255];
                blue += LINEAR[pixel & 255];
            }
        }
        int opacity = encode(alpha / 4.0F);
        if (opacity < 96) {
            opacity = 0;
        }
        return opacity << 24 | encode(red / 4.0F) << 16 | encode(green / 4.0F) << 8 | encode(blue / 4.0F);
    }

    private static int encode(float linear) {
        return linear == 0 ? 0 : (int) (Math.pow(linear, 0.45454545454545453) * 255.0);
    }
}
