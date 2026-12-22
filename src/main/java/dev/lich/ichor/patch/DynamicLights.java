package dev.lich.ichor.patch;

import dev.lich.ichor.options.Options;

/**
 * Dynamic Lights: light around entities that hold or are a light source (a torch in a hand or on the ground, a burning
 * mob), added to the block light the game's light lookups return for drawing ({@link #light}). Each version collects
 * the sources once a tick ({@link #publish}; every 5 ticks with Fast) and has the chunk sections around a source that
 * moved built anew.
 *
 * <p>The sources are published as one immutable snapshot, as the chunk builder threads read them while the main
 * thread replaces them. A source's light falls off by one level per block of distance, as the game's does, but from the
 * source's exact position, so the falloff is smooth: the lightmap coordinate the game packs takes sixteenths of a level.
 */
public final class DynamicLights {
    /** The sources: x, y, z and level for each, in one array. */
    private record Snapshot(double[] sources, int count) {
    }

    private static final Snapshot NONE = new Snapshot(new double[0], 0);
    private static volatile Snapshot current = NONE;

    private DynamicLights() {
    }

    /** Whether Dynamic Lights is on. */
    public static boolean on() {
        return Options.DYNAMIC_LIGHTS.get() != Options.Level.OFF;
    }

    /** Whether the sources are collected this tick: every tick with Fancy, every 5th with Fast. */
    public static boolean due(long tick) {
        return switch (Options.DYNAMIC_LIGHTS.get()) {
            case OFF -> false;
            case FAST -> tick % 5 == 0;
            case FANCY -> true;
        };
    }

    /** Whether there are any sources now. */
    public static boolean active() {
        return current.count != 0;
    }

    /** Replaces the sources: {@code count} of x, y, z, level in {@code sources}. */
    public static void publish(double[] sources, int count) {
        current = count == 0 ? NONE : new Snapshot(sources, count);
    }

    /**
     * The game's packed light at the block x, y, z ({@code sky << 20 | block << 4}, both in sixteenths of a level in
     * their 16 bits) with the dynamic light's block part when it's brighter.
     */
    public static int light(int packed, int x, int y, int z) {
        Snapshot snapshot = current;
        if (snapshot.count == 0) {
            return packed;
        }
        double[] sources = snapshot.sources;
        double best = 0;
        double cx = x + 0.5;
        double cy = y + 0.5;
        double cz = z + 0.5;
        for (int i = 0; i < snapshot.count * 4; i += 4) {
            double level = sources[i + 3];
            double dx = cx - sources[i];
            double dy = cy - sources[i + 1];
            double dz = cz - sources[i + 2];
            double square = dx * dx + dy * dy + dz * dz;
            if (square < level * level) {
                best = Math.max(best, level - Math.sqrt(square));
            }
        }
        int block = Math.min(240, (int) (best * 16));
        return block > (packed & 0xFFFF) ? (packed & 0xFFFF0000) | block : packed;
    }
}
