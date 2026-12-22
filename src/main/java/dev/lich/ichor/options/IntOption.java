package dev.lich.ichor.options;

import java.util.function.IntFunction;

/** A number in a range, shown as a slider; {@code text} formats it ("OFF" for 0, "+2", "8 chunks", ...). */
public final class IntOption extends Option {
    public final int min;
    public final int max;
    public final int step;
    private final int defaultValue;
    private final IntFunction<String> text;
    private int value;
    private int pending;

    IntOption(String key, String label, int min, int max, int step, int defaultValue, IntFunction<String> text, String tooltip) {
        super(key, label, tooltip);
        this.min = min;
        this.max = max;
        this.step = step;
        this.defaultValue = defaultValue;
        this.text = text;
        this.value = defaultValue;
        this.pending = defaultValue;
    }

    public int get() {
        return value;
    }

    /** {@code value} on the option's steps, in its range. */
    private int snap(int value) {
        return Math.clamp(min + Math.round((value - min) / (float) step) * step, min, max);
    }

    public void set(int value) {
        int snapped = snap(value);
        pending = snapped;
        if (this.value != snapped) {
            this.value = snapped;
            changed();
        }
    }

    @Override
    public boolean slider() {
        return true;
    }

    @Override
    public float pendingFraction() {
        return max == min ? 0 : (pending - min) / (float) (max - min);
    }

    @Override
    public void stageFraction(float fraction) {
        pending = snap(min + Math.round(Math.clamp(fraction, 0, 1) * (max - min)));
    }

    @Override
    public String valueText() {
        return text.apply(value);
    }

    @Override
    public String pendingText() {
        return text.apply(pending);
    }

    @Override
    public void stage(boolean back) {
        int next = pending + (back ? -step : step);
        pending = next > max ? min : next < min ? max : next;
    }

    @Override
    public boolean pending() {
        return pending != value;
    }

    @Override
    public void apply() {
        set(pending);
    }

    @Override
    public void discard() {
        pending = value;
    }

    @Override
    public void reset() {
        set(defaultValue);
    }

    @Override
    public boolean isDefault() {
        return value == defaultValue;
    }

    @Override
    String save() {
        return Integer.toString(value);
    }

    @Override
    void load(String text) {
        try {
            value = snap(Integer.parseInt(text.trim()));
            pending = value;
        } catch (NumberFormatException e) {
            // keep the value
        }
    }
}
