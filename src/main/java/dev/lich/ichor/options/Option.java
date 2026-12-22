package dev.lich.ichor.options;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * One setting of the mod's video settings: a name shown on the screen, a tooltip, a value that is saved in
 * {@code config/ichor.properties} under {@link #key}, and what has to happen when it changes (rebuild the clouds,
 * reload the chunks, recreate the swapchain), which the patches register with {@link #onChange}. The screen stages a
 * value first ({@link Setting}); the patches only ever see the applied one.
 */
public abstract sealed class Option implements Setting permits BoolOption, ChoiceOption, IntOption {
    public final String key;
    public final String label;
    public final String tooltip;
    private final List<Runnable> listeners = new ArrayList<>();
    private Impact impact;
    private final Set<Flag> flags = EnumSet.noneOf(Flag.class);

    Option(String key, String label, String tooltip) {
        this.key = key;
        this.label = label;
        this.tooltip = tooltip;
    }

    /** The applied value as the screen shows it. */
    public abstract String valueText();

    public abstract void reset();

    public abstract boolean isDefault();

    abstract String save();

    /** Takes a saved value (applied and staged); one that doesn't parse leaves the option as it was. */
    abstract void load(String value);

    /** {@code listener} runs on the render thread after every change of the value. */
    public final void onChange(Runnable listener) {
        listeners.add(listener);
    }

    final void changed() {
        for (Runnable listener : listeners) {
            listener.run();
        }
        Options.changed();
    }

    final void describe(Impact impact, Flag... flags) {
        this.impact = impact;
        this.flags.addAll(List.of(flags));
    }

    @Override
    public final String label() {
        return label;
    }

    @Override
    public final String tooltip() {
        return tooltip;
    }

    @Override
    public final Impact impact() {
        return impact;
    }

    @Override
    public final Set<Flag> flags() {
        return flags;
    }
}
