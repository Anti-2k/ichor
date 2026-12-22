package dev.lich.ichor.pack;

import java.util.Locale;
import java.util.Properties;

/**
 * A font as OptiFine draws it: an ASCII page of any size (a resource pack's {@code mcpatcher/font/ascii.png}, say 256
 * or 512 pixels wide), each character's width worked out as a fraction of a GUI pixel, overridden by the font's
 * {@code .properties} ({@code width.<n>}), the bold offset and whether text is blended. Made by each version's
 * {@code pack.Fonts} when the font texture is read.
 */
public final class HdFont {
    /** Width per ASCII page index, in GUI pixels. */
    public final float[] widths = new float[256];
    public final float offsetBold;
    public final boolean blend;

    /**
     * The font of an ASCII page's ARGB pixels and its properties (null for none). The width of a character is its last
     * column with a pixel more than 16 opaque (the game: any pixel not fully clear).
     */
    public HdFont(int[] argb, int imageWidth, int imageHeight, Properties props) {
        int cellWidth = imageWidth / 16;
        int cellHeight = imageHeight / 16;
        float kx = imageWidth / 128.0F;
        float bold = 1.0F / Math.clamp(kx, 1.0F, 2.0F);
        float boldConfig = props == null ? -1.0F : Formats.parseFloat(props.getProperty("offsetBold"), -1.0F);
        offsetBold = boldConfig >= 0.0F ? boldConfig : bold;
        blend = props != null && bool(props.getProperty("blend"));
        for (int k = 0; k < 256; k++) {
            int cx = k % 16;
            int cy = k / 16;
            int px;
            for (px = cellWidth - 1; px >= 0; px--) {
                int x = cx * cellWidth + px;
                boolean clear = true;
                for (int py = 0; py < cellHeight && clear; py++) {
                    int at = (cy * cellHeight + py) * imageWidth + x;
                    if (at < argb.length && (argb[at] >> 24 & 255) > 16) {
                        clear = false;
                    }
                }
                if (!clear) {
                    break;
                }
            }
            if (k == 32) {
                px = cellWidth <= 8 ? (int) (2.0F * kx) : (int) (1.5F * kx);
            }
            widths[k] = (px + 1) / kx + 1.0F;
        }
        if (props != null) {
            for (String key : props.stringPropertyNames()) {
                if (!key.startsWith("width.")) {
                    continue;
                }
                int index = Formats.parseInt(key.substring("width.".length()), -1);
                float width = Formats.parseFloat(props.getProperty(key), -1.0F);
                if (index >= 0 && index < 256 && width >= 0.0F) {
                    widths[index] = width;
                }
            }
        }
    }

    /** A switch: true and on, false and off. */
    private static boolean bool(String value) {
        if (value == null) {
            return false;
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        return v.equals("true") || v.equals("on");
    }

    /** The properties file of a font texture ({@code ascii.png} gives {@code ascii.properties}), or null. */
    public static String propertiesPath(String texturePath) {
        return texturePath.endsWith(".png") ? texturePath.substring(0, texturePath.length() - 4) + ".properties" : null;
    }

    /** Where a pack's font is: a font texture under textures/ looked for under mcpatcher/. */
    public static String hdPath(String path) {
        return path.startsWith("textures/") ? "mcpatcher/" + path.substring("textures/".length()) : null;
    }
}
