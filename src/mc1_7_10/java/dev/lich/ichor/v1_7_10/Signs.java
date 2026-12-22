package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.patch.SignText;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.inventory.GuiEditSign;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntitySign;

/** Draws signs' text from display lists ({@link SignText}) in place of the sign renderer's loop over its lines. */
public final class Signs {
    /** The answer for the sign being drawn, or -1 before its loop has asked: the loop asks before every line. */
    private static int answer = -1;

    private Signs() {
    }

    /** The game's renderer starts on a sign. */
    public static void begin() {
        answer = -1;
    }

    /**
     * How many lines the game's sign renderer draws itself: none when the text is out of sight or was drawn here, all
     * of them otherwise. Called where its loop asks for the number of lines, with the text's matrix set.
     */
    public static int lines(String[] text, TileEntitySign sign, double x, double y, double z) {
        if (answer < 0) {
            answer = draw(text, sign, x, y, z);
        }
        return answer;
    }

    private static int draw(String[] text, TileEntitySign sign, double x, double y, double z) {
        Minecraft mc = Minecraft.getMinecraft();
        if (sign.lineBeingEdited >= 0 || mc.currentScreen instanceof GuiEditSign) {
            return text.length;
        }
        if (!SignText.visible(x, y, z, SignText.angle(sign.getBlockType() == Blocks.standing_sign, sign.getBlockMetadata()))) {
            return 0;
        }
        if (!Options.FAST_SIGN_TEXT.on()) {
            return text.length;
        }
        FontRenderer font = TileEntityRendererDispatcher.instance.getFontRenderer();
        if (font == null) {
            return text.length;
        }
        SignText.Holder holder = (SignText.Holder) sign;
        SignText cached = holder.ichor$text();
        if (cached == null) {
            cached = new SignText();
            holder.ichor$setText(cached);
        }
        int color = 0;
        if (!cached.current(text, color, font.getUnicodeFlag())) {
            cached.seen(text, color, font.getUnicodeFlag());
            return text.length;
        }
        if (!cached.ready()) {
            build(cached, text, color, font);
        }
        if (!cached.cached()) {
            return text.length;
        }
        if (cached.drawable()) {
            cached.draw();
        }
        return 0;
    }

    private static void build(SignText cached, String[] text, int color, FontRenderer font) {
        String[] strings = new String[text.length];
        boolean visible = false;
        for (int i = 0; i < text.length; i++) {
            strings[i] = text[i];
            visible |= text[i] != null && font.getStringWidth(text[i]) > 0;
        }
        cached.build(strings, visible, () -> {
            for (int i = 0; i < strings.length; i++) {
                if (strings[i] != null) {
                    font.drawString(strings[i], -font.getStringWidth(strings[i]) / 2, i * 10 - strings.length * 5, color);
                }
            }
        });
    }
}
