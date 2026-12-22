package dev.lich.ichor.patch;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/** {@link Mipmaps} against the game's arithmetic written out, on random images with and without transparency. */
class MipmapsTest {
    @Test
    void sameAsTheGame() {
        Random random = new Random(1);
        for (int n = 0; n < 400; n++) {
            int width = 16 << random.nextInt(3);
            int[][] given = new int[5][];
            given[0] = new int[width * width * (1 + random.nextInt(2))];
            int kind = n % 4;
            int flat = random.nextInt();
            for (int i = 0; i < given[0].length; i++) {
                int pixel = kind == 3 && random.nextInt(8) != 0 ? flat : random.nextInt();
                given[0][i] = kind == 0 ? pixel | 0xFF000000 : kind == 1 && random.nextBoolean() ? pixel & 0xFFFFFF : pixel;
            }
            if (kind == 1) {
                given[0][0] &= 0xFFFFFF;
            }
            if (n % 7 == 0) {
                given[2] = new int[given[0].length >> 4];
                given[2][0] = random.nextInt();
            }
            int[][] expected = game(4, width, given);
            int[][] actual = Mipmaps.generate(4, width, given);
            for (int level = 0; level <= 4; level++) {
                assertArrayEquals(expected[level], actual[level], "image " + n + " level " + level);
            }
        }
    }

    private static int[][] game(int count, int width, int[][] given) {
        int[][] levels = new int[count + 1][];
        levels[0] = given[0];
        boolean transparent = false;
        for (int i = 0; i < given.length; i++) {
            transparent |= given[0][i] >> 24 == 0;
        }
        for (int level = 1; level <= count; level++) {
            if (given[level] != null) {
                levels[level] = given[level];
                continue;
            }
            int[] above = levels[level - 1];
            levels[level] = new int[above.length >> 2];
            int w = width >> level;
            for (int x = 0; x < w; x++) {
                for (int y = 0; y < levels[level].length / w; y++) {
                    int at = 2 * (x + y * 2 * w);
                    levels[level][x + y * w] = blend(new int[] {above[at], above[at + 1], above[at + 2 * w], above[at + 1 + 2 * w]}, transparent);
                }
            }
        }
        return levels;
    }

    private static int blend(int[] pixels, boolean transparent) {
        int result = 0;
        for (int shift = 24; shift >= 0; shift -= 8) {
            float sum = 0;
            for (int pixel : pixels) {
                if (!transparent || pixel >> 24 != 0) {
                    sum += (float) Math.pow((double) ((float) (pixel >> shift & 255) / 255.0F), 2.2D);
                }
            }
            int value;
            if (transparent) {
                value = (int) (Math.pow((double) (sum / 4.0F), 0.45454545454545453D) * 255.0D);
                if (shift == 24 && value < 96) {
                    value = 0;
                }
            } else {
                value = (int) ((double) (float) Math.pow((double) sum * 0.25D, 0.45454545454545453D) * 255.0D);
            }
            result |= value << shift;
        }
        return result;
    }
}
