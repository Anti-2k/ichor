package dev.lich.ichor.v1_7_10.pack;

import dev.lich.ichor.pack.CustomPanorama;
import dev.lich.ichor.v1_7_10.Packs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/**
 * Resource packs' main menu panoramas ({@link CustomPanorama}), picked on every resource reload. While one is
 * picked, {@code GuiMainMenuMixin} has the menu's background drawn here: the game's {@code renderSkybox},
 * {@code drawPanorama} and {@code rotateAndBlurSkybox} with the panorama's faces and blur passes, as OptiFine draws
 * them; and its two gradients take the panorama's colours.
 */
public final class Panorama {
    private static volatile CustomPanorama.Panorama current;
    private static ResourceLocation[] faces;

    private Panorama() {
    }

    public static void reload(IResourceManager resources) {
        CustomPanorama.Panorama picked = CustomPanorama.pick(Packs.resources(resources));
        ResourceLocation[] locations = null;
        if (picked != null) {
            locations = new ResourceLocation[6];
            for (int i = 0; i < 6; i++) {
                locations[i] = new ResourceLocation(picked.face(i));
            }
        }
        faces = locations;
        current = picked;
    }

    /** The colours of one of the menu's gradients, or null to leave it out. */
    public static int[] gradient(int top, int bottom) {
        CustomPanorama.Panorama panorama = current;
        return panorama == null ? new int[]{top, bottom} : CustomPanorama.gradient(panorama, top, bottom);
    }

    /** {@code GuiMainMenu.renderSkybox} with the picked panorama; false (the game draws its own) when none is. */
    public static boolean renderSkybox(GuiMainMenu menu, float zLevel, int timer, ResourceLocation background, float partialTicks) {
        CustomPanorama.Panorama panorama = current;
        ResourceLocation[] locations = faces;
        if (panorama == null || locations == null) {
            return false;
        }
        Minecraft mc = Minecraft.getMinecraft();
        mc.getFramebuffer().unbindFramebuffer();
        GL11.glViewport(0, 0, 256, 256);
        drawPanorama(mc, locations, panorama.blur1(), timer, partialTicks);
        blur(mc, menu, zLevel, background, panorama.blur2());
        for (int i = 0; i < panorama.blur3(); i++) {
            blur(mc, menu, zLevel, background, panorama.blur2());
            blur(mc, menu, zLevel, background, panorama.blur2());
        }
        mc.getFramebuffer().bindFramebuffer(true);
        GL11.glViewport(0, 0, mc.displayWidth, mc.displayHeight);
        float scale = menu.width > menu.height ? 120.0F / menu.width : 120.0F / menu.height;
        float u = menu.height * scale / 256.0F;
        float v = menu.width * scale / 256.0F;
        int w = menu.width;
        int h = menu.height;
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        tessellator.setColorRGBA_F(1.0F, 1.0F, 1.0F, 1.0F);
        tessellator.addVertexWithUV(0.0D, h, zLevel, 0.5F - u, 0.5F + v);
        tessellator.addVertexWithUV(w, h, zLevel, 0.5F - u, 0.5F - v);
        tessellator.addVertexWithUV(w, 0.0D, zLevel, 0.5F + u, 0.5F - v);
        tessellator.addVertexWithUV(0.0D, 0.0D, zLevel, 0.5F + u, 0.5F + v);
        tessellator.draw();
        return true;
    }

    private static void drawPanorama(Minecraft mc, ResourceLocation[] locations, int passes, int timer, float partialTicks) {
        Tessellator tessellator = Tessellator.instance;
        GL11.glMatrixMode(5889);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        // gluPerspective(120, 1, 0.05, 10) as the game sets it; GLU isn't one of the calls patch code may make.
        double top = 0.05 * Math.tan(Math.toRadians(120.0 / 2));
        GL11.glFrustum(-top, top, -top, top, 0.05, 10.0);
        GL11.glMatrixMode(5888);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glRotatef(180.0F, 1.0F, 0.0F, 0.0F);
        GL11.glRotatef(90.0F, 0.0F, 0.0F, 1.0F);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDepthMask(false);
        OpenGlHelper.glBlendFunc(770, 771, 1, 0);
        int grid = 8;
        for (int pass = 0; pass < passes; pass++) {
            GL11.glPushMatrix();
            float x = ((float) (pass % grid) / grid - 0.5F) / 64.0F;
            float y = ((float) (pass / grid) / grid - 0.5F) / 64.0F;
            GL11.glTranslatef(x, y, 0.0F);
            GL11.glRotatef(MathHelper.sin((timer + partialTicks) / 400.0F) * 25.0F + 20.0F, 1.0F, 0.0F, 0.0F);
            GL11.glRotatef(-(timer + partialTicks) * 0.1F, 0.0F, 1.0F, 0.0F);
            for (int face = 0; face < 6; face++) {
                GL11.glPushMatrix();
                switch (face) {
                    case 1 -> GL11.glRotatef(90.0F, 0.0F, 1.0F, 0.0F);
                    case 2 -> GL11.glRotatef(180.0F, 0.0F, 1.0F, 0.0F);
                    case 3 -> GL11.glRotatef(-90.0F, 0.0F, 1.0F, 0.0F);
                    case 4 -> GL11.glRotatef(90.0F, 1.0F, 0.0F, 0.0F);
                    case 5 -> GL11.glRotatef(-90.0F, 1.0F, 0.0F, 0.0F);
                    default -> {
                    }
                }
                mc.getTextureManager().bindTexture(locations[face]);
                int alpha = 255 / (pass + 1);
                tessellator.startDrawingQuads();
                tessellator.setColorRGBA_I(16777215, alpha);
                tessellator.addVertexWithUV(-1.0D, -1.0D, 1.0D, 0.0D, 0.0D);
                tessellator.addVertexWithUV(1.0D, -1.0D, 1.0D, 1.0D, 0.0D);
                tessellator.addVertexWithUV(1.0D, 1.0D, 1.0D, 1.0D, 1.0D);
                tessellator.addVertexWithUV(-1.0D, 1.0D, 1.0D, 0.0D, 1.0D);
                tessellator.draw();
                GL11.glPopMatrix();
            }
            GL11.glPopMatrix();
            GL11.glColorMask(true, true, true, false);
        }
        tessellator.setTranslation(0.0D, 0.0D, 0.0D);
        GL11.glColorMask(true, true, true, true);
        GL11.glMatrixMode(5889);
        GL11.glPopMatrix();
        GL11.glMatrixMode(5888);
        GL11.glPopMatrix();
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
    }

    private static void blur(Minecraft mc, GuiMainMenu menu, float zLevel, ResourceLocation background, int quads) {
        mc.getTextureManager().bindTexture(background);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, 256, 256);
        GL11.glEnable(GL11.GL_BLEND);
        OpenGlHelper.glBlendFunc(770, 771, 1, 0);
        GL11.glColorMask(true, true, true, false);
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        int spread = 3;
        for (int i = 0; i < quads; i++) {
            float alpha = 1.0F / (i + 1);
            int w = menu.width;
            int h = menu.height;
            float offset = (float) (i - spread / 2) / 256.0F;
            tessellator.setColorRGBA_F(1.0F, 1.0F, 1.0F, alpha);
            tessellator.addVertexWithUV(w, h, zLevel, 0.0F + offset, 1.0D);
            tessellator.addVertexWithUV(w, 0.0D, zLevel, 1.0F + offset, 1.0D);
            tessellator.addVertexWithUV(0.0D, 0.0D, zLevel, 1.0F + offset, 0.0D);
            tessellator.addVertexWithUV(0.0D, h, zLevel, 0.0F + offset, 0.0D);
        }
        tessellator.draw();
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glColorMask(true, true, true, true);
    }
}
