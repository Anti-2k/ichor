package dev.lich.ichor.vk;

import dev.lich.ichor.gl.GLTexture;
import dev.lich.ichor.shaderpack.GameTextures;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.system.MemoryUtil;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;

/**
 * The normal and specular maps of the game's textures, for shader packs: the resource packs' {@code _n} and {@code _s}
 * files, an atlas' put together as the atlas is. Read when a texture is first drawn with a program that asks for them.
 * An animated sprite has those of its first frame, as with OptiFine 1.8.9.
 */
final class MaterialMaps {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    /** Sprites read at a time: an atlas of large ones would fill the heap. */
    private static final int BATCH = 64;

    /** A texture's maps, null where it has none; and its size if it's an atlas. */
    record Maps(Image normals, Image specular, int atlasWidth, int atlasHeight) {
    }

    static final Maps NONE = new Maps(null, null, 0, 0);

    private final Renderer renderer;
    private final GameTextures game;
    /** By the texture itself: its number goes to another one once it's deleted. */
    private final Map<GLTexture, Maps> known = new WeakHashMap<>();
    private final List<Image> images = new ArrayList<>();

    MaterialMaps(Renderer renderer, GameTextures game) {
        this.renderer = renderer;
        this.game = game;
    }

    /** Ends the render pass when it has to read them. */
    Maps of(GLTexture texture) {
        if (texture == null || texture.image == null) {
            return NONE;
        }
        Maps maps = known.get(texture);
        if (maps == null) {
            maps = read(texture);
            known.put(texture, maps);
        }
        return maps;
    }

    /** The maps of a texture if they were read already, or null. */
    Maps known(GLTexture texture) {
        return known.get(texture);
    }

    /** The resource packs changed. */
    void forget() {
        for (Image image : images) {
            renderer.destroyLater(image);
        }
        images.clear();
        known.clear();
    }

    /** With the pack: nothing is drawn with them anymore. */
    void destroy() {
        for (Image image : images) {
            image.destroy(renderer.gpu);
        }
        images.clear();
        known.clear();
    }

    private Maps read(GLTexture texture) {
        GameTextures.Maps source = game.maps(texture.id);
        if (source == null || source.parts().isEmpty()) {
            return NONE;
        }
        long started = System.nanoTime();
        int[] found = new int[2];
        Image normals = read(texture.image, source, GameTextures.Part::normal, 127 / 255F, 1, found, 0);
        Image specular = read(texture.image, source, GameTextures.Part::specular, 0, 0, found, 1);
        if (source.atlas()) {
            LOG.info("Ichor: normal maps of {} and specular maps of {} of an atlas' {} sprites, read in {} ms", found[0], found[1],
                    source.parts().size(), (System.nanoTime() - started) / 1_000_000);
        }
        return new Maps(normals, specular, source.atlas() ? texture.image.width : 0, source.atlas() ? texture.image.height : 0);
    }

    private record Read(GameTextures.Part part, int width, int height, int[] argb) {
    }

    /** One of the kinds; {@code xy} and {@code zw} are its first and last two components where there is no map. */
    private Image read(Image texture, GameTextures.Maps source, Function<GameTextures.Part, GameTextures.File> kind, float xy, float zw,
                       int[] found, int at) {
        Image image = null;
        List<GameTextures.Part> parts = source.parts();
        for (int from = 0; from < parts.size(); from += BATCH) {
            List<GameTextures.Part> batch = parts.subList(from, Math.min(parts.size(), from + BATCH));
            List<Read> read = new ArrayList<>();
            if (from == 0) {
                // Alone: a zipped resource pack opens its file when first asked, and not under a lock.
                read.add(decode(batch.get(0), kind));
                batch = batch.subList(1, batch.size());
            }
            read.addAll(batch.parallelStream().map(part -> decode(part, kind)).toList());
            read.removeIf(r -> r.argb == null);
            if (read.isEmpty()) {
                continue;
            }
            found[at] += read.size();
            if (image == null) {
                Read first = read.get(0);
                image = source.atlas() ? renderer.createTexture(texture.width, texture.height, texture.levels, xy, xy, zw, zw)
                        : renderer.createTexture(first.width, first.height, 1, xy, xy, zw, zw);
                images.add(image);
            }
            upload(image, source.atlas(), read);
        }
        return image;
    }

    private static Read decode(GameTextures.Part part, Function<GameTextures.Part, GameTextures.File> kind) {
        try (InputStream in = kind.apply(part).open()) {
            BufferedImage image = in == null ? null : ImageIO.read(in);
            if (image != null) {
                int w = image.getWidth();
                int h = image.getHeight();
                return new Read(part, w, h, image.getRGB(0, 0, w, h, null, 0, w));
            }
        } catch (IOException | RuntimeException e) {
            // Most textures have none, and one that can't be read is as good as none.
        }
        return new Read(part, 0, 0, null);
    }

    private void upload(Image image, boolean atlas, List<Read> batch) {
        long bytes = 0;
        for (Read r : batch) {
            for (int level = 0; level < image.levels; level++) {
                bytes += 4L * (width(r, atlas) >> level) * (height(r, atlas) >> level);
            }
        }
        Renderer.PixelStore store = renderer.createPixelStore(bytes);
        long[] offsets = new long[batch.size() * image.levels];
        int[] rects = new int[offsets.length * 5];
        int count = 0;
        long to = 0;
        for (Read r : batch) {
            int w = width(r, atlas);
            int h = height(r, atlas);
            int[] texels = atlas ? placed(r) : r.argb;
            for (int level = 0; level < image.levels && w > 0 && h > 0; level++) {
                offsets[count] = to;
                rects[count * 5] = level;
                rects[count * 5 + 1] = r.part.x() >> level;
                rects[count * 5 + 2] = r.part.y() >> level;
                rects[count * 5 + 3] = w;
                rects[count * 5 + 4] = h;
                count++;
                for (int argb : texels) {
                    MemoryUtil.memPutInt(store.address + to, argb & 0xFF00FF00 | argb >> 16 & 0xFF | (argb & 0xFF) << 16);
                    to += 4;
                }
                if (level + 1 < image.levels && w > 1 && h > 1) {
                    texels = half(texels, w, h);
                }
                w >>= 1;
                h >>= 1;
            }
        }
        renderer.copyPixels(store, image, offsets, rects, count);
        renderer.releasePixelStore(store);
    }

    private static int width(Read r, boolean atlas) {
        return atlas ? r.part.width() : r.width;
    }

    private static int height(Read r, boolean atlas) {
        return atlas ? r.part.height() : r.height;
    }

    /** The map's first frame at the sprite's size, whatever its own, with the border around it. */
    private static int[] placed(Read r) {
        int w = r.part.width();
        int h = r.part.height();
        int border = r.part.border();
        int innerWidth = Math.max(1, w - 2 * border);
        int innerHeight = Math.max(1, h - 2 * border);
        // A strip of frames is as many times as high as the sprite's shape has it.
        int frame = Math.min(r.height, Math.max(1, (int) ((long) r.width * innerHeight / innerWidth)));
        int[] placed = new int[w * h];
        for (int y = 0; y < h; y++) {
            int from = Math.floorMod(y - border, innerHeight) * frame / innerHeight * r.width;
            for (int x = 0; x < w; x++) {
                placed[y * w + x] = r.argb[from + Math.floorMod(x - border, innerWidth) * r.width / innerWidth];
            }
        }
        return placed;
    }

    /** The next level: each component the mean of four. */
    private static int[] half(int[] texels, int width, int height) {
        int w = width >> 1;
        int h = height >> 1;
        int[] half = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int at = 2 * y * width + 2 * x;
                int a = texels[at];
                int b = texels[at + 1];
                int c = texels[at + width];
                int d = texels[at + width + 1];
                int mean = 0;
                for (int shift = 0; shift < 32; shift += 8) {
                    mean |= ((a >>> shift & 0xFF) + (b >>> shift & 0xFF) + (c >>> shift & 0xFF) + (d >>> shift & 0xFF) + 2) / 4 << shift;
                }
                half[y * w + x] = mean;
            }
        }
        return half;
    }
}
