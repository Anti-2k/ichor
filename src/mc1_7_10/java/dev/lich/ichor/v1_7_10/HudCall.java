package dev.lich.ichor.v1_7_10;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiIngame;

/**
 * Stands in for the game's HUD in {@code EntityRenderer}'s call of it, to draw it through {@link Hud#overlay}. The call
 * itself has to stay in {@code updateCameraAndRender}: LiteLoader's transformer runs after the Mixins and looks for it
 * there to put its HUD events around it, and without them its mods (VoxelMap's minimap) are never asked to draw. So only
 * what the call is made on is swapped. Those events come outside of HUD Frame Rate's image, in every frame.
 */
public final class HudCall extends GuiIngame {
    private static HudCall instance;

    private final Minecraft game;
    private GuiIngame hud;

    private HudCall(Minecraft mc) {
        super(mc);
        game = mc;
    }

    /** What to call in place of {@code hud}. */
    public static GuiIngame around(Minecraft mc, GuiIngame hud) {
        if (instance == null) {
            instance = new HudCall(mc);
        }
        instance.hud = hud;
        return instance;
    }

    @Override
    public void renderGameOverlay(float partialTicks, boolean screen, int mouseX, int mouseY) {
        Hud.overlay(game, partialTicks, () -> hud.renderGameOverlay(partialTicks, screen, mouseX, mouseY));
    }
}
