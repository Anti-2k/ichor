package dev.lich.ichor.pack;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Random;

/**
 * Resource packs' main menu panoramas as OptiFine on 1.8.9 has them: folders {@code optifine/gui/background0..99} with
 * a {@code panorama_0.png}, one picked by weight on each resource reload, with its blur passes and overlay gradients.
 * The game's own folder takes part in the draw.
 */
public final class CustomPanorama {
    private static final Random RANDOM = new Random();

    /** The folder to draw from and its settings. */
    public record Panorama(String folder, int blur1, int blur2, int blur3, int overlay1Top, int overlay1Bottom,
                           int overlay2Top, int overlay2Bottom) {
        /** The texture of one of the six faces. */
        public String face(int index) {
            return folder + "/panorama_" + index + ".png";
        }
    }

    private CustomPanorama() {
    }

    /** The panorama for this reload, or null when no pack has one (the game draws its own as always). */
    public static Panorama pick(Formats.Files files) {
        List<String> folders = new ArrayList<>();
        folders.add("textures/gui/title/background");
        for (int i = 0; i < 100; i++) {
            String folder = "optifine/gui/background" + i;
            if (files.has(folder + "/panorama_0.png")) {
                folders.add(folder);
            }
        }
        if (folders.size() == 1) {
            return null;
        }
        Properties[] properties = new Properties[folders.size()];
        for (int i = 0; i < properties.length; i++) {
            properties[i] = Formats.properties(files, (i == 0 ? "optifine/gui" : folders.get(i)) + "/background.properties");
        }
        int[] weights = new int[properties.length];
        int sum = 0;
        for (int i = 0; i < weights.length; i++) {
            Properties p = properties[i] != null ? properties[i] : properties[0];
            weights[i] = p == null ? 1 : Formats.parseInt(p.getProperty("weight"), 1);
            sum += weights[i];
        }
        int index = weights.length - 1;
        if (sum > 0) {
            int r = RANDOM.nextInt(sum);
            int running = 0;
            for (int i = 0; i < weights.length; i++) {
                running += weights[i];
                if (running > r) {
                    index = i;
                    break;
                }
            }
        } else {
            // No folder has a weight: the game's own then.
            index = 0;
        }
        Properties p = properties[index] != null ? properties[index] : properties[0];
        if (p == null) {
            p = new Properties();
        }
        return new Panorama(folders.get(index),
                Formats.parseInt(p.getProperty("blur1"), 64),
                Formats.parseInt(p.getProperty("blur2"), 3),
                Formats.parseInt(p.getProperty("blur3"), 3),
                color(p.getProperty("overlay1.top"), 0x80FFFFFF),
                color(p.getProperty("overlay1.bottom"), 0x00FFFFFF),
                color(p.getProperty("overlay2.top"), 0),
                color(p.getProperty("overlay2.bottom"), 0x80000000));
    }

    /** A colour: hexadecimal ARGB, the low 32 bits of a long. */
    static int color(String value, int fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return (int) Long.parseLong(value.trim(), 16);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** The colours of the game's two gradients over the panorama replaced by the panorama's; null to draw none. */
    public static int[] gradient(Panorama panorama, int top, int bottom) {
        if (top == 0x80FFFFFF && bottom == 0x00FFFFFF) {
            top = panorama.overlay1Top();
            bottom = panorama.overlay1Bottom();
        } else if (top == 0 && bottom == 0x80000000) {
            top = panorama.overlay2Top();
            bottom = panorama.overlay2Bottom();
        } else {
            return new int[]{top, bottom};
        }
        return top == 0 && bottom == 0 ? null : new int[]{top, bottom};
    }
}
