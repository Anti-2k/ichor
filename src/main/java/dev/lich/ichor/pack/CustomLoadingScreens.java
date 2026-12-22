package dev.lich.ichor.pack;

import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Resource packs' loading screen backgrounds as OptiFine on 1.8.9 has them:
 * {@code optifine/gui/loading/background<dimension>.png} in place of the dirt while a world loads, scaled as
 * {@code loading.properties} says.
 */
public final class CustomLoadingScreens {
    private static final String PREFIX = "optifine/gui/loading/background";

    /** One dimension's background: its texture, how it's scaled (0 fixed, 1 full, 2 stretch), and centred or not. */
    public record Screen(String texture, int mode, int scale, boolean center) {
        /** The texture coordinates of the screen's top left corner and its size in texture units: du, dv, u, v. */
        public double[] coordinates(int width, int height) {
            double div = 16 * scale;
            double u = width / div;
            double v = height / div;
            double du = 0;
            double dv = 0;
            if (center) {
                du = (div - width) / (div * 2);
                dv = (div - height) / (div * 2);
            }
            if (mode == 1) {
                div = Math.max(width, height);
                u = scale * width / div;
                v = scale * height / div;
                if (center) {
                    du = scale * (div - width) / (div * 2);
                    dv = scale * (div - height) / (div * 2);
                }
            } else if (mode == 2) {
                u = scale;
                v = scale;
                du = 0;
                dv = 0;
            }
            return new double[]{du, dv, u, v};
        }
    }

    private CustomLoadingScreens() {
    }

    /** The backgrounds by dimension (empty when no pack has one). */
    public static Map<Integer, Screen> load(Formats.Files files) {
        Map<Integer, String> paths = new TreeMap<>();
        for (String path : files.files().list("optifine/gui/loading", ".png")) {
            if (!path.startsWith(PREFIX)) {
                continue;
            }
            String id = path.substring(PREFIX.length(), path.length() - ".png".length());
            int dimension = Formats.parseInt(id, Integer.MIN_VALUE);
            if (dimension != Integer.MIN_VALUE) {
                paths.put(dimension, path);
            }
        }
        Map<Integer, Screen> screens = new TreeMap<>();
        if (paths.isEmpty()) {
            return screens;
        }
        Properties properties = Formats.properties(files, "optifine/gui/loading/loading.properties");
        for (Map.Entry<Integer, String> entry : paths.entrySet()) {
            int dimension = entry.getKey();
            int mode = switch (value(properties, dimension, "scaleMode", "fixed").toLowerCase().trim()) {
                case "full" -> 1;
                case "stretch" -> 2;
                default -> 0;
            };
            int scale = Formats.parseInt(value(properties, dimension, "scale", null), -1);
            if (scale < 1) {
                scale = mode == 0 ? 2 : 1;
            }
            boolean center = Boolean.TRUE.equals(Formats.parseBoolean(value(properties, dimension, "center", null), "center"));
            screens.put(dimension, new Screen(entry.getValue(), mode, scale, center));
        }
        return screens;
    }

    private static String value(Properties properties, int dimension, String key, String fallback) {
        if (properties == null) {
            return fallback;
        }
        String value = properties.getProperty("dim" + dimension + "." + key);
        if (value == null) {
            value = properties.getProperty(key);
        }
        return value == null ? fallback : value;
    }
}
