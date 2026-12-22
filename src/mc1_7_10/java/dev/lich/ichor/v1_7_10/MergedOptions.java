package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.options.Options;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;

/**
 * The game's own video options that one of the mod's replaces on the settings screen: Clouds (the mod's Clouds) and
 * Anisotropic Filtering (the mod's, which the game's follows, so it applies with OpenGL too). A value the game's had
 * before is carried into the mod's option once; from then on the game's Clouds stays on (the mod's decides) and its
 * Anisotropic Filtering is set from the mod's.
 */
public final class MergedOptions {
    private MergedOptions() {
    }

    public static void adopt(Minecraft mc) {
        GameSettings settings = mc.gameSettings;
        boolean save = false;
        if (!settings.clouds) {
            if (Options.CLOUDS.get() == Options.Quality.DEFAULT) {
                Options.CLOUDS.set(Options.Quality.OFF);
            }
            settings.clouds = true;
            save = true;
        }
        if (settings.anisotropicFiltering > 1 && Options.ANISOTROPY.get() == 0) {
            Options.ANISOTROPY.set(31 - Integer.numberOfLeadingZeros(Math.min(16, settings.anisotropicFiltering)));
        }
        anisotropy(mc);
        Options.ANISOTROPY.onChange(() -> anisotropy(mc));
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

    /** The game's Anisotropic Filtering from the mod's (its setter reloads the textures when it changes). */
    private static void anisotropy(Minecraft mc) {
        int level = 1 << Options.ANISOTROPY.get();
        if (mc.gameSettings.anisotropicFiltering != level) {
            mc.gameSettings.setOptionFloatValue(GameSettings.Options.ANISOTROPIC_FILTERING, level);
            mc.gameSettings.saveOptions();
        }
    }
}
