package dev.lich.ichor.patch;

import dev.lich.ichor.gl.QuadBatch;

import java.util.ArrayList;
import java.util.List;

/**
 * Maps in item frames drawn together (Fast Item Frames with Vulkan, as ImmediatelyFast's map atlas): each map the game
 * keeps as a texture of its own also gets a square of a shared texture once it hangs in a frame, so a wall of maps is
 * one draw at the end of the frame's entities instead of a texture, blending and a draw for each, and their markers
 * another. The version's {@code ItemFrames} uploads the maps and sets the state. Render thread only.
 */
public final class MapAtlas {
    /** Pixels of a map and of a page of them. */
    public static final int MAP = 128;
    public static final int PAGE = 2048;
    private static final int SIDE = PAGE / MAP;
    /** How far inside its square a map is sampled, in pixels, so that rounding never reaches its neighbour's. */
    private static final float INSET = 0.01f;

    /** What the Mixin keeps on each of the game's map textures. */
    public interface Holder {
        Entry ichor$map();
    }

    /** A map's place in the pages. */
    public static final class Entry {
        private int index;
        private int world = -1;
        private boolean dirty = true;

        /** The game worked the map's colours out again. */
        public void changed() {
            dirty = true;
        }
    }

    /** The version's textures. */
    public interface Textures {
        /** A new texture of {@link #PAGE} pixels. */
        int create();

        /** Uploads a map's colours with its corner at x, y. */
        void upload(int texture, int[] colors, int x, int y);
    }

    private static final class Page {
        final int texture;
        final QuadBatch quads = new QuadBatch();

        Page(int texture) {
            this.texture = texture;
        }
    }

    private static final List<Page> PAGES = new ArrayList<>();
    private static final QuadBatch ICONS = new QuadBatch();
    private static final float[] corners = new float[20];
    private static int used;
    private static int world;
    private static boolean pending;

    private MapAtlas() {
    }

    /** The game dropped its map textures (another world): the squares are free again. */
    public static void clear() {
        world++;
        used = 0;
    }

    /** Keeps a map to draw as the game's {@code MapItemRenderer} would now; its colours are uploaded if they changed. */
    public static void map(Entry entry, int[] colors, Textures textures) {
        if (entry.world != world) {
            entry.world = world;
            entry.index = used++;
            entry.dirty = true;
        }
        int number = entry.index / (SIDE * SIDE);
        while (PAGES.size() <= number) {
            PAGES.add(new Page(textures.create()));
        }
        Page page = PAGES.get(number);
        int x = entry.index % SIDE * MAP;
        int y = entry.index / SIDE % SIDE * MAP;
        if (entry.dirty) {
            entry.dirty = false;
            textures.upload(page.texture, colors, x, y);
        }
        float u0 = (x + INSET) / PAGE;
        float v0 = (y + INSET) / PAGE;
        float u1 = (x + MAP - INSET) / PAGE;
        float v1 = (y + MAP - INSET) / PAGE;
        corner(0, 0, MAP, -0.01f, u0, v1);
        corner(1, MAP, MAP, -0.01f, u1, v1);
        corner(2, MAP, 0, -0.01f, u1, v0);
        corner(3, 0, 0, -0.01f, u0, v0);
        page.quads.quad(corners);
        pending = true;
    }

    /** Keeps a marker on the map: its type, place and turn as the map has them, {@code depth} from the game's count. */
    public static void icon(int type, int mapX, int mapZ, int turn, float depth) {
        // The game's matrix: to the place, turned, scaled by 4, 4, 3, then -0.125, 0.125.
        double angle = Math.toRadians(turn * 360 / 16.0F);
        float cos = (float) Math.cos(angle);
        float sin = (float) Math.sin(angle);
        float x = mapX / 2.0F + 64.0F;
        float y = mapZ / 2.0F + 64.0F;
        float z = -0.02F + 3.0F * depth;
        float u0 = type % 4 / 4.0F;
        float v0 = type / 4 / 4.0F;
        float u1 = u0 + 0.25F;
        float v1 = v0 + 0.25F;
        iconCorner(0, x, y, z, cos, sin, -1, 1, u0, v0);
        iconCorner(1, x, y, z, cos, sin, 1, 1, u1, v0);
        iconCorner(2, x, y, z, cos, sin, 1, -1, u1, v1);
        iconCorner(3, x, y, z, cos, sin, -1, -1, u0, v1);
        ICONS.quad(corners);
        pending = true;
    }

    private static void iconCorner(int i, float x, float y, float z, float cos, float sin, float cornerX, float cornerY, float u, float v) {
        float px = 4.0F * (cornerX - 0.125F);
        float py = 4.0F * (cornerY + 0.125F);
        corner(i, x + cos * px - sin * py, y + sin * px + cos * py, z, u, v);
    }

    private static void corner(int i, float x, float y, float z, float u, float v) {
        int at = i * 5;
        corners[at] = x;
        corners[at + 1] = y;
        corners[at + 2] = z;
        corners[at + 3] = u;
        corners[at + 4] = v;
    }

    /** Whether maps wait to be drawn. */
    public static boolean pending() {
        return pending;
    }

    /** Draws the maps, {@code bind} binding each page. */
    public static void drawMaps(java.util.function.IntConsumer bind) {
        for (Page page : PAGES) {
            if (!page.quads.isEmpty()) {
                bind.accept(page.texture);
                page.quads.draw();
            }
        }
    }

    /** Draws the markers, after the maps. */
    public static void drawIcons() {
        ICONS.draw();
        pending = false;
    }

    public static boolean hasIcons() {
        return !ICONS.isEmpty();
    }
}
