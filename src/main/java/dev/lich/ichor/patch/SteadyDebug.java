package dev.lich.ichor.patch;

import dev.lich.ichor.options.Options;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * F3 Update Interval (as Sodium Extra's): F3's text worked out every so often (the setting, in ticks) instead of every
 * frame, which keeps its numbers still enough to read and saves the formatting. 1.8.9's two lists are kept whole
 * ({@link #left}, {@link #right}); 1.7.10 makes each line where it draws it (vanilla) or adds it to a list (Forge), so
 * each line is swapped for the last one worked out with the same label ({@link #line}: the text up to its first ':'
 * or '('), which also gives a right-hand line's width the same text it's drawn with. Render thread.
 */
public final class SteadyDebug {
    private static final Map<String, String> LINES = new HashMap<>();
    private static List<String> left;
    private static List<String> right;
    private static boolean refresh = true;
    private static long last;

    private SteadyDebug() {
    }

    /** At the end of each frame's HUD: whether the next frame works F3's text out anew. */
    public static void frame() {
        long interval = Options.STEADY_DEBUG.get() * 50_000_000L;
        long now = System.nanoTime();
        refresh = interval == 0 || now - last >= interval;
        if (refresh) {
            last = now;
        }
    }

    /** 1.7.10's line as last worked out, or this one when the time has come (and kept). */
    public static String line(String text) {
        if (text == null) {
            return null;
        }
        String key = key(text);
        if (refresh) {
            LINES.put(key, text);
            return text;
        }
        String kept = LINES.putIfAbsent(key, text);
        return kept == null ? text : kept;
    }

    private static String key(String text) {
        int end = text.length();
        int colon = text.indexOf(':');
        int paren = text.indexOf('(');
        if (colon >= 0) {
            end = colon;
        }
        if (paren >= 0 && paren < end) {
            end = paren;
        }
        return text.substring(0, end);
    }

    /** 1.8.9's left list as last worked out, or null to work it out now. */
    public static List<String> left() {
        return refresh ? null : left;
    }

    public static List<String> left(List<String> made) {
        left = made;
        return made;
    }

    public static List<String> right() {
        return refresh ? null : right;
    }

    public static List<String> right(List<String> made) {
        right = made;
        return made;
    }
}
