package dev.lich.ichor.patch;

/**
 * Closed chests as quads for a chunk section's mesh (Fast Chests, as Enhanced Block Entities): the boxes of the game's
 * {@code ModelChest} and {@code ModelLargeChest}, placed as {@code TileEntityChestRenderer} and
 * {@code TileEntityEnderChestRenderer} place them (the same in 1.7.10 and 1.8.9), with their faces' texture coordinates
 * as {@code ModelBox} gives them. The game draws a chest with its standard item lighting (two directional lights fixed
 * in the world, an ambient of 0.4) and the light of the chest's block: here each face gets that shade as its colour,
 * and the version's caller the block's light, so the mesh looks as the game's draw (texture coordinates aside: the
 * chest's texture is a sprite of the block atlas, so far away chests use its mipmaps). Any thread.
 */
public final class ChestModels {
    private ChestModels() {
    }

    /** Where a quad's vertices go. */
    public interface Sink {
        /** A vertex at x, y, z (world coordinates) with u, v of the chest texture (0 to 1) and the face's shade. */
        void vertex(double x, double y, double z, float u, float v, float shade);
    }

    // RenderHelper's two lights, as directions in the world (the game sets them while the camera's view is the matrix).
    private static final double[] LIGHT0 = normalize(0.20000000298023224, 1.0, -0.699999988079071);
    private static final double[] LIGHT1 = normalize(-0.20000000298023224, 1.0, 0.699999988079071);

    /**
     * The boxes of the closed model, as {@code ModelRenderer.addBox}: texture offset u, v; the box's corner and size;
     * the part's rotation point (lid, knob, base). The large chest is 30 wide.
     */
    private static final int[][] SMALL = {
            {0, 0, 0, -5, -14, 14, 5, 14, 1, 7, 15},
            {0, 0, -1, -2, -15, 2, 4, 1, 8, 7, 15},
            {0, 19, 0, 0, 0, 14, 10, 14, 1, 6, 1},
    };
    private static final int[][] LARGE = {
            {0, 0, 0, -5, -14, 30, 5, 14, 1, 7, 15},
            {0, 0, -1, -2, -15, 2, 4, 1, 16, 7, 15},
            {0, 19, 0, 0, 0, 30, 10, 14, 1, 6, 1},
    };

    /**
     * The quads of a closed chest at block x, y, z facing as its metadata says (2 to 5), large when {@code large}
     * (the other half at x + 1 or z + 1, {@code alongX} for x + 1).
     */
    public static void chest(Sink sink, int x, int y, int z, int meta, boolean large, boolean alongX) {
        int angle = switch (meta) {
            case 2 -> 180;
            case 4 -> 90;
            case 5 -> -90;
            default -> 0;
        };
        double shiftX = meta == 2 && large && alongX ? 1 : 0;
        double shiftZ = meta == 5 && large && !alongX ? -1 : 0;
        int cos = angle == 0 ? 1 : angle == 180 ? -1 : 0;
        int sin = angle == 90 ? 1 : angle == -90 ? -1 : 0;
        float texWidth = large ? 128 : 64;
        float texHeight = 64;
        double[] p = new double[24];
        for (int[] box : large ? LARGE : SMALL) {
            // ModelBox's eight corners, in the model's sixteenths, moved to the part's rotation point.
            double x1 = box[2] + box[8], y1 = box[3] + box[9], z1 = box[4] + box[10];
            double x2 = x1 + box[5], y2 = y1 + box[6], z2 = z1 + box[7];
            double[][] corners = {
                    {x1, y1, z1}, {x2, y1, z1}, {x2, y2, z1}, {x1, y2, z1},
                    {x1, y1, z2}, {x2, y1, z2}, {x2, y2, z2}, {x1, y2, z2},
            };
            for (int i = 0; i < 8; i++) {
                // The renderer's transform: translate(x, y + 1, z + 1), scale(1, -1, -1), translate(0.5), the large
                // chest's shift, rotate about y, translate(-0.5); the part's vertices are in sixteenths.
                double px = corners[i][0] / 16 - 0.5;
                double py = corners[i][1] / 16 - 0.5;
                double pz = corners[i][2] / 16 - 0.5;
                double rx = px * cos + pz * sin;
                double rz = -px * sin + pz * cos;
                p[i * 3] = x + rx + shiftX + 0.5;
                p[i * 3 + 1] = y + 1 - (py + 0.5);
                p[i * 3 + 2] = z + 1 - (rz + shiftZ + 0.5);
            }
            int u = box[0], v = box[1], w = box[5], h = box[6], d = box[7];
            // ModelBox's quads: the corners in its order, and each quad's texture rectangle (u1, v1, u2, v2).
            quad(sink, p, 5, 1, 2, 6, u + d + w, v + d, u + d + w + d, v + d + h, texWidth, texHeight);
            quad(sink, p, 0, 4, 7, 3, u, v + d, u + d, v + d + h, texWidth, texHeight);
            quad(sink, p, 5, 4, 0, 1, u + d, v, u + d + w, v + d, texWidth, texHeight);
            quad(sink, p, 2, 3, 7, 6, u + d + w, v + d, u + d + w + w, v, texWidth, texHeight);
            quad(sink, p, 1, 0, 3, 2, u + d, v + d, u + d + w, v + d + h, texWidth, texHeight);
            quad(sink, p, 4, 5, 6, 7, u + d + w + d, v + d, u + d + w + d + w, v + d + h, texWidth, texHeight);
        }
    }

    /** One of ModelBox's quads: TexturedQuad's texture corners and normal, the shade of its face. */
    private static void quad(Sink sink, double[] p, int a, int b, int c, int e, int u1, int v1, int u2, int v2, float texWidth,
                             float texHeight) {
        // TexturedQuad.draw: the normal is (v1 - v2) x (v1 - v0), here of the placed corners (the transform has no
        // mirroring: two of its scales are -1).
        double ax = p[b * 3] - p[a * 3], ay = p[b * 3 + 1] - p[a * 3 + 1], az = p[b * 3 + 2] - p[a * 3 + 2];
        double bx = p[b * 3] - p[c * 3], by = p[b * 3 + 1] - p[c * 3 + 1], bz = p[b * 3 + 2] - p[c * 3 + 2];
        double nx = by * az - bz * ay;
        double ny = bz * ax - bx * az;
        double nz = bx * ay - by * ax;
        double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
        float shade = 0.4f;
        if (length > 0) {
            nx /= length;
            ny /= length;
            nz /= length;
            shade = (float) Math.min(1.0, 0.4 + 0.6 * (Math.max(0, nx * LIGHT0[0] + ny * LIGHT0[1] + nz * LIGHT0[2])
                    + Math.max(0, nx * LIGHT1[0] + ny * LIGHT1[1] + nz * LIGHT1[2])));
        }
        float su1 = u1 / texWidth, sv1 = v1 / texHeight, su2 = u2 / texWidth, sv2 = v2 / texHeight;
        sink.vertex(p[a * 3], p[a * 3 + 1], p[a * 3 + 2], su2, sv1, shade);
        sink.vertex(p[b * 3], p[b * 3 + 1], p[b * 3 + 2], su1, sv1, shade);
        sink.vertex(p[c * 3], p[c * 3 + 1], p[c * 3 + 2], su1, sv2, shade);
        sink.vertex(p[e * 3], p[e * 3 + 1], p[e * 3 + 2], su2, sv2, shade);
    }

    private static double[] normalize(double x, double y, double z) {
        double length = Math.sqrt(x * x + y * y + z * z);
        return new double[]{x / length, y / length, z / length};
    }

    /** Whether the game shows chests' Christmas textures: from the 24th to the 26th of December, as its renderer. */
    public static boolean christmas() {
        java.util.Calendar now = java.util.Calendar.getInstance();
        return now.get(java.util.Calendar.MONTH) + 1 == 12 && now.get(java.util.Calendar.DAY_OF_MONTH) >= 24
                && now.get(java.util.Calendar.DAY_OF_MONTH) <= 26;
    }
}
