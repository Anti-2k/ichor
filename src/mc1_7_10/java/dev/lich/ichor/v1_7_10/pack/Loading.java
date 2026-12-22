package dev.lich.ichor.v1_7_10.pack;

import dev.lich.ichor.pack.CustomLoadingScreens;
import dev.lich.ichor.v1_7_10.Draws;
import dev.lich.ichor.v1_7_10.Packs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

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
            dimension = mc.theWorld.provider.dimensionId;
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
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_FOG);
        mc.getTextureManager().bindTexture(TEXTURES.computeIfAbsent(screen.texture(), ResourceLocation::new));
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        double[] c = screen.coordinates(width, height);
        double du = c[0];
        double dv = c[1];
        double u = c[2];
        double v = c[3];
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        tessellator.setColorOpaque_I(0xFFFFFF);
        tessellator.addVertexWithUV(0.0D, height, 0.0D, du, dv + v);
        tessellator.addVertexWithUV(width, height, 0.0D, du + u, dv + v);
        tessellator.addVertexWithUV(width, 0.0D, 0.0D, du + u, dv);
        tessellator.addVertexWithUV(0.0D, 0.0D, 0.0D, du, dv);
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
        ScaledResolution resolution = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
        draw(resolution.getScaledWidth(), resolution.getScaledHeight());
        return false;
    }
}
