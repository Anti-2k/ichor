package dev.lich.ichor.pack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Resource packs' custom animations in OptiFine's format ({@code mcpatcher/anim/*.properties}): a rectangle of a
 * texture that isn't in an atlas (an entity's, the GUI's, the sun's) gets frames copied in from a strip image, one step
 * per client tick. The version reads the packs ({@link Host}) and calls {@link #tick} after the game's texture tick;
 * 1.8.9's keys, which include 1.7.10's.
 */
public final class CustomAnimations {
    private static final Logger LOG = LogManager.getLogger("Ichor");

    /** What the animations need from the version. */
    public interface Host extends Formats.Files {
        /** The texture at this path (loaded if the game hasn't yet), as the version's object, or null. */
        Object texture(String path);

        /** Copies ARGB pixels into the texture's first level at x, y. */
        void upload(Object texture, int[] argb, int x, int y, int width, int height);
    }

    private static volatile List<Animation> current = List.of();

    private CustomAnimations() {
    }

    /** One animation of a properties file. */
    private static final class Animation {
        final String to;
        final int x;
        final int y;
        final int width;
        final int height;
        /** ARGB, frame after frame. */
        final int[] pixels;
        final int frames;
        /** Per step: the frame it shows, how many ticks, its tick counter. */
        final int[] stepFrame;
        final int[] stepDuration;
        final int[] stepCounter;
        final boolean interpolate;
        final int skip;
        int step;
        Object texture;
        boolean dead;
        int[] scratch;

        Animation(String to, int x, int y, int width, int height, int[] pixels, Properties props) {
            this.to = to;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.pixels = pixels;
            this.frames = pixels.length / (width * height);
            int steps = frames;
            if (props.getProperty("tile.0") != null) {
                for (int i = 0; props.getProperty("tile." + i) != null; i++) {
                    steps = i + 1;
                }
            }
            int duration = Math.max(Formats.parseInt(props.getProperty("duration"), 1), 1);
            stepFrame = new int[steps];
            stepDuration = new int[steps];
            stepCounter = new int[steps];
            for (int i = 0; i < steps; i++) {
                stepFrame[i] = Formats.parseInt(props.getProperty("tile." + i), i);
                stepDuration[i] = Math.max(Formats.parseInt(props.getProperty("duration." + i), duration), 1);
            }
            interpolate = "true".equalsIgnoreCase(trim(props.getProperty("interpolate")));
            skip = Formats.parseInt(props.getProperty("skip"), 0);
        }

        /** Moves on by a tick: whether the texture changes this tick. */
        boolean next() {
            int steps = stepFrame.length;
            if (steps == 0) {
                return false;
            }
            if (++stepCounter[step] < stepDuration[step]) {
                return interpolate;
            }
            stepCounter[step] = 0;
            step = (step + 1) % steps;
            return true;
        }

        void tick(Host host) {
            if (dead) {
                return;
            }
            if (texture == null) {
                texture = host.texture(to);
                if (texture == null) {
                    dead = true;
                    return;
                }
            }
            if (!next() || stepFrame.length == 0) {
                return;
            }
            int frame = stepFrame[step];
            int size = width * height;
            if (frame < 0 || frame >= frames) {
                return;
            }
            int counter = stepCounter[step];
            if (interpolate && counter > 0) {
                if (skip > 1 && counter % skip != 0) {
                    return;
                }
                int nextFrame = stepFrame[(step + 1) % stepFrame.length];
                if (nextFrame < 0 || nextFrame >= frames) {
                    return;
                }
                double k = (double) counter / stepDuration[step];
                if (scratch == null) {
                    scratch = new int[size];
                }
                int a = frame * size;
                int b = nextFrame * size;
                for (int i = 0; i < size; i++) {
                    int p = pixels[a + i];
                    int q = pixels[b + i];
                    int out = 0;
                    for (int shift = 0; shift < 32; shift += 8) {
                        int c1 = p >>> shift & 255;
                        int c2 = q >>> shift & 255;
                        out |= ((int) (c1 * (1.0 - k) + c2 * k) & 255) << shift;
                    }
                    scratch[i] = out;
                }
                host.upload(texture, scratch, x, y, width, height);
            } else {
                int[] data = scratch != null && scratch.length == size ? scratch : (scratch = new int[size]);
                System.arraycopy(pixels, frame * size, data, 0, size);
                host.upload(texture, data, x, y, width, height);
            }
        }
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }

    /** Reads the packs' animations (on every resource reload). */
    public static void load(Host host) {
        List<Animation> list = new ArrayList<>();
        try {
            PackFiles files = host.files();
            for (int pack = 0; pack < files.size(); pack++) {
                for (String path : files.names(pack)) {
                    if (!path.startsWith("mcpatcher/anim/") || !path.endsWith(".properties")) {
                        continue;
                    }
                    Animation animation = read(host, files, pack, path);
                    if (animation != null) {
                        list.add(animation);
                    }
                }
            }
        } catch (RuntimeException e) {
            LOG.error("Ichor: can't read the resource packs' custom animations", e);
            list.clear();
        }
        if (!list.isEmpty()) {
            LOG.info("Ichor: {} custom animations", list.size());
        }
        current = list;
    }

    /** Advances every animation one tick (on the render thread, after the game's texture tick). */
    public static void tick(Host host) {
        for (Animation animation : current) {
            animation.tick(host);
        }
    }

    private static Animation read(Host host, PackFiles files, int pack, String path) {
        Properties props = new Formats.OrderedProperties();
        try (InputStream in = files.open(pack, path)) {
            if (in == null) {
                return null;
            }
            props.load(in);
        } catch (IOException | RuntimeException e) {
            LOG.warn("Ichor: can't read {}: {}", path, e.toString());
            return null;
        }
        String from = props.getProperty("from");
        String to = props.getProperty("to");
        int x = Formats.parseInt(props.getProperty("x"), -1);
        int y = Formats.parseInt(props.getProperty("y"), -1);
        int w = Formats.parseInt(props.getProperty("w"), -1);
        int h = Formats.parseInt(props.getProperty("h"), -1);
        if (from == null || to == null) {
            LOG.warn("Ichor: animation {}: no from or to", path);
            return null;
        }
        if (x < 0 || y < 0 || w < 0 || h < 0) {
            LOG.warn("Ichor: animation {}: bad x, y, w or h", path);
            return null;
        }
        String basePath = Formats.folder(path);
        from = Formats.fixPath(from.trim(), basePath);
        to = Formats.fixPath(to.trim(), basePath);
        int[] strip = strip(host, from, w);
        if (strip == null) {
            strip = strip(host, "/anim" + from, w);
        }
        if (strip == null) {
            LOG.warn("Ichor: animation {}: no image {}", path, from);
            return null;
        }
        if (w == 0 || h == 0 || strip.length % (w * h) != 0) {
            LOG.warn("Ichor: animation {}: {} isn't a whole number of {}x{} frames", path, from, w, h);
            return null;
        }
        BufferedImage target = image(host, to);
        if (target == null) {
            LOG.warn("Ichor: animation {}: no texture {}", path, to);
            return null;
        }
        if (x + w > target.getWidth() || y + h > target.getHeight()) {
            LOG.warn("Ichor: animation {}: the rectangle is outside {}", path, to);
            return null;
        }
        if (files.definingPack(to) != pack) {
            // An animation counts only where its pack is the one the texture comes from.
            return null;
        }
        return new Animation(to, x, y, w, h, strip, props);
    }

    private static BufferedImage image(Host host, String path) {
        InputStream in = host.open(path);
        if (in == null) {
            return null;
        }
        try (in) {
            return ImageIO.read(in);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** The source image's ARGB pixels, scaled to {@code width} wide if it isn't (with a whole-number aspect ratio). */
    private static int[] strip(Host host, String path, int width) {
        BufferedImage image = image(host, path);
        if (image == null) {
            return null;
        }
        if (width > 0 && image.getWidth() != width) {
            double aspect = image.getHeight() / image.getWidth();
            int height = (int) (width * aspect);
            BufferedImage scaled = new BufferedImage(width, Math.max(height, 0), BufferedImage.TYPE_INT_ARGB);
            if (height > 0) {
                Graphics2D g = scaled.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(image, 0, 0, width, height, null);
                g.dispose();
            }
            image = scaled;
        }
        int w = image.getWidth();
        int h = image.getHeight();
        int[] argb = new int[w * h];
        if (argb.length > 0) {
            image.getRGB(0, 0, w, h, argb, 0, w);
        }
        return argb;
    }
}
