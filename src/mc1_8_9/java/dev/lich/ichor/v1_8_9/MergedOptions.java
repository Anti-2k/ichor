package dev.lich.ichor.v1_8_9;

import dev.lich.ichor.options.Options;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;

/**
 * The game's own video options that one of the mod's replaces on the settings screen: Clouds and Entity Shadows. A
 * value the game's had before is carried into the mod's option once; from then on the game's stay on (Clouds at
 * Fancy), and the mod's decide.
 */
public final class MergedOptions {
    private MergedOptions() {
    }

    public static void adopt(Minecraft mc) {
        GameSettings settings = mc.gameSettings;
        boolean save = false;
        if (settings.clouds != 2) {
            if (Options.CLOUDS.get() == Options.Quality.DEFAULT) {
                // Default now follows Graphics: keep what the game's option showed where that differs.
                if (settings.clouds == 0) {
                    Options.CLOUDS.set(Options.Quality.OFF);
                } else if (settings.fancyGraphics) {
                    Options.CLOUDS.set(Options.Quality.FAST);
                }
            }
            settings.clouds = 2;
            save = true;
        }
        if (!settings.entityShadows) {
            if (Options.ENTITY_SHADOWS.get() == Options.Switch.DEFAULT) {
                Options.ENTITY_SHADOWS.set(Options.Switch.OFF);
            }
            settings.entityShadows = true;
            save = true;
        }
        // Held Item Tooltips: the game's own flag (no screen of the game's shows it), set from the mod's.
        if (!settings.heldItemTooltips && Options.HELD_ITEM_TOOLTIPS.on()) {
            Options.HELD_ITEM_TOOLTIPS.set(false);
        }
        Options.HELD_ITEM_TOOLTIPS.onChange(() -> {
            mc.gameSettings.heldItemTooltips = Options.HELD_ITEM_TOOLTIPS.on();
            mc.gameSettings.saveOptions();
        });
        if (save) {
            settings.saveOptions();
        }
        Options.save();
    }
}
