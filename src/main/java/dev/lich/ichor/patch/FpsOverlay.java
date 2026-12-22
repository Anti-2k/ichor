package dev.lich.ichor.patch;

import dev.lich.ichor.options.Options;

import java.util.Locale;

/**
 * The FPS counter's text and where it goes (each version's {@code Hud} draws it): Basic is the start of the game's debug line,
 * the frame rate and chunk updates; Extended adds the lowest frame rate (from the longest frame) and the average frame
 * time over the last second, from the frames' times taken here.
 */
public final class FpsOverlay {
    /** Frame end times, in a ring: enough for a second at a few thousand frames a second. */
    private static final long[] TIMES = new long[8192];
    private static int next;
    private static int count;

    private FpsOverlay() {
    }

    /** Whether the FPS counter is on. */
    public static boolean on() {
        return Options.SHOW_FPS.get() != Options.FpsOverlay.OFF;
    }

    /** A frame is drawn (called every frame, shown or not, so Extended has the last second when turned on). */
    public static void frame() {
        TIMES[next] = System.nanoTime();
        next = (next + 1) % TIMES.length;
        count = Math.min(count + 1, TIMES.length);
    }

    /**
     * The text from the game's debug line, {@code "60 fps, 3 chunk updates"} (1.7.10) or {@code "60 fps (3 chunk
     * updates)"} (1.8.9, which goes on with more).
     */
    public static String text(String debug) {
        int end = debug.indexOf(')');
        String basic = end < 0 ? debug : debug.substring(0, end + 1);
        if (Options.SHOW_FPS.get() != Options.FpsOverlay.EXTENDED || count < 2) {
            return basic;
        }
        long last = TIMES[(next - 1 + TIMES.length) % TIMES.length];
        long longest = 0;
        int frames = 0;
        long first = last;
        for (int i = 2; i <= count; i++) {
            long time = TIMES[(next - i + TIMES.length) % TIMES.length];
            if (last - time > 1_000_000_000L) {
                break;
            }
            long later = TIMES[(next - i + 1 + TIMES.length) % TIMES.length];
            longest = Math.max(longest, later - time);
            first = time;
            frames++;
        }
        if (frames == 0 || longest == 0) {
            return basic;
        }
        double average = (last - first) / 1e6 / frames;
        return basic + String.format(Locale.ROOT, ", lowest %d fps, %.2f ms a frame", Math.round(1e9 / longest), average);
    }

    /** Whether the FPS counter goes on the right of the screen. */
    public static boolean right() {
        Options.Corner corner = Options.FPS_CORNER.get();
        return corner == Options.Corner.TOP_RIGHT || corner == Options.Corner.BOTTOM_RIGHT;
    }

    /** Whether the FPS counter goes at the bottom of the screen. */
    public static boolean bottom() {
        Options.Corner corner = Options.FPS_CORNER.get();
        return corner == Options.Corner.BOTTOM_LEFT || corner == Options.Corner.BOTTOM_RIGHT;
    }
}
