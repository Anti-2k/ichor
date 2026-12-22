package dev.lich.ichor.options;

import java.util.Set;

/**
 * One row of the settings screen: one of the mod's {@link Option}s or one of the game's own video options
 * ({@link GameSetting}). A change made on the screen is staged ({@link #stage}, {@link #stageFraction}) and takes effect
 * when it's applied, so what a change does (rebuild the chunks, reload the resources) happens once, not at every click
 * or slider step.
 */
public interface Setting {
    /** What a setting costs in frame rate, as Sodium's screen says it. */
    enum Impact {
        LOW("Low", 0xFF55FF55), MEDIUM("Medium", 0xFFFFFF55), HIGH("High", 0xFFFF7755), VARIES("Varies", 0xFFAAAAAA);

        public final String text;
        public final int color;

        Impact(String text, int color) {
            this.text = text;
            this.color = color;
        }
    }

    /** What applying a change does besides changing the setting. */
    enum Flag {
        REBUILDS_CHUNKS("Reloads chunks when changed"),
        RELOADS_RESOURCES("Reloads resource packs when changed"),
        VULKAN("Needs the Vulkan renderer");

        public final String text;

        Flag(String text) {
            this.text = text;
        }
    }

    String label();

    /** What it does, or {@code null}. */
    String tooltip();

    /** Its cost, or {@code null} when it has none worth naming. */
    Impact impact();

    Set<Flag> flags();

    /** A slider ({@link #stageFraction}) rather than a value that clicks cycle through ({@link #stage}). */
    default boolean slider() {
        return false;
    }

    /** The staged value as the screen shows it. */
    String pendingText();

    /** Stages the next value ({@code back}: the previous one). */
    void stage(boolean back);

    /** The staged value as a slider's position, 0 to 1. */
    default float pendingFraction() {
        return 0;
    }

    default void stageFraction(float fraction) {
    }

    /** Whether the staged value differs from the setting's. */
    boolean pending();

    /** Gives the setting its staged value (and does what a change needs). */
    void apply();

    /** Stages the setting's own value again. */
    void discard();
}
