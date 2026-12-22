package dev.lich.ichor.patch;

import java.util.ArrayList;
import java.util.List;

/**
 * The game's {@code IntCache}, the arrays its biome layers compute in, one for each thread. The game has one for all:
 * whoever begins a computation takes back every array handed out, also those another thread is still computing in. The
 * client asks for biomes on its own threads (of a chunk it hasn't received yet, as a world opens) while the server
 * generates the world, which then came upon biome ids that don't exist ("Invalid Biome id") and crashed. The arrays are
 * handed out as the game does, so a thread gets what it would have alone.
 */
public final class IntCaches {
    private static final int SMALL = 256;
    private static final ThreadLocal<IntCaches> CACHES = ThreadLocal.withInitial(IntCaches::new);

    private int largeSize = SMALL;
    private final List<int[]> freeSmall = new ArrayList<>();
    private final List<int[]> usedSmall = new ArrayList<>();
    private final List<int[]> freeLarge = new ArrayList<>();
    private final List<int[]> usedLarge = new ArrayList<>();

    private IntCaches() {
    }

    /** An array of at least this size, with anything in it, until this thread's next {@link #reset}. */
    public static int[] get(int size) {
        IntCaches c = CACHES.get();
        if (size <= SMALL) {
            return take(c.freeSmall, c.usedSmall, SMALL);
        }
        if (size > c.largeSize) {
            c.largeSize = size;
            c.freeLarge.clear();
            c.usedLarge.clear();
        }
        return take(c.freeLarge, c.usedLarge, c.largeSize);
    }

    private static int[] take(List<int[]> free, List<int[]> used, int size) {
        int[] array = free.isEmpty() ? new int[size] : free.removeLast();
        used.add(array);
        return array;
    }

    /** Takes back the arrays this thread was given, dropping one of the spare ones, as the game does. */
    public static void reset() {
        IntCaches c = CACHES.get();        giveBack(c.freeLarge, c.usedLarge);
        giveBack(c.freeSmall, c.usedSmall);
    }

    private static void giveBack(List<int[]> free, List<int[]> used) {
        if (!free.isEmpty()) {
            free.removeLast();
        }
        free.addAll(used);
        used.clear();
    }

    /** This thread's, in the words of the game's crash reports. */
    public static String sizes() {
        IntCaches c = CACHES.get();
        return "cache: " + c.freeLarge.size() + ", tcache: " + c.freeSmall.size() + ", allocated: " + c.usedLarge.size()
                + ", tallocated: " + c.usedSmall.size();
    }
}
