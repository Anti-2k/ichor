package dev.lich.ichor.v1_8_9.gui;

import dev.lich.ichor.Ichor;
import dev.lich.ichor.options.Options;
import dev.lich.ichor.options.SettingsScreen;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;

/**
 * Minecraft 1.8.9's video settings, in place of the game's: the mod's {@link SettingsScreen} (tabs, search,
 * descriptions, staged changes), drawn with the game's rectangles and font and fed its mouse and keys. Also the mod's
 * config screen in Lich's Mods screen ({@code config} in {@code lich.mod.json}).
 */
public final class VideoScreen extends CanvasScreen implements SettingsScreen.Host {
    private final GuiScreen parent;
    private SettingsScreen ui;
    private int scale;

    public VideoScreen(GuiScreen parent) {
        // Only the Mods screen gets here with OptiFine, where no setting would do anything: it then turns its Config
        // button off and logs this.
        if (Ichor.optiFine() != null) {
            throw new IllegalStateException("Ichor is off, as OptiFine is installed: its settings would do nothing");
        }
        this.parent = parent;
    }

    @Override
    public void initGui() {
        if (ui == null) {
            ui = new SettingsScreen(Options.TABS, Options.NOT_ON_1_8_9, name -> GameOption.of(mc, name), this, this);
        }
        ui.resize(width, height);
        scale = mc.gameSettings.guiScale;
        Keyboard.enableRepeatEvents(true);
    }

    /** Scrolls the list by {@code rows} (the {@code scroll} debug command). */
    public void scrollBy(int rows) {
        ui.scrollBy(rows);
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            ui.scrollBy(-2 * Integer.signum(wheel));
        }
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        ui.press(x, y, button);
    }

    @Override
    protected void mouseReleased(int x, int y, int button) {
        if (button >= 0) {
            ui.release();
        }
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long time) {
        ui.drag(x, y);
    }

    @Override
    protected void keyTyped(char character, int code) {
        if (!ui.key(character, code) && code == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parent);
        }
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        ui.applyAll();
        Options.save();
        mc.gameSettings.saveOptions();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        ui.draw(mouseX, mouseY);
    }

    // SettingsScreen.Host

    @Override
    public void done() {
        mc.displayGuiScreen(parent);
    }

    @Override
    public void shaderPacks() {
        mc.displayGuiScreen(new ShadersScreen(this));
    }

    @Override
    public void applied() {
        mc.gameSettings.saveOptions();
        if (mc.gameSettings.guiScale != scale) {
            ScaledResolution resolution = new ScaledResolution(mc);
            setWorldAndResolution(mc, resolution.getScaledWidth(), resolution.getScaledHeight());
        }
    }
}
