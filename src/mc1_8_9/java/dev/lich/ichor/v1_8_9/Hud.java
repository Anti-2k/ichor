package dev.lich.ichor.v1_8_9;

import dev.lich.ichor.patch.FpsOverlay;
import dev.lich.ichor.patch.HudCache;
import dev.lich.ichor.patch.SteadyDebug;
import dev.lich.ichor.v1_8_9.mixin.GuiIngameAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.settings.GameSettings;
import org.lwjgl.opengl.GL11;

/**
 * The HUD on 1.8.9, where {@code EntityRenderer} calls it ({@code EntityRendererMixin}: Forge replaces the HUD's class
 * but not that call): HUD Frame Rate ({@link HudCache}), then the FPS Counter, the frame rate and chunk updates in a corner
 * ({@link FpsOverlay}). The end of a frame's HUD for F3 Update Interval. State changes go through
 * {@link GlStateManager}, whose cache would otherwise go stale.
 */
public final class Hud {
    private Hud() {
    }

    /** In place of the game's call of the HUD ({@code hud}). */
    public static void overlay(Minecraft mc, float partialTicks, Runnable hud) {
        int mode = HudCache.begin(mc.displayWidth, mc.displayHeight, key(mc));
        if (mode != HudCache.CACHED) {
            hud.run();
            if (mode == HudCache.CAPTURE) {
                HudCache.end();
            }
            SteadyDebug.frame();
        }
        if (mode != HudCache.LIVE) {
            cached(mc, partialTicks);
        }
        fps(mc);
    }

    /** What makes the HUD be drawn again at once when it changes. */
    private static long key(Minecraft mc) {
        GameSettings settings = mc.gameSettings;
        long key = mc.displayWidth * 31L + mc.displayHeight;
        key = key * 31 + settings.guiScale;
        key = key * 31 + (settings.showDebugInfo ? 1 : 0) + (settings.hideGUI ? 2 : 0) + (mc.currentScreen != null ? 4 : 0);
        if (mc.thePlayer != null) {
            key = key * 31 + mc.thePlayer.inventory.currentItem;
        }
        return key;
    }

    /** The vignette and the crosshair as the game draws them, then the HUD's image over them. */
    private static void cached(Minecraft mc, float partialTicks) {
        ScaledResolution screen = new ScaledResolution(mc);
        mc.entityRenderer.setupOverlayRendering();
        GlStateManager.enableBlend();
        if (HudCache.vignette() && mc.thePlayer != null) {
            ((GuiIngameAccessor) mc.ingameGUI).ichor$renderVignette(mc.thePlayer.getBrightness(partialTicks), screen);
        }
        for (HudCache.Rect rect : HudCache.rects()) {
            GlStateManager.enableBlend();
            GlStateManager.enableAlpha();
            GlStateManager.color(1f, 1f, 1f, 1f);
            GlStateManager.bindTexture(rect.texture());
            GlStateManager.tryBlendFuncSeparate(GL11.GL_ONE_MINUS_DST_COLOR, GL11.GL_ONE_MINUS_SRC_COLOR, 1, 0);
            ((Gui) rect.gui()).drawTexturedModalRect(rect.x(), rect.y(), rect.u(), rect.v(), rect.width(), rect.height());
        }
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        GlStateManager.disableDepth();
        GlStateManager.depthMask(false);
        GlStateManager.disableAlpha();
        GlStateManager.disableLighting();
        GlStateManager.enableTexture2D();
        GlStateManager.enableBlend();
        // The image's colours are premultiplied by their alpha.
        GlStateManager.tryBlendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GlStateManager.color(1f, 1f, 1f, 1f);
        GlStateManager.bindTexture(HudCache.texture());
        double width = screen.getScaledWidth_double();
        double height = screen.getScaledHeight_double();
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer buffer = tessellator.getWorldRenderer();
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
        // The image's first row is the window's top one.
        buffer.pos(0, height, 0).tex(0, 1).endVertex();
        buffer.pos(width, height, 0).tex(1, 1).endVertex();
        buffer.pos(width, 0, 0).tex(1, 0).endVertex();
        buffer.pos(0, 0, 0).tex(0, 0).endVertex();
        tessellator.draw();
        GlStateManager.depthMask(true);
        if (depth) {
            GlStateManager.enableDepth();
        }
        GlStateManager.enableAlpha();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.disableBlend();
    }

    private static void fps(Minecraft mc) {
        FpsOverlay.frame();
        if (!FpsOverlay.on() || mc.gameSettings.showDebugInfo || mc.gameSettings.hideGUI) {
            return;
        }
        FontRenderer font = mc.fontRendererObj;
        String text = FpsOverlay.text(mc.debug);
        int x = 2;
        int y = 2;
        if (FpsOverlay.right() || FpsOverlay.bottom()) {
            ScaledResolution screen = new ScaledResolution(mc);
            if (FpsOverlay.right()) {
                x = screen.getScaledWidth() - font.getStringWidth(text) - 2;
            }
            if (FpsOverlay.bottom()) {
                y = screen.getScaledHeight() - font.FONT_HEIGHT - 1;
            }
        }
        font.drawStringWithShadow(text, x, y, 0xFFFFFF);
    }
}
