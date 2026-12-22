package dev.lich.ichor.options;

/** An option with a few named values, an enum whose constants say how they're shown ({@link Choice}). */
public final class ChoiceOption<E extends Enum<E> & ChoiceOption.Choice> extends Option {
    /** A value of a {@link ChoiceOption}: the text the screen shows. */
    public interface Choice {
        String text();
    }

    private final E[] values;
    private final E defaultValue;
    private E value;
    private E pending;

    ChoiceOption(String key, String label, E defaultValue, String tooltip) {
        super(key, label, tooltip);
        this.values = defaultValue.getDeclaringClass().getEnumConstants();
        this.defaultValue = defaultValue;
        this.value = defaultValue;
        this.pending = defaultValue;
    }

    public E get() {
        return value;
    }

    public void set(E value) {
        pending = value;
        if (this.value != value) {
            this.value = value;
            changed();
        }
    }

    @Override
    public String valueText() {
        return value.text();
    }

    @Override
    public String pendingText() {
        return pending.text();
    }

    @Override
    public void stage(boolean back) {
        pending = values[(pending.ordinal() + (back ? values.length - 1 : 1)) % values.length];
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
        return value.name();
    }

    @Override
    void load(String text) {
        for (E candidate : values) {
            if (candidate.name().equals(text)) {
                value = candidate;
                pending = candidate;
            }
        }
    }
}
