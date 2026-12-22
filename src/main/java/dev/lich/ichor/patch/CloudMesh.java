package dev.lich.ichor.patch;

import dev.lich.ichor.Config;
import org.lwjgl.opengl.GL11;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;

/**
 * Fancy clouds as a cached mesh. The game rebuilds its 3D clouds through the Tessellator every frame (twice, for its
 * depth pass and its colour pass), about two thirds of the render thread's time in a plain world. This builds the
 * same boxes once, into display lists, and rebuilds them only when the clouds or the camera have moved a few cells
 * from where the mesh was centred, or the texture changed; each frame then only moves the mesh by the fraction of a
 * cell it's off.
 * <p>
 * The mesh is in cloud cells (12 by 12 blocks, 4 high), the units the game draws them in after scaling by 12. Where
 * the game draws every side of every 8 by 8 cell tile and lets the texture hide the empty ones, this draws only the
 * sides between a cloud cell and an empty one, and merges runs of cells into one quad: a fraction of the vertices.
 * The faces are four display lists, one per shade (the game darkens bottoms, and sides facing x and z, by a fixed
 * factor), so the cloud colour of the time of day is a {@code glColor} before each and never needs a rebuild.
 * <p>
 * Called by the version's patch of {@code RenderGlobal.renderCloudsFancy}, which sets the state and the colour around
 * {@link #draw}. Render thread only.
 */
public final class CloudMesh {
    public static final int BOTTOM = 0;
    public static final int TOP = 1;
    public static final int SIDE_X = 2;
    public static final int SIDE_Z = 3;
    /** The game's shade per face group: bottoms 0.7, tops 1, sides facing x 0.9, facing z 0.8. */
    private static final float[] SHADE = {0.7f, 1.0f, 0.9f, 0.8f};

    /** Cells the camera may move from the mesh's centre before it's rebuilt. */
    private static final int SLACK = 3;
    /** The game's cloud texture coordinates: one texel of a 256 by 256 texture per cell. */
    private static final float TEXEL = 1 / 256f;
    /** The game's inset of the far faces of a cell, so they don't fight with the near faces of the next one. */
    private static final float INSET = 1 / 1024f;
    private static final float HEIGHT = 4;

    /** Which of the 256 by 256 cells hold a cloud, from the texture's alpha; null until a texture was read. */
    private static boolean[] cells;
    private static int lists;
    private static boolean built;
    private static int centreX;
    private static int centreZ;
    private static int builtRadius;

    private CloudMesh() {
    }

    /**
     * Reads the cloud texture (the version's patch passes it on every resource reload). A cell is a cloud where its
     * texel isn't cut by the alpha test (alpha over 0.1), however large the texture is.
     */
    public static void readTexture(InputStream in) throws IOException {
        BufferedImage image = ImageIO.read(in);
        if (image == null) {
            throw new IOException("not an image");
        }
        boolean[] read = new boolean[256 * 256];
        for (int z = 0; z < 256; z++) {
            for (int x = 0; x < 256; x++) {
                int argb = image.getRGB((int) ((x + 0.5) * image.getWidth() / 256), (int) ((z + 0.5) * image.getHeight() / 256));
                read[z * 256 + x] = (argb >>> 24) > 25;
            }
        }
        cells = read;
        built = false;
    }

    /** Whether {@link #readTexture} has succeeded, so the mesh can be drawn; otherwise the game's clouds are drawn. */
    public static boolean ready() {
        return cells != null && !Config.VANILLA_CLOUDS;
    }

    /** The colour factor of face group {@code group} ({@link #BOTTOM} etc.). */
    public static float shade(int group) {
        return SHADE[group];
    }

    /**
     * Makes sure the mesh covers {@code radius} cells around the camera at cell position {@code cellX, cellZ} (the
     * game's wrapped cloud coordinates: the camera's position plus the drift, divided by 12). Draw it moved by
     * {@link #offset}.
     */
    public static void prepare(double cellX, double cellZ, int radius) {
        int x = (int) Math.floor(cellX);
        int z = (int) Math.floor(cellZ);
        if (built && radius == builtRadius && Math.abs(x - centreX) <= SLACK && Math.abs(z - centreZ) <= SLACK) {
            return;
        }
        if (lists == 0) {
            lists = GL11.glGenLists(4);
        }
        centreX = x;
        centreZ = z;
        builtRadius = radius;
        build(radius + SLACK);
        built = true;
    }

    /** Where to draw the mesh relative to the camera, in cells: the mesh centre minus the camera's cell position. */
    public static double offset(double cell, boolean x) {
        return (x ? centreX : centreZ) - cell;
    }

    /** Draws one face group ({@link #BOTTOM} etc.) with the current colour. */
    public static void draw(int group) {
        GL11.glCallList(lists + group);
    }

    private static boolean cloud(int x, int z) {
        return cells[(z & 255) * 256 + (x & 255)];
    }

    /** Builds the four lists for cells centre ± {@code reach}, in coordinates relative to the centre cell. */
    private static void build(int reach) {
        int x0 = centreX - reach;
        int x1 = centreX + reach;
        int z0 = centreZ - reach;
        int z1 = centreZ + reach;

        // Bottoms and tops: runs of cloud cells along x in each row.
        for (int group = BOTTOM; group <= TOP; group++) {
            float y = group == BOTTOM ? 0 : HEIGHT - INSET;
            begin(group);
            for (int z = z0; z < z1; z++) {
                for (int x = x0; x < x1; ) {
                    if (!cloud(x, z)) {
                        x++;
                        continue;
                    }
                    int end = x + 1;
                    while (end < x1 && cloud(end, z)) {
                        end++;
                    }
                    float u0 = x * TEXEL;
                    float u1 = end * TEXEL;
                    float v0 = z * TEXEL;
                    float v1 = (z + 1) * TEXEL;
                    float px0 = x - centreX;
                    float px1 = end - centreX;
                    float pz0 = z - centreZ;
                    float pz1 = z + 1 - centreZ;
                    vertex(px0, y, pz1, u0, v1);
                    vertex(px1, y, pz1, u1, v1);
                    vertex(px1, y, pz0, u1, v0);
                    vertex(px0, y, pz0, u0, v0);
                    x = end;
                }
            }
            end();
        }

        // Sides facing -x and +x: where a cloud cell's neighbour along x is empty, runs along z. The texture is
        // sampled at the cloud cell's centre column, as the game does.
        begin(SIDE_X);
        for (int x = x0; x < x1; x++) {
            float u = (x + 0.5f) * TEXEL;
            for (int side = 0; side < 2; side++) {
                int neighbour = side == 0 ? x - 1 : x + 1;
                float px = side == 0 ? x - centreX : x + 1 - INSET - centreX;
                for (int z = z0; z < z1; ) {
                    if (!cloud(x, z) || cloud(neighbour, z)) {
                        z++;
                        continue;
                    }
                    int end = z + 1;
                    while (end < z1 && cloud(x, end) && !cloud(neighbour, end)) {
                        end++;
                    }
                    float v0 = z * TEXEL;
                    float v1 = end * TEXEL;
                    float pz0 = z - centreZ;
                    float pz1 = end - centreZ;
                    vertex(px, 0, pz1, u, v1);
                    vertex(px, HEIGHT, pz1, u, v1);
                    vertex(px, HEIGHT, pz0, u, v0);
                    vertex(px, 0, pz0, u, v0);
                    z = end;
                }
            }
        }
        end();

        // Sides facing -z and +z, runs along x.
        begin(SIDE_Z);
        for (int z = z0; z < z1; z++) {
            float v = (z + 0.5f) * TEXEL;
            for (int side = 0; side < 2; side++) {
                int neighbour = side == 0 ? z - 1 : z + 1;
                float pz = side == 0 ? z - centreZ : z + 1 - INSET - centreZ;
                for (int x = x0; x < x1; ) {
                    if (!cloud(x, z) || cloud(x, neighbour)) {
                        x++;
                        continue;
                    }
                    int end = x + 1;
                    while (end < x1 && cloud(end, z) && !cloud(end, neighbour)) {
                        end++;
                    }
                    float u0 = x * TEXEL;
                    float u1 = end * TEXEL;
                    float px0 = x - centreX;
                    float px1 = end - centreX;
                    vertex(px0, HEIGHT, pz, u0, v);
                    vertex(px1, HEIGHT, pz, u1, v);
                    vertex(px1, 0, pz, u1, v);
                    vertex(px0, 0, pz, u0, v);
                    x = end;
                }
            }
        }
        end();
    }

    private static void begin(int group) {
        GL11.glNewList(lists + group, GL11.GL_COMPILE);
        GL11.glBegin(GL11.GL_QUADS);
    }

    private static void end() {
        GL11.glEnd();
        GL11.glEndList();
    }

    private static void vertex(float x, float y, float z, float u, float v) {
        GL11.glTexCoord2f(u, v);
        GL11.glVertex3f(x, y, z);
    }
}
