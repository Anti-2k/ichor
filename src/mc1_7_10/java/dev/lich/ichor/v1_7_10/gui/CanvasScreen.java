package dev.lich.ichor.v1_7_10.gui;

import dev.lich.ichor.options.SettingsScreen;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import org.lwjgl.opengl.GL11;

import java.util.List;

/** A screen of the mod's: the game's rectangles, font, scissor and click sound to draw its layout with. */
abstract class CanvasScreen extends GuiScreen implements SettingsScreen.Canvas {
    /** Only for its click sound. */
    private final GuiButton sound = new GuiButton(0, 0, 0, "");

    @Override
    public void fill(int x0, int y0, int x1, int y1, int argb) {
        drawRect(x0, y0, x1, y1, argb);
    }

    @Override
    public void text(String text, int x, int y, int argb) {
        fontRendererObj.drawStringWithShadow(text, x, y, argb);
    }

    @Override
    public int width(String text) {
        return fontRendererObj.getStringWidth(text);
    }

    @Override
    public String trim(String text, int width) {
        if (fontRendererObj.getStringWidth(text) <= width) {
            return text;
        }
        return fontRendererObj.trimStringToWidth(text, width - fontRendererObj.getStringWidth("...")) + "...";
    }

    @Override
    @SuppressWarnings("unchecked") // 1.7.10's font returns a raw List
    public List<String> wrap(String text, int width) {
        return fontRendererObj.listFormattedStringToWidth(text, width);
    }

    @Override
    public void clip(int x, int y, int width, int height) {
        // The scissor box is in the window's pixels, from its bottom left corner.
        int factor = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight).getScaleFactor();
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(x * factor, mc.displayHeight - (y + height) * factor, width * factor, height * factor);
    }

    @Override
    public void unclip() {
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
    }

    @Override
    public void click() {
        sound.func_146113_a(mc.getSoundHandler());
    }
}
