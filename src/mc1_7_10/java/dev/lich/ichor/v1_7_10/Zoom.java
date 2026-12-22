package dev.lich.ichor.v1_7_10;

import dev.lich.api.client.KeyBindings;
import dev.lich.ichor.options.Options;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;

/**
 * OptiFine's zoom: while the Zoom key is held (and no screen is open), the world's field of view is divided by the Zoom
 * setting, and with Smooth Zoom the game's smooth camera is on (as it was before, after).
 */
public final class Zoom {
    /** C, as in OptiFine; the player can change it in Controls. */
    static final KeyBinding KEY = new KeyBinding("Zoom", 46, "Ichor");
    private static boolean zooming;
    private static boolean smoothBefore;

    private Zoom() {
    }

    static void register() {
        KeyBindings.register(KEY);
    }

    /** {@code EntityRenderer.getFOVModifier}'s result for the world (not the hand). */
    public static float fov(float fov) {
        Minecraft mc = Minecraft.getMinecraft();
        boolean zoom = mc.currentScreen == null && KEY.getIsKeyPressed();
        if (zoom != zooming) {
            zooming = zoom;
            if (zoom) {
                smoothBefore = mc.gameSettings.smoothCamera;
                if (Options.ZOOM_SMOOTH.on()) {
                    mc.gameSettings.smoothCamera = true;
                }
            } else {
                mc.gameSettings.smoothCamera = smoothBefore;
            }
        }
        return zoom ? fov / Options.ZOOM_FACTOR.get() : fov;
    }
}
