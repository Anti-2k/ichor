package dev.lich.ichor.pack;

import java.awt.image.BufferedImage;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * OptiFine's built-in connected textures, which it uses where no resource pack replaces the vanilla texture: glass, the
 * 16 stained glasses and their panes connect ({@code ctm}), and sandstone's side loses its top band under more
 * sandstone ({@code top}). Their tiles are made from the game's own textures as the sprites load ({@link #generate}): a
 * glass tile is the texture with some of its edges and corners painted over with its most common inner pixel (clear for
 * glass, the tint for stained glass), the sandstone tile has its top three rows from the bottom three. Bookshelves have
 * no built-in rule: their tiles can't be made from the texture.
 */
public final class CtmDefaults {
    private static final String FOLDER = "mcpatcher/ctm/default/";
    private static final String GLASS_TILES = "0-11 16-27 32-43 48-58";
    private static final String[] COLOURS = {"white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "silver",
            "cyan", "purple", "blue", "brown", "green", "red", "black"};
    /** A tile's name below {@link #FOLDER}: a stained glass's folder or none, and the tile's number. */
    private static final Pattern TILE = Pattern.compile("(?:.*:)?" + FOLDER + "(?:(\\d+)_glass_([a-z_]+)/)?(\\d+)");
    private static final int TOP = 1, BOTTOM = 2, LEFT = 4, RIGHT = 8, TOP_LEFT = 16, TOP_RIGHT = 32, BOTTOM_LEFT = 64, BOTTOM_RIGHT = 128;
    /** The parts of the frame each of the 47 glass tiles paints over, in the order of {@link #GLASS_TILES}. */
    private static final int[] MASKS = {0, 8, 12, 4, 10, 6, 11, 14, 47, 143, 95, 63, 2, 138, 206, 70, 9, 5, 13, 7, 31, 79, 207, 175, 3,
            171, 255, 87, 139, 78, 43, 142, 127, 191, 111, 159, 1, 41, 61, 21, 45, 23, 29, 71, 223, 239, 15};
    /** Tile number to its place in {@link #MASKS}. */
    private static final Map<Integer, Integer> GLASS = new HashMap<>();

    static {
        int i = 0;
        for (int[] range : new int[][]{{0, 11}, {16, 27}, {32, 43}, {48, 58}}) {
            for (int t = range[0]; t <= range[1]; t++) {
                GLASS.put(t, i++);
            }
        }
    }

    private CtmDefaults() {
    }

    /** The built-in rules for the textures no pack of {@code files} replaces, as paths and properties. */
    public static List<Map.Entry<String, Properties>> rules(PackFiles files) {
        List<Map.Entry<String, Properties>> rules = new ArrayList<>();
        if (!files.has("textures/blocks/glass.png")) {
            rules.add(rule(FOLDER + "glass.properties", "matchBlocks=20", "method=ctm", "tiles=" + GLASS_TILES, "connect=block"));
            rules.add(rule(FOLDER + "glasspane.properties", "matchBlocks=102", "method=ctm", "tiles=" + GLASS_TILES, "connect=block"));
        }
        if (!files.has("textures/blocks/sandstone_normal.png")) {
            rules.add(rule(FOLDER + "sandstone.properties", "matchTiles=sandstone_normal", "metadata=0", "method=top", "tiles=66",
                    "connect=tile"));
        }
        for (int i = 0; i < COLOURS.length; i++) {
            String c = COLOURS[i];
            if (!files.has("textures/blocks/glass_" + c + ".png")) {
                String folder = FOLDER + i + "_glass_" + c + "/";
                rules.add(rule(folder + "glass_" + c + ".properties", "matchBlocks=95", "metadata=" + i, "connect=block", "method=ctm",
                        "tiles=" + GLASS_TILES));
                rules.add(rule(folder + "glass_pane_" + c + ".properties", "matchBlocks=160", "metadata=" + i, "connect=block",
                        "method=ctm", "tiles=" + GLASS_TILES));
            }
        }
        // The default pack's paths are sorted as a pack's are.
        rules.sort(Map.Entry.comparingByKey());
        return rules;
    }

    private static Map.Entry<String, Properties> rule(String path, String... lines) {
        Properties p = new Properties();
        for (String line : lines) {
            int equals = line.indexOf('=');
            p.setProperty(line.substring(0, equals), line.substring(equals + 1));
        }
        return new AbstractMap.SimpleImmutableEntry<>(path, p);
    }

    /**
     * The vanilla texture a built-in tile is made from (a path within assets/minecraft), or null if {@code sprite} (a
     * sprite's name, with or without a domain) isn't one.
     */
    public static String base(String sprite) {
        Matcher m = TILE.matcher(sprite);
        if (!m.matches()) {
            return null;
        }
        int tile = Integer.parseInt(m.group(3));
        if (m.group(2) != null) {
            return GLASS.containsKey(tile) ? "textures/blocks/glass_" + m.group(2) + ".png" : null;
        }
        if (tile == 66) {
            return "textures/blocks/sandstone_normal.png";
        }
        return GLASS.containsKey(tile) ? "textures/blocks/glass.png" : null;
    }

    /** The built-in tile {@code sprite} made from its vanilla texture {@code image}; other sizes than 16 are left as they are. */
    public static BufferedImage generate(BufferedImage image, String sprite) {
        Matcher m = TILE.matcher(sprite);
        if (!m.matches() || image.getWidth() != 16 || image.getHeight() != 16) {
            return image;
        }
        int tile = Integer.parseInt(m.group(3));
        BufferedImage out = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                out.setRGB(x, y, image.getRGB(x, y));
            }
        }
        if (m.group(2) == null && tile == 66) {
            for (int y = 0; y < 3; y++) {
                for (int x = 0; x < 16; x++) {
                    out.setRGB(x, y, image.getRGB(x, 13 + y));
                }
            }
            return out;
        }
        Integer place = GLASS.get(tile);
        if (place == null) {
            return image;
        }
        int mask = MASKS[place];
        int inner = innerColour(image);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int part = part(x, y);
                if ((mask & part) != 0) {
                    out.setRGB(x, y, inner);
                }
            }
        }
        return out;
    }

    /** The frame part a pixel belongs to (an edge without its ends, or a corner), or 0 inside. */
    private static int part(int x, int y) {
        boolean top = y == 0, bottom = y == 15, left = x == 0, right = x == 15;
        if (top && left) {
            return TOP_LEFT;
        }
        if (top && right) {
            return TOP_RIGHT;
        }
        if (bottom && left) {
            return BOTTOM_LEFT;
        }
        if (bottom && right) {
            return BOTTOM_RIGHT;
        }
        return top ? TOP : bottom ? BOTTOM : left ? LEFT : right ? RIGHT : 0;
    }

    /** The most common pixel inside the frame (the first in row order among equals). */
    private static int innerColour(BufferedImage image) {
        Map<Integer, Integer> counts = new HashMap<>();
        int best = 0;
        int bestCount = 0;
        for (int y = 1; y < 15; y++) {
            for (int x = 1; x < 15; x++) {
                int argb = image.getRGB(x, y);
                // Fully clear pixels count as one colour whatever their RGB.
                if (argb >>> 24 == 0) {
                    argb = 0;
                }
                int n = counts.merge(argb, 1, Integer::sum);
                if (n > bestCount) {
                    best = argb;
                    bestCount = n;
                }
            }
        }
        return best;
    }
}
