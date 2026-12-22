package dev.lich.ichor.v1_7_10.gui;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiVideoSettings;

/** The game's screens the mod replaces with its own, whichever way they're opened. */
public final class Screens {
    private Screens() {
    }

    /** The screen to open instead of {@code screen}: the mod's video settings in place of the game's. */
    public static GuiScreen replace(GuiScreen screen) {
        if (screen != null && screen.getClass() == GuiVideoSettings.class) {
            return new VideoScreen(((GuiVideoSettings) screen).parentGuiScreen);
        }
        return screen;
    }
}
