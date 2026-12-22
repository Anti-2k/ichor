package dev.lich.ichor.v1_8_9.pack;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.pack.Formats;
import dev.lich.ichor.pack.HdFont;
import dev.lich.ichor.patch.Glyphs;
import dev.lich.ichor.patch.SignText;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Resource packs' HD fonts as OptiFine on 1.8.9 draws them ({@link HdFont}): the font texture from
 * {@code mcpatcher/font} when a pack has it, widths in fractions of a GUI pixel from the texture and its properties,
 * letters advanced by those widths. {@code FontRendererMixin} hands the game's methods over here only for a font that
 * has such a texture or properties ({@link #active}); the game's own font is drawn by the game's code as before.
 */
public final class Fonts {
    /** Unicode pages' textures as the packs have them, by page; emptied on every reload. */
    private static final Map<Integer, ResourceLocation> PAGES = new HashMap<>();

    private Fonts() {
    }

    /** What the Mixin keeps on each font. */
    public interface Holder {
        HdFont ichor$hdFont();

        void ichor$setHdFont(HdFont font);

        ResourceLocation ichor$baseTexture();

        void ichor$setBaseTexture(ResourceLocation location);
    }

    /** The font's widths from its pack, or null when the game draws it. */
    public static HdFont active(FontRenderer font) {
        return ((Holder) font).ichor$hdFont();
    }

    /** Before the game reads the font texture: the pack's mcpatcher/font copy in its place, if there is one. */
    public static void beforeRead(FontRenderer font) {
        Holder holder = (Holder) font;
        if (holder.ichor$baseTexture() == null) {
            holder.ichor$setBaseTexture(font.locationFontTexture);
        }
        PAGES.clear();
        font.locationFontTexture = hd(holder.ichor$baseTexture());
    }

    /** After the game has read its widths: the pack's, if the texture isn't the game's own 128 pixels or has properties. */
    public static void afterRead(FontRenderer font) {
        SignText.fontsChanged();
        Holder holder = (Holder) font;
        holder.ichor$setHdFont(null);
        if (!Options.CUSTOM_FONTS.on()) {
            return;
        }
        ResourceLocation location = font.locationFontTexture;
        IResourceManager resources = Minecraft.getMinecraft().getResourceManager();
        Properties props = null;
        String propsPath = HdFont.propertiesPath(location.getResourcePath());
        if (propsPath != null) {
            try (InputStream in = resources.getResource(new ResourceLocation(location.getResourceDomain(), propsPath)).getInputStream()) {
                props = new Properties();
                props.load(in);
            } catch (Exception e) {
                props = null;
            }
        }
        BufferedImage image;
        try (InputStream in = resources.getResource(location).getInputStream()) {
            image = ImageIO.read(in);
        } catch (Exception e) {
            return;
        }
        if (image == null || image.getWidth() == 128 && props == null && location.equals(holder.ichor$baseTexture())) {
            return;
        }
        int width = image.getWidth();
        int height = image.getHeight();
        int[] argb = new int[width * height];
        image.getRGB(0, 0, width, height, argb, 0, width);
        HdFont hd = new HdFont(argb, width, height, props);
        for (int i = 0; i < 256; i++) {
            font.charWidth[i] = Math.round(hd.widths[i]);
        }
        holder.ichor$setHdFont(hd);
    }

    /** A font texture's mcpatcher/font copy if Custom Fonts is on and a pack has it, else the texture. */
    private static ResourceLocation hd(ResourceLocation location) {
        if (!Options.CUSTOM_FONTS.on() || location == null) {
            return location;
        }
        String path = HdFont.hdPath(location.getResourcePath());
        if (path == null) {
            return location;
        }
        ResourceLocation hd = new ResourceLocation(location.getResourceDomain(), path);
        try {
            Minecraft.getMinecraft().getResourceManager().getResource(hd).getInputStream().close();
            return hd;
        } catch (Exception e) {
            return location;
        }
    }

    /** A Unicode page's texture: the pack's mcpatcher/font copy if there is one. */
    public static ResourceLocation page(int page, ResourceLocation location) {
        if (!Options.CUSTOM_FONTS.on()) {
            return location;
        }
        return PAGES.computeIfAbsent(page, p -> hd(location));
    }

    /** An ASCII letter as OptiFine draws it: 7 of the cell's 8 columns, advanced by its width. */
    public static float renderDefaultChar(FontRenderer font, HdFont hd, int ch, boolean italic) {
        float u = ch % 16 * 8;
        float v = ch / 16 * 8;
        float slant = italic ? 1.0F : 0.0F;
        font.renderEngine.bindTexture(font.locationFontTexture);
        float w = 7.99F;
        float x = font.posX;
        float y = font.posY;
        Glyphs.begin(5);
        Glyphs.texCoord(u / 128.0F, v / 128.0F);
        Glyphs.vertex(x + slant, y, 0.0F);
        Glyphs.texCoord(u / 128.0F, (v + 7.99F) / 128.0F);
        Glyphs.vertex(x - slant, y + 7.99F, 0.0F);
        Glyphs.texCoord((u + w - 1.0F) / 128.0F, v / 128.0F);
        Glyphs.vertex(x + w - 1.0F + slant, y, 0.0F);
        Glyphs.texCoord((u + w - 1.0F) / 128.0F, (v + 7.99F) / 128.0F);
        Glyphs.vertex(x + w - 1.0F - slant, y + 7.99F, 0.0F);
        Glyphs.end();
        return hd.widths[ch];
    }

    /** A space's advance: its width in the ASCII page, or 4 in Unicode mode. */
    public static float space(FontRenderer font, HdFont hd, char c) {
        return font.unicodeFlag ? 4.0F : hd.widths[c & 255];
    }

    private static float renderChar(FontRenderer font, HdFont hd, char c, boolean italic) {
        if (c == ' ' || c == 160) {
            return space(font, hd, c);
        }
        int index = Formats.ASCII.indexOf(c);
        return index != -1 && !font.unicodeFlag ? renderDefaultChar(font, hd, index, italic) : font.renderUnicodeChar(c, italic);
    }

    /** The game's renderStringAtPos with fractional advances and bold offset. */
    public static void renderStringAtPos(FontRenderer font, HdFont hd, String text, boolean shadow) {
        for (int i = 0; i < text.length(); ++i) {
            char c = text.charAt(i);
            if (c == 167 && i + 1 < text.length()) {
                int code = "0123456789abcdefklmnor".indexOf(text.toLowerCase(Locale.ENGLISH).charAt(i + 1));
                if (code < 16) {
                    font.randomStyle = false;
                    font.boldStyle = false;
                    font.strikethroughStyle = false;
                    font.underlineStyle = false;
                    font.italicStyle = false;
                    if (code < 0 || code > 15) {
                        code = 15;
                    }
                    if (shadow) {
                        code += 16;
                    }
                    int color = font.colorCode[code];
                    font.textColor = color;
                    GlStateManager.color((color >> 16) / 255.0F, (color >> 8 & 255) / 255.0F, (color & 255) / 255.0F, font.alpha);
                } else if (code == 16) {
                    font.randomStyle = true;
                } else if (code == 17) {
                    font.boldStyle = true;
                } else if (code == 18) {
                    font.strikethroughStyle = true;
                } else if (code == 19) {
                    font.underlineStyle = true;
                } else if (code == 20) {
                    font.italicStyle = true;
                } else if (code == 21) {
                    font.randomStyle = false;
                    font.boldStyle = false;
                    font.strikethroughStyle = false;
                    font.underlineStyle = false;
                    font.italicStyle = false;
                    GlStateManager.color(font.red, font.blue, font.green, font.alpha);
                }
                ++i;
                continue;
            }
            int index = Formats.ASCII.indexOf(c);
            if (font.randomStyle && index != -1) {
                int width = charWidth(font, hd, c);
                char other;
                do {
                    index = font.fontRandom.nextInt(Formats.ASCII.length());
                    other = Formats.ASCII.charAt(index);
                } while (width != charWidth(font, hd, other));
                c = other;
            }
            float offset = index != -1 && !font.unicodeFlag ? hd.offsetBold : 0.5F;
            boolean shift = (c == 0 || index == -1 || font.unicodeFlag) && shadow;
            if (shift) {
                font.posX -= offset;
                font.posY -= offset;
            }
            float advance = renderChar(font, hd, c, font.italicStyle);
            if (shift) {
                font.posX += offset;
                font.posY += offset;
            }
            if (font.boldStyle) {
                font.posX += offset;
                if (shift) {
                    font.posX -= offset;
                    font.posY -= offset;
                }
                renderChar(font, hd, c, font.italicStyle);
                font.posX -= offset;
                if (shift) {
                    font.posX += offset;
                    font.posY += offset;
                }
                advance += offset;
            }
            if (font.strikethroughStyle) {
                float y = font.posY + font.FONT_HEIGHT / 2;
                line(font, font.posX, y, font.posX + advance, y - 1.0F);
            }
            if (font.underlineStyle) {
                float y = font.posY + font.FONT_HEIGHT;
                line(font, font.posX - 1.0F, y, font.posX + advance, y - 1.0F);
            }
            font.posX += advance;
        }
    }

    private static void line(FontRenderer font, float x0, float y0, float x1, float y1) {
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer buffer = tessellator.getWorldRenderer();
        GlStateManager.disableTexture2D();
        buffer.begin(7, DefaultVertexFormats.POSITION);
        buffer.pos(x0, y0, 0.0D).endVertex();
        buffer.pos(x1, y0, 0.0D).endVertex();
        buffer.pos(x1, y1, 0.0D).endVertex();
        buffer.pos(x0, y1, 0.0D).endVertex();
        tessellator.draw();
        GlStateManager.enableTexture2D();
    }

    /** A letter's width: -1 for the section sign. */
    public static float charWidthFloat(FontRenderer font, HdFont hd, char c) {
        if (c == 167) {
            return -1.0F;
        }
        if (c == ' ' || c == 160) {
            return hd.widths[32];
        }
        int index = Formats.ASCII.indexOf(c);
        if (c > 0 && index != -1 && !font.unicodeFlag) {
            return hd.widths[index];
        }
        if (font.glyphWidth[c] != 0) {
            int start = font.glyphWidth[c] >>> 4;
            int end = font.glyphWidth[c] & 15;
            if (end > 7) {
                end = 15;
                start = 0;
            }
            ++end;
            return (end - start) / 2 + 1;
        }
        return 0.0F;
    }

    public static int charWidth(FontRenderer font, HdFont hd, char c) {
        return Math.round(charWidthFloat(font, hd, c));
    }

    /** A text's width: the letters' widths added up, then rounded. */
    public static int stringWidth(FontRenderer font, HdFont hd, String text) {
        if (text == null) {
            return 0;
        }
        float width = 0.0F;
        boolean bold = false;
        for (int i = 0; i < text.length(); ++i) {
            char c = text.charAt(i);
            float w = charWidthFloat(font, hd, c);
            if (w < 0.0F && i < text.length() - 1) {
                ++i;
                c = text.charAt(i);
                if (c != 'l' && c != 'L') {
                    if (c == 'r' || c == 'R') {
                        bold = false;
                    }
                } else {
                    bold = true;
                }
                w = 0.0F;
            }
            width += w;
            if (bold && w > 0.0F) {
                width += font.unicodeFlag ? 1.0F : hd.offsetBold;
            }
        }
        return Math.round(width);
    }

    /** {@code blend=true}: blending on around the string, the state before put back after. */
    private static boolean blendWas;
    private static int srcWas;
    private static int dstWas;

    public static void blendBegin(FontRenderer font) {
        HdFont hd = active(font);
        if (hd == null || !hd.blend) {
            return;
        }
        blendWas = org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_BLEND);
        srcWas = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_BLEND_SRC);
        dstWas = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_BLEND_DST);
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(770, 771);
    }

    public static void blendEnd(FontRenderer font) {
        HdFont hd = active(font);
        if (hd == null || !hd.blend) {
            return;
        }
        if (blendWas) {
            GlStateManager.enableBlend();
        } else {
            GlStateManager.disableBlend();
        }
        GlStateManager.blendFunc(srcWas, dstWas);
    }
}
