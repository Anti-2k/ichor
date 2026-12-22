package dev.lich.ichor.patch;

import dev.lich.ichor.options.Options;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.opengl.GL11;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Resource packs' custom skies in OptiFine's format (and MCPatcher's before it): layers of sky box textures blended over
 * the game's sky, fading in and out by time of day and turning with the sun.
 * <p>
 * A layer is {@code optifine/sky/world<n>/sky<i>.properties} (or {@code mcpatcher/sky/...}) in {@code assets/minecraft},
 * {@code n} the dimension (0 the overworld). Its keys: {@code source} (the texture; default {@code sky<i>.png} next to
 * it), {@code startFadeIn}, {@code endFadeIn}, {@code startFadeOut}, {@code endFadeOut} ({@code hh:mm}, 6:00 being
 * sunrise, tick 0; without startFadeOut the fade out lasts as long as the fade in; no times means always fully there),
 * {@code blend}, {@code rotate}, {@code speed},
 * {@code axis}, {@code weather}, {@code days}/{@code daysLoop} and {@code heights}. The box, its six faces taken from a
 * 3 by 2 grid of the texture, and the blend functions are MCPatcher's.
 * <p>
 * The version's patch calls {@link #reload} on every resource reload and {@link #render} in {@code renderSky} where the
 * game turns to the sun's angle; it supplies the state changes ({@link Gl}), which on 1.8.9 must go through
 * {@code GlStateManager}.
 */
public final class CustomSky {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final int DAY = 24000;
    private static final float DISTANCE = 100;

    /** What drawing a layer needs from the version: textures and the state the game caches. */
    public interface Gl {
        void bindTexture(String path);

        void blend(boolean on, int source, int destination);

        void alphaTest(boolean on);

        void color(float r, float g, float b, float a);
    }

    /** A pack's resource, or null if it has none by that path (in {@code assets/minecraft}). */
    public interface Resources {
        InputStream open(String path) throws IOException;
    }

    private static Map<Integer, List<Layer>> worlds = Map.of();

    private CustomSky() {
    }

    /** Reads every dimension's layers from the resource packs. */
    public static void reload(Resources resources) {
        Map<Integer, List<Layer>> read = new HashMap<>();
        for (int world : new int[]{0, 1}) {
            List<Layer> layers = new ArrayList<>();
            for (String root : new String[]{"optifine/sky/world" + world + "/", "mcpatcher/sky/world" + world + "/"}) {
                int missing = 0;
                for (int i = 0; i < 100 && missing < 10; i++) {
                    String name = root + "sky" + i;
                    Properties properties = properties(resources, name + ".properties");
                    if (properties == null) {
                        missing++;
                        continue;
                    }
                    missing = 0;
                    try {
                        Layer layer = new Layer(name, root, properties);
                        // OptiFine leaves out a layer whose texture isn't there (a pack's typo would otherwise draw the
                        // missing texture over the whole sky).
                        try (InputStream texture = resources.open(layer.texture)) {
                            if (texture == null) {
                                LOG.warn("Ichor: custom sky " + name + ".properties: no texture " + layer.texture);
                                continue;
                            }
                        } catch (IOException e) {
                            continue;
                        }
                        layers.add(layer);
                    } catch (IllegalArgumentException e) {
                        LOG.warn("Ichor: custom sky " + name + ".properties: " + e.getMessage());
                    }
                }
                if (!layers.isEmpty()) {
                    break;
                }
            }
            if (!layers.isEmpty()) {
                read.put(world, layers);
                LOG.info("Ichor: custom sky for dimension " + world + ", " + layers.size() + " layers");
            }
        }
        worlds = read;
    }

    private static Properties properties(Resources resources, String path) {
        try (InputStream in = resources.open(path)) {
            if (in == null) {
                return null;
            }
            Properties properties = new Properties();
            properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return properties;
        } catch (IOException e) {
            return null;
        }
    }

    /** Whether dimension {@code world} has a custom sky to draw (and Custom Sky is on). */
    public static boolean has(int world) {
        return Options.CUSTOM_SKY.on() && worlds.containsKey(world);
    }

    /**
     * Draws dimension {@code world}'s layers, in the game's sky frame (after its turn by -90 degrees about y, before the
     * sun's angle); leaves blending on with the game's additive blend for the sun, and the colour at {@code 1 - rain}.
     * {@code rain} and {@code thunder} are the world's strengths as it gives them (thunder weighted by rain).
     */
    public static void render(int world, long worldTime, float partialTicks, float celestialAngle, float rain, float thunder,
                              double cameraY, Gl gl) {
        List<Layer> layers = worlds.get(world);
        if (layers == null || !Options.CUSTOM_SKY.on()) {
            return;
        }
        double time = worldTime + partialTicks;
        // The game's thunder strength is weighted by the rain's; the layers want it as a share of the rain.
        float thunderShare = rain > 0 ? Math.min(1, thunder / rain) : 0;
        for (Layer layer : layers) {
            float brightness = layer.brightness(time, rain, thunderShare, cameraY);
            if (brightness <= 0) {
                continue;
            }
            gl.bindTexture(layer.texture);
            layer.blend.apply(gl, Math.min(brightness, 1));
            GL11.glPushMatrix();
            if (layer.rotate) {
                GL11.glRotatef(celestialAngle * 360 * layer.speed, layer.axis[0], layer.axis[1], layer.axis[2]);
            }
            // MCPatcher's box: each face is the bottom face turned into place.
            GL11.glRotatef(90, 1, 0, 0);
            GL11.glRotatef(-90, 0, 0, 1);
            face(4);
            GL11.glPushMatrix();
            GL11.glRotatef(90, 1, 0, 0);
            face(1);
            GL11.glPopMatrix();
            GL11.glPushMatrix();
            GL11.glRotatef(-90, 1, 0, 0);
            face(0);
            GL11.glPopMatrix();
            GL11.glRotatef(90, 0, 0, 1);
            face(5);
            GL11.glRotatef(90, 0, 0, 1);
            face(2);
            GL11.glRotatef(90, 0, 0, 1);
            face(3);
            GL11.glPopMatrix();
        }
        gl.alphaTest(false);
        gl.blend(true, GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        gl.color(1, 1, 1, 1 - rain);
    }

    /** One face of the box: tile {@code tile} of the texture's 3 by 2 grid. */
    private static void face(int tile) {
        float u = (tile % 3) / 3f;
        float v = (tile / 3) / 2f;
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(u, v);
        GL11.glVertex3f(-DISTANCE, -DISTANCE, -DISTANCE);
        GL11.glTexCoord2f(u, v + 0.5f);
        GL11.glVertex3f(-DISTANCE, -DISTANCE, DISTANCE);
        GL11.glTexCoord2f(u + 1 / 3f, v + 0.5f);
        GL11.glVertex3f(DISTANCE, -DISTANCE, DISTANCE);
        GL11.glTexCoord2f(u + 1 / 3f, v);
        GL11.glVertex3f(DISTANCE, -DISTANCE, -DISTANCE);
        GL11.glEnd();
    }

    /** How a layer is blended with what's drawn before it, and how its brightness enters. */
    private enum Blend {
        ADD(GL11.GL_SRC_ALPHA, GL11.GL_ONE, true),
        SUBTRACT(GL11.GL_ONE_MINUS_DST_COLOR, GL11.GL_ZERO, false),
        MULTIPLY(GL11.GL_DST_COLOR, GL11.GL_ONE_MINUS_SRC_ALPHA, false),
        DODGE(GL11.GL_ONE, GL11.GL_ONE, false),
        BURN(GL11.GL_ZERO, GL11.GL_ONE_MINUS_SRC_COLOR, false),
        SCREEN(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_COLOR, false),
        OVERLAY(GL11.GL_DST_COLOR, GL11.GL_SRC_COLOR, false),
        ALPHA(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, true),
        REPLACE(0, 0, true);

        final int source;
        final int destination;
        /** Brightness as alpha (else as colour). */
        final boolean alpha;

        Blend(int source, int destination, boolean alpha) {
            this.source = source;
            this.destination = destination;
            this.alpha = alpha;
        }

        void apply(Gl gl, float brightness) {
            if (this == MULTIPLY) {
                gl.color(brightness, brightness, brightness, brightness);
            } else if (alpha) {
                gl.color(1, 1, 1, brightness);
            } else {
                gl.color(brightness, brightness, brightness, 1);
            }
            if (this == REPLACE) {
                gl.alphaTest(true);
                gl.blend(false, 0, 0);
            } else {
                gl.alphaTest(false);
                gl.blend(true, source, destination);
            }
        }
    }

    private static final class Layer {
        final String texture;
        final Blend blend;
        final boolean rotate;
        final float speed;
        /** The rotation axis in the frame the box is drawn in (MCPatcher's (z, y, -x) of the given one). */
        final float[] axis;
        final boolean fade;
        /**
         * Ticks after sunrise: fade in from {@link #startIn} to {@link #endIn}, fully there until {@link #startOut}, fade
         * out until {@link #endOut}. Any of these spans may wrap past midnight.
         */
        final int startIn;
        final int endIn;
        final int startOut;
        final int endOut;
        final boolean clear;
        final boolean rain;
        final boolean thunder;
        final boolean[] days;
        final int daysLoop;
        final int[] heights;

        Layer(String name, String root, Properties p) {
            texture = source(p.getProperty("source"), name, root);
            blend = blend(p.getProperty("blend", "add"));
            rotate = Boolean.parseBoolean(p.getProperty("rotate", "true").trim());
            speed = Float.parseFloat(p.getProperty("speed", "1").trim());
            String[] axisWords = p.getProperty("axis", "0 0 1").trim().split("\\s+");
            if (axisWords.length != 3) {
                throw new IllegalArgumentException("axis needs three numbers");
            }
            float x = Float.parseFloat(axisWords[0]);
            float y = Float.parseFloat(axisWords[1]);
            float z = Float.parseFloat(axisWords[2]);
            if (x == 0 && y == 0 && z == 0) {
                throw new IllegalArgumentException("axis can't be 0 0 0");
            }
            axis = new float[]{z, y, -x};
            String in = p.getProperty("startFadeIn");
            fade = in != null;
            if (fade) {
                startIn = time(in);
                endIn = time(required(p, "endFadeIn"));
                endOut = time(required(p, "endFadeOut"));
                // OptiFine's rules: without startFadeOut the fade out lasts as long as the fade in (but doesn't start
                // inside it), and the four spans must make up a day.
                int fadeIn = Math.floorMod(endIn - startIn, DAY);
                String out = p.getProperty("startFadeOut");
                int startFadeOut;
                if (out != null) {
                    startFadeOut = time(out);
                } else {
                    startFadeOut = Math.floorMod(endOut - fadeIn, DAY);
                    if (between(startFadeOut, startIn, endIn)) {
                        startFadeOut = endIn;
                    }
                }
                startOut = startFadeOut;
                int sum = fadeIn + Math.floorMod(startOut - endIn, DAY) + Math.floorMod(endOut - startOut, DAY)
                        + Math.floorMod(startIn - endOut, DAY);
                if (sum != DAY) {
                    throw new IllegalArgumentException("the fade times make up " + sum + " ticks, not a day");
                }
            } else {
                startIn = endIn = startOut = endOut = 0;
            }
            String weather = p.getProperty("weather", "clear").toLowerCase(Locale.ROOT);
            clear = weather.contains("clear");
            rain = weather.contains("rain");
            thunder = weather.contains("thunder");
            daysLoop = Math.max(1, Integer.parseInt(p.getProperty("daysLoop", "8").trim()));
            String dayList = p.getProperty("days");
            days = dayList == null ? null : ranges(dayList, daysLoop);
            String heightList = p.getProperty("heights");
            heights = heightList == null ? null : heightRanges(heightList);
        }

        private static String required(Properties p, String key) {
            String value = p.getProperty(key);
            if (value == null) {
                throw new IllegalArgumentException("missing " + key);
            }
            return value;
        }

        /** {@code hh:mm} as ticks after sunrise (6:00 is tick 0, an hour is 1000 ticks), minutes rounded down as OptiFine does. */
        private static int time(String text) {
            String[] parts = text.trim().split(":");
            if (parts.length != 2) {
                throw new IllegalArgumentException("bad time " + text);
            }
            int hour = Integer.parseInt(parts[0].trim());
            int minute = Integer.parseInt(parts[1].trim());
            if (hour < 0 || hour > 23 || minute < 0 || minute > 59) {
                throw new IllegalArgumentException("bad time " + text);
            }
            return Math.floorMod(hour - 6, 24) * 1000 + (int) (minute / 60.0 * 1000.0);
        }

        private static String source(String source, String name, String root) {
            if (source == null) {
                return name + ".png";
            }
            source = source.trim();
            if (source.startsWith("./")) {
                return root + source.substring(2);
            } else if (source.startsWith("~/")) {
                return (root.startsWith("mcpatcher") ? "mcpatcher/" : "optifine/") + source.substring(2);
            } else if (source.startsWith("minecraft:")) {
                return source.substring("minecraft:".length());
            } else if (source.startsWith("/")) {
                return source.substring(1);
            }
            return source.contains("/") ? source : root + source;
        }

        private static Blend blend(String text) {
            try {
                return Blend.valueOf(text.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("unknown blend " + text);
            }
        }

        /** {@code 0 2-4 7} as flags over {@code 0..loop-1}. */
        private static boolean[] ranges(String text, int loop) {
            boolean[] set = new boolean[loop];
            for (int[] range : parse(text)) {
                for (int i = Math.max(0, range[0]); i <= Math.min(loop - 1, range[1]); i++) {
                    set[i] = true;
                }
            }
            return set;
        }

        /** {@code (-3)-64 100-200} as pairs of inclusive bounds. */
        private static int[] heightRanges(String text) {
            List<int[]> ranges = parse(text);
            int[] flat = new int[ranges.size() * 2];
            for (int i = 0; i < ranges.size(); i++) {
                flat[i * 2] = ranges.get(i)[0];
                flat[i * 2 + 1] = ranges.get(i)[1];
            }
            return flat;
        }

        private static List<int[]> parse(String text) {
            List<int[]> ranges = new ArrayList<>();
            for (String word : text.trim().split("\\s+")) {
                String w = word.replace("(", "").replace(")", "");
                int dash = w.indexOf('-', 1);
                if (word.startsWith("(")) {
                    // "(-3)-64": the parenthesised number may be negative.
                    int close = word.indexOf(')');
                    int low = Integer.parseInt(word.substring(1, close));
                    String rest = word.substring(close + 1);
                    int high = rest.startsWith("-") ? Integer.parseInt(rest.substring(1).replace("(", "").replace(")", "")) : low;
                    ranges.add(new int[]{low, high});
                } else if (dash > 0) {
                    ranges.add(new int[]{Integer.parseInt(w.substring(0, dash)), Integer.parseInt(w.substring(dash + 1))});
                } else {
                    int value = Integer.parseInt(w);
                    ranges.add(new int[]{value, value});
                }
            }
            return ranges;
        }

        float brightness(double worldTime, float rainStrength, float thunderStrength, double cameraY) {
            if (days != null && !days[(int) Math.floorMod((long) (worldTime / DAY), (long) daysLoop)]) {
                return 0;
            }
            if (heights != null) {
                boolean inside = false;
                for (int i = 0; i < heights.length; i += 2) {
                    inside |= cameraY >= heights[i] && cameraY <= heights[i + 1];
                }
                if (!inside) {
                    return 0;
                }
            }
            // Clear, rain and thunder as shares of the weather, which sum to 1.
            float weather = (clear ? 1 - rainStrength : 0) + (rain ? rainStrength * (1 - thunderStrength) : 0)
                    + (thunder ? rainStrength * thunderStrength : 0);
            float brightness = Math.min(1, weather);
            if (fade) {
                brightness *= fade((int) Math.floorMod((long) worldTime, (long) DAY));
            }
            return brightness;
        }

        /** How bright the layer is: the spans' ends count as inside them. */
        private float fade(int time) {
            if (between(time, endOut, startIn)) {
                return 0;
            }
            if (between(time, startIn, endIn)) {
                int span = Math.floorMod(endIn - startIn, DAY);
                return span == 0 ? 1 : (float) Math.floorMod(time - startIn, DAY) / span;
            } else if (between(time, endIn, startOut)) {
                return 1;
            } else if (between(time, startOut, endOut)) {
                int span = Math.floorMod(endOut - startOut, DAY);
                return span == 0 ? 0 : 1 - (float) Math.floorMod(time - startOut, DAY) / span;
            }
            return 0;
        }

        /** Whether {@code time} is in {@code start..end}, which wraps past midnight if end is before start. */
        private static boolean between(int time, int start, int end) {
            return start <= end ? time >= start && time <= end : time >= start || time <= end;
        }
    }
}
