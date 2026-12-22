package dev.lich.ichor.v1_8_9;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.patch.SignText;
import dev.lich.ichor.v1_8_9.pack.Colors;
import dev.lich.ichor.v1_8_9.pack.Emissive;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiUtilRenderComponents;
import net.minecraft.client.gui.inventory.GuiEditSign;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.util.IChatComponent;

import java.util.List;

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
    public static int lines(IChatComponent[] text, TileEntitySign sign, double x, double y, double z) {
        if (answer < 0) {
            answer = draw(text, sign, x, y, z);
        }
        return answer;
    }

    private static int draw(IChatComponent[] text, TileEntitySign sign, double x, double y, double z) {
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
        if (Emissive.secondPass()) {
            return 0; // The font has no emissive texture, so the pass would draw nothing.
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
        int color = Colors.signText(0);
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
            GlStateManager.enableAlpha();
            cached.draw();
            forget();
        }
        return 0;
    }

    private static void build(SignText cached, IChatComponent[] text, int color, FontRenderer font) {
        String[] strings = new String[text.length];
        boolean visible = false;
        for (int i = 0; i < text.length; i++) {
            if (text[i] == null) {
                continue;
            }
            List<IChatComponent> split = GuiUtilRenderComponents.splitText(text[i], 90, font, false, true);
            strings[i] = split != null && !split.isEmpty() ? split.get(0).getFormattedText() : "";
            visible |= font.getStringWidth(strings[i]) > 0;
        }
        // What the list sets mustn't depend on what GlStateManager believes is set now: it would leave those calls out.
        GlStateManager.enableAlpha();
        GlStateManager.enableTexture2D();
        forget();
        cached.build(strings, visible, () -> {
            for (int i = 0; i < strings.length; i++) {
                if (strings[i] != null) {
                    font.drawString(strings[i], -font.getStringWidth(strings[i]) / 2, i * 10 - strings.length * 5, color);
                }
            }
        });
        forget();
    }

    /** A list set the colour and the texture without {@code GlStateManager} knowing: its next calls are made whatever it has. */
    private static void forget() {
        GlStateManager.resetColor();
        GlStateManager.textureState[GlStateManager.activeTextureUnit].textureName = -1;
    }
}
