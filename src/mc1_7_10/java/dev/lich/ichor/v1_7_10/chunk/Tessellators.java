package dev.lich.ichor.v1_7_10.chunk;

import net.minecraft.client.renderer.Tessellator;

import java.nio.Buffer;
import java.nio.ByteBuffer;

/**
 * {@code Tessellator.instance} per thread. 1.7.10's block renderers write to the one static Tessellator, which only the
 * main thread may use; {@link TessellatorRedirect} makes every read of {@code Tessellator.instance} a call to
 * {@link #current}, which gives a chunk builder thread ({@link Worker}) a Tessellator of its own and every other thread
 * the game's.
 */
public final class Tessellators {
    /** The main thread's {@link BlockInfo}, for sections it builds itself (Chunk Builder Threads off). */
    private static final BlockInfo MAIN = new BlockInfo();

    private Tessellators() {
    }

    /** What {@code Tessellator.instance} reads as on the calling thread. */
    public static Tessellator current() {
        return Thread.currentThread() instanceof Worker worker ? worker.tessellator : Tessellator.instance;
    }

    /**
     * {@code Tessellator.reset}'s clearing of the buffer {@code draw} copies the vertices to, on the main thread only:
     * Forge makes all Tessellators share one, so a builder thread would move its position while the main thread points
     * the normals' or colors' array into it, which then come from the vertices' positions (for good, if the draw is
     * being compiled into a display list). A builder thread never draws, so it has no use for the buffer.
     */
    public static Buffer clear(ByteBuffer buffer) {
        return onWorker() ? buffer : buffer.clear();
    }

    /** The calling builder thread's {@link BlockInfo}, or the main thread's. */
    static BlockInfo info() {
        return Thread.currentThread() instanceof Worker worker ? worker.info : MAIN;
    }

    /** Whether the calling thread is a chunk builder thread. */
    public static boolean onWorker() {
        return Thread.currentThread() instanceof Worker;
    }

    /** A chunk builder thread, with its Tessellator (as large as the game's), its answers about blocks and its blocks' bounds. */
    static final class Worker extends Thread {
        final Tessellator tessellator = new Tessellator(0x200000);
        final BlockInfo info = new BlockInfo();
        /** Its own bounds of the blocks it draws. */
        final BlockBounds bounds = new BlockBounds();

        Worker(Runnable task, String name) {
            super(task, name);
            setDaemon(true);
            setPriority(Thread.NORM_PRIORITY - 1);
        }
    }
}
