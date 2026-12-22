package dev.lich.ichor.options;

/** An option that is on or off. */
public final class BoolOption extends Option {
    private final boolean defaultValue;
    private boolean value;
    private boolean pending;

    BoolOption(String key, String label, boolean defaultValue, String tooltip) {
        super(key, label, tooltip);
        this.defaultValue = defaultValue;
        this.value = defaultValue;
        this.pending = defaultValue;
    }

    public boolean on() {
        return value;
    }

    public void set(boolean value) {
        pending = value;
        if (this.value != value) {
            this.value = value;
            changed();
        }
    }

    private static String text(boolean value) {
        return value ? "ON" : "OFF";
    }

    @Override
    public String valueText() {
        return text(value);
    }

    @Override
    public String pendingText() {
        return text(pending);
    }

    @Override
    public void stage(boolean back) {
        pending = !pending;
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
        return Boolean.toString(value);
    }

    @Override
    void load(String text) {
        if (text.equals("true") || text.equals("false")) {
            value = text.equals("true");
            pending = value;
        }
    }
}
