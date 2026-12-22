package dev.lich.ichor.v1_8_9.pack;

import dev.lich.ichor.pack.CustomLoadingScreens;
import dev.lich.ichor.v1_8_9.Draws;
import dev.lich.ichor.v1_8_9.Packs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/**
 * Resource packs' loading screen backgrounds ({@link CustomLoadingScreens}), read on every resource reload and drawn in
 * place of the dirt by the terrain and working screens and the loading progress screen. The dimension is the world's,
 * or the last world's while none is loaded.
 */
public final class Loading {
    private static volatile Map<Integer, CustomLoadingScreens.Screen> screens = Map.of();
    private static final Map<String, ResourceLocation> TEXTURES = new HashMap<>();
    private static int dimension;

    private Loading() {
    }

    public static void reload(IResourceManager resources) {
        screens = CustomLoadingScreens.load(Packs.resources(resources));
    }

    private static CustomLoadingScreens.Screen current() {
        Map<Integer, CustomLoadingScreens.Screen> map = screens;
        if (map.isEmpty()) {
            return null;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld != null) {
            dimension = mc.theWorld.provider.getDimensionId();
        }
        return map.get(dimension);
    }

    /** Draws the background of the current dimension over the GUI's {@code width} by {@code height}; false if none. */
    public static boolean draw(int width, int height) {
        CustomLoadingScreens.Screen screen = current();
        if (screen == null) {
            return false;
        }
        Minecraft mc = Minecraft.getMinecraft();
        GlStateManager.disableLighting();
        GlStateManager.disableFog();
        mc.getTextureManager().bindTexture(TEXTURES.computeIfAbsent(screen.texture(), ResourceLocation::new));
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        double[] c = screen.coordinates(width, height);
        double du = c[0];
        double dv = c[1];
        double u = c[2];
        double v = c[3];
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer buffer = tessellator.getWorldRenderer();
        buffer.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
        buffer.pos(0.0D, height, 0.0D).tex(du, dv + v).color(255, 255, 255, 255).endVertex();
        buffer.pos(width, height, 0.0D).tex(du + u, dv + v).color(255, 255, 255, 255).endVertex();
        buffer.pos(width, 0.0D, 0.0D).tex(du + u, dv).color(255, 255, 255, 255).endVertex();
        buffer.pos(0.0D, 0.0D, 0.0D).tex(du, dv).color(255, 255, 255, 255).endVertex();
        tessellator.draw();
        return true;
    }

    /**
     * The loading progress screen's dirt (the Tessellator holds its quad): the background drawn instead when there is
     * one. Whether the game should draw its quad.
     */
    public static boolean progress(Tessellator tessellator) {
        if (current() == null) {
            return true;
        }
        Draws.discard(tessellator);
        Minecraft mc = Minecraft.getMinecraft();
        ScaledResolution resolution = new ScaledResolution(mc);
        draw(resolution.getScaledWidth(), resolution.getScaledHeight());
        return false;
    }
}
