package dev.lich.ichor.options;

import java.util.EnumSet;
import java.util.Set;

/**
 * One of the game's own video options on the settings screen ({@code GameSettings.Options}, by name), staged as the
 * mod's options are. Each version's subclass reads and writes the game's settings; a change is made through the game's
 * own setter when applied, so it does what the game does for it (rebuild the chunks, reload the textures). The value
 * texts are worked out here from the game's translation keys, without setting the value first.
 */
public abstract class GameSetting implements Setting {
    /** Where the Brightness slider ends: the game's ends at 1 (Bright), and at 12 its light map is white in full darkness. */
    public static final float MAX_BRIGHTNESS = 12;

    protected final String name;
    private final Set<Flag> flags = EnumSet.noneOf(Flag.class);
    /** The staged value: a slider's value, or the index of one of {@link #count()} values. */
    private float pending;

    protected GameSetting(String name) {
        this.name = name;
        Flag flag = Options.vanillaFlag(name);
        if (flag != null) {
            flags.add(flag);
        }
    }

    /** A number on a slider, rather than one of a few values. */
    protected abstract boolean isFloat();

    /** The value: a slider's number, or the index of the value. */
    protected abstract float current();

    /** How many values a non-slider option has (two for on and off). */
    protected abstract int count();

    /** Makes {@code value} the game's (as {@link #current()} gives it), through the game's own setter. */
    protected abstract void write(float value);

    /** A slider's value as its position, 0 to 1, and back (on the option's steps). */
    protected abstract float normalize(float value);

    protected abstract float denormalize(float fraction);

    protected abstract float max();

    protected abstract String translate(String key);

    @Override
    public String tooltip() {
        return Options.vanillaTooltip(name);
    }

    @Override
    public Impact impact() {
        return Options.vanillaImpact(name);
    }

    @Override
    public Set<Flag> flags() {
        return flags;
    }

    @Override
    public boolean slider() {
        return isFloat();
    }

    /** The translation keys of a non-slider option's values, by index. */
    private String[] keys() {
        return switch (name) {
            case "GRAPHICS" -> new String[] {"options.graphics.fast", "options.graphics.fancy"};
            case "AMBIENT_OCCLUSION" -> new String[] {"options.ao.off", "options.ao.min", "options.ao.max"};
            case "GUI_SCALE" -> new String[] {"options.guiScale.auto", "options.guiScale.small", "options.guiScale.normal",
                    "options.guiScale.large"};
            case "PARTICLES" -> new String[] {"options.particles.all", "options.particles.decreased", "options.particles.minimal"};
            default -> count() == 3
                    ? new String[] {"options.off", "options.graphics.fast", "options.graphics.fancy"} // 1.8.9's clouds
                    : new String[] {"options.off", "options.on"};
        };
    }

    @Override
    public String pendingText() {
        if (!isFloat()) {
            String[] keys = keys();
            return translate(keys[Math.clamp((int) pending, 0, keys.length - 1)]);
        }
        float fraction = normalize(pending);
        int value = (int) pending;
        return switch (name) {
            case "RENDER_DISTANCE" -> value + " chunks";
            case "FRAMERATE_LIMIT" -> pending == max() ? translate("options.framerateLimit.max") : value + " fps";
            case "GAMMA" -> pending <= 0 ? translate("options.gamma.min")
                    : pending == 1 ? translate("options.gamma.max") : "+" + Math.round(pending * 100) + "%";
            case "MIPMAP_LEVELS" -> value == 0 ? translate("options.off") : Integer.toString(value);
            case "ANISOTROPIC_FILTERING" -> value == 1 ? translate("options.off") : Integer.toString(value);
            case "FOV" -> value == 70 ? translate("options.fov.min") : value == 110 ? translate("options.fov.max") : Integer.toString(value);
            default -> fraction == 0 ? translate("options.off") : (int) (fraction * 100) + "%";
        };
    }

    @Override
    public void stage(boolean back) {
        if (!isFloat()) {
            int count = count();
            pending = ((int) pending + (back ? count - 1 : 1)) % count;
        }
    }

    @Override
    public float pendingFraction() {
        return !isFloat() ? 0 : name.equals("GAMMA") ? brightnessPosition(pending) : normalize(pending);
    }

    @Override
    public void stageFraction(float fraction) {
        if (isFloat()) {
            float position = Math.clamp(fraction, 0, 1);
            pending = name.equals("GAMMA") ? brightness(position) : denormalize(position);
        }
    }

    /**
     * Brightness at a place on its slider: the game's range on the left half, so that it can still be set
     * finely (evenly spread, a pixel would be 20%), Bright in the middle, and up to {@link #MAX_BRIGHTNESS} on the right half in steps of 10%.
     */
    static float brightness(float position) {
        if (Math.abs(position - 0.5f) < 0.01f) {
            return 1;
        }
        return position < 0.5f ? Math.round(position * 200) / 100f
                : Math.round((1 + (position - 0.5f) * 2 * (MAX_BRIGHTNESS - 1)) * 10) / 10f;
    }

    /** The place of a brightness on its slider ({@link #brightness}). */
    static float brightnessPosition(float value) {
        return Math.clamp(value <= 1 ? value / 2 : 0.5f + (value - 1) / (MAX_BRIGHTNESS - 1) / 2, 0f, 1f);
    }

    @Override
    public boolean pending() {
        return pending != current();
    }

    @Override
    public void apply() {
        if (pending()) {
            write(pending);
        }
    }

    @Override
    public void discard() {
        pending = current();
    }
}
