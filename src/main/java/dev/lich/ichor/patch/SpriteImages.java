package dev.lich.ichor.patch;

import dev.lich.ichor.Config;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * An atlas' sprite images read and decoded on worker threads: when an atlas is stitched, the game reads its sprites'
 * PNGs one after the other on the main thread, most of the time spent decoding them (much more with a resource pack
 * of large textures). Once the sprites are registered each version's {@code SpriteLoads} starts every image here,
 * and the game's loop, whose image reads come to {@link #read}, takes the decoded ones as it gets to them. The images
 * are the same: the same bytes through the same decoder. Anything not started here (a mipmap level a pack gives, a
 * read that failed) is read as the game reads it, so failures are reported as before.
 */
public final class SpriteImages {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final int THREADS = Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors() - 1));

    /** The images started, by their location. Main thread. */
    private static final Map<Object, Future<BufferedImage>> pending = new HashMap<>();
    private static ExecutorService pool;
    /** The location the game opened last ({@link #requested}): the one its next image read is of. */
    private static Object requested;
    private static long started;
    private static int count;

    private SpriteImages() {
    }

    /** Starts reading an atlas' images: drops what's left of the last one's. Main thread. */
    public static void start() {
        finished(null);
        started = System.nanoTime();
        count = 0;
    }

    /** Starts decoding the image {@code open} opens, as the one at {@code location}. Main thread. */
    public static void prefetch(Object location, Callable<InputStream> open) {
        count++;
        if (Config.SERIAL_SPRITES) {
            return;
        }
        if (pool == null) {
            AtomicInteger number = new AtomicInteger();
            ThreadPoolExecutor executor = new ThreadPoolExecutor(THREADS, THREADS, 10, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), task -> {
                Thread thread = new Thread(task, "Ichor sprite loader " + number.incrementAndGet());
                thread.setDaemon(true);
                return thread;
            });
            executor.allowCoreThreadTimeOut(true);
            pool = executor;
        }
        pending.put(location, pool.submit(() -> {
            try (InputStream in = open.call()) {
                return ImageIO.read(in);
            }
        }));
    }

    /** The game opens the resource at {@code location} (its next image read is of it). Main thread. */
    public static void requested(Object location) {
        requested = location;
    }

    /**
     * The game's read of a sprite image from {@code in}, the resource it opened last: the decoded image if it was
     * started, else read here. Closes the stream, as 1.8.9's {@code TextureUtil.readBufferedImage} does (1.7.10
     * left it open).
     */
    public static BufferedImage read(InputStream in) throws IOException {
        Object location = requested;
        requested = null;
        Future<BufferedImage> image = location == null ? null : pending.remove(location);
        try (in) {
            if (image != null) {
                try {
                    BufferedImage decoded = image.get();
                    if (decoded != null) {
                        return decoded;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    // Read again here, so that the game reports it as it would.
                }
            }
            return ImageIO.read(in);
        }
    }

    /** After the game's loop: drops the images nobody asked for (a sprite with a loader of its own). Main thread. */
    public static void finished(String atlas) {
        for (Future<BufferedImage> image : pending.values()) {
            image.cancel(false);
        }
        pending.clear();
        requested = null;
        if (atlas != null && count > 0) {
            LOG.info("Ichor: loaded the {} atlas ({} sprites, decoded on {}) in {} ms", atlas, count,
                    Config.SERIAL_SPRITES ? "the main thread" : THREADS + " threads", (System.nanoTime() - started) / 1_000_000);
            count = 0;
        }
    }
}
