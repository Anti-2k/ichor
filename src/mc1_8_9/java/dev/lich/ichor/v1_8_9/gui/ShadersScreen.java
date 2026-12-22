package dev.lich.ichor.v1_8_9.gui;

import dev.lich.ichor.options.ShaderScreen;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;

/** Minecraft 1.8.9's screen of shader packs and their settings: the mod's {@link ShaderScreen}, opened from {@link VideoScreen}. */
public final class ShadersScreen extends CanvasScreen implements ShaderScreen.Host {
    private final GuiScreen parent;
    private ShaderScreen ui;
    /** The game still hands over input that came with the click that closed the screen, like the button's release. */
    private boolean closed;

    public ShadersScreen(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    public void initGui() {
        if (ui == null || closed) {
            ui = new ShaderScreen(this, this);
            closed = false;
        }
        ui.resize(width, height);
        Keyboard.enableRepeatEvents(true);
    }

    /** Scrolls the settings by {@code rows} (the {@code scroll} debug command). */
    public void scrollBy(int rows) {
        ui.scrollBy(rows, width);
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            ui.scrollBy(-2 * Integer.signum(wheel), Mouse.getEventX() * width / mc.displayWidth);
        }
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (!closed) {
            ui.press(x, y, button, isShiftKeyDown());
        }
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
        ui.apply();
        ui.close();
        closed = true;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        ui.draw(mouseX, mouseY);
    }

    // ShaderScreen.Host

    @Override
    public void done() {
        mc.displayGuiScreen(parent);
    }

    @Override
    public String language() {
        return mc.gameSettings.language;
    }
}
