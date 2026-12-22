package dev.lich.ichor.v1_8_9.gui;

import dev.lich.ichor.options.GameSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.GameSettings;

/** One of Minecraft 1.8.9's video options on the settings screen, read from and applied to its {@code GameSettings}. */
final class GameOption extends GameSetting {
    private final Minecraft mc;
    private final GameSettings.Options option;

    private GameOption(Minecraft mc, GameSettings.Options option) {
        super(option.name());
        this.mc = mc;
        this.option = option;
    }

    /** The option of this name, or {@code null} when this version has none. */
    static GameOption of(Minecraft mc, String name) {
        for (GameSettings.Options option : GameSettings.Options.values()) {
            if (option.name().equals(name)) {
                return new GameOption(mc, option);
            }
        }
        return null;
    }

    @Override
    public String label() {
        return I18n.format(option.getEnumString());
    }

    @Override
    protected boolean isFloat() {
        return option.getEnumFloat();
    }

    @Override
    protected int count() {
        return switch (name) {
            case "GUI_SCALE" -> 4;
            case "PARTICLES", "AMBIENT_OCCLUSION", "RENDER_CLOUDS" -> 3;
            default -> 2;
        };
    }

    @Override
    protected float current() {
        GameSettings settings = mc.gameSettings;
        if (option.getEnumFloat()) {
            return settings.getOptionFloatValue(option);
        }
        return switch (name) {
            case "GRAPHICS" -> settings.fancyGraphics ? 1 : 0;
            case "AMBIENT_OCCLUSION" -> settings.ambientOcclusion;
            case "GUI_SCALE" -> settings.guiScale;
            case "PARTICLES" -> settings.particleSetting;
            case "RENDER_CLOUDS" -> settings.clouds;
            default -> settings.getOptionOrdinalValue(option) ? 1 : 0;
        };
    }

    @Override
    protected void write(float value) {
        GameSettings settings = mc.gameSettings;
        if (option.getEnumFloat()) {
            settings.setOptionFloatValue(option, value);
            return;
        }
        // The game's setter steps a value on by its argument (an on/off one flips whatever it's given).
        int count = count();
        int steps = ((int) value - (int) current() + count) % count;
        if (steps != 0) {
            settings.setOptionValue(option, steps);
        }
    }

    @Override
    protected float normalize(float value) {
        return option.normalizeValue(value);
    }

    @Override
    protected float denormalize(float fraction) {
        return option.denormalizeValue(fraction);
    }

    @Override
    protected float max() {
        return option.getValueMax();
    }

    @Override
    protected String translate(String key) {
        return I18n.format(key);
    }
}
