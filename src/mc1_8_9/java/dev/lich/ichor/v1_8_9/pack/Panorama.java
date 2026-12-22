package dev.lich.ichor.v1_8_9.pack;

import dev.lich.ichor.pack.CustomPanorama;
import dev.lich.ichor.v1_8_9.Packs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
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
        GlStateManager.viewport(0, 0, 256, 256);
        drawPanorama(mc, locations, panorama.blur1(), timer, partialTicks);
        blur(mc, menu, zLevel, background, panorama.blur2());
        for (int i = 0; i < panorama.blur3(); i++) {
            blur(mc, menu, zLevel, background, panorama.blur2());
            blur(mc, menu, zLevel, background, panorama.blur2());
        }
        mc.getFramebuffer().bindFramebuffer(true);
        GlStateManager.viewport(0, 0, mc.displayWidth, mc.displayHeight);
        float scale = menu.width > menu.height ? 120.0F / menu.width : 120.0F / menu.height;
        float u = menu.height * scale / 256.0F;
        float v = menu.width * scale / 256.0F;
        int w = menu.width;
        int h = menu.height;
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer buffer = tessellator.getWorldRenderer();
        buffer.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
        buffer.pos(0.0D, h, zLevel).tex(0.5F - u, 0.5F + v).color(1.0F, 1.0F, 1.0F, 1.0F).endVertex();
        buffer.pos(w, h, zLevel).tex(0.5F - u, 0.5F - v).color(1.0F, 1.0F, 1.0F, 1.0F).endVertex();
        buffer.pos(w, 0.0D, zLevel).tex(0.5F + u, 0.5F - v).color(1.0F, 1.0F, 1.0F, 1.0F).endVertex();
        buffer.pos(0.0D, 0.0D, zLevel).tex(0.5F + u, 0.5F + v).color(1.0F, 1.0F, 1.0F, 1.0F).endVertex();
        tessellator.draw();
        return true;
    }

    private static void drawPanorama(Minecraft mc, ResourceLocation[] locations, int passes, int timer, float partialTicks) {
        Tessellator tessellator = Tessellator.getInstance();
        GlStateManager.matrixMode(5889);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        // gluPerspective(120, 1, 0.05, 10) as the game sets it; GLU isn't one of the calls patch code may make.
        double top = 0.05 * Math.tan(Math.toRadians(120.0 / 2));
        GL11.glFrustum(-top, top, -top, top, 0.05, 10.0);
        GlStateManager.matrixMode(5888);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.rotate(180.0F, 1.0F, 0.0F, 0.0F);
        GlStateManager.rotate(90.0F, 0.0F, 0.0F, 1.0F);
        GlStateManager.enableBlend();
        GlStateManager.disableAlpha();
        GlStateManager.disableCull();
        GlStateManager.depthMask(false);
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        int grid = 8;
        for (int pass = 0; pass < passes; pass++) {
            GlStateManager.pushMatrix();
            float x = ((float) (pass % grid) / grid - 0.5F) / 64.0F;
            float y = ((float) (pass / grid) / grid - 0.5F) / 64.0F;
            GlStateManager.translate(x, y, 0.0F);
            GlStateManager.rotate(MathHelper.sin((timer + partialTicks) / 400.0F) * 25.0F + 20.0F, 1.0F, 0.0F, 0.0F);
            GlStateManager.rotate(-(timer + partialTicks) * 0.1F, 0.0F, 1.0F, 0.0F);
            for (int face = 0; face < 6; face++) {
                GlStateManager.pushMatrix();
                switch (face) {
                    case 1 -> GlStateManager.rotate(90.0F, 0.0F, 1.0F, 0.0F);
                    case 2 -> GlStateManager.rotate(180.0F, 0.0F, 1.0F, 0.0F);
                    case 3 -> GlStateManager.rotate(-90.0F, 0.0F, 1.0F, 0.0F);
                    case 4 -> GlStateManager.rotate(90.0F, 1.0F, 0.0F, 0.0F);
                    case 5 -> GlStateManager.rotate(-90.0F, 1.0F, 0.0F, 0.0F);
                    default -> {
                    }
                }
                mc.getTextureManager().bindTexture(locations[face]);
                int alpha = 255 / (pass + 1);
                WorldRenderer buffer = tessellator.getWorldRenderer();
                buffer.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
                buffer.pos(-1.0D, -1.0D, 1.0D).tex(0.0D, 0.0D).color(255, 255, 255, alpha).endVertex();
                buffer.pos(1.0D, -1.0D, 1.0D).tex(1.0D, 0.0D).color(255, 255, 255, alpha).endVertex();
                buffer.pos(1.0D, 1.0D, 1.0D).tex(1.0D, 1.0D).color(255, 255, 255, alpha).endVertex();
                buffer.pos(-1.0D, 1.0D, 1.0D).tex(0.0D, 1.0D).color(255, 255, 255, alpha).endVertex();
                tessellator.draw();
                GlStateManager.popMatrix();
            }
            GlStateManager.popMatrix();
            GlStateManager.colorMask(true, true, true, false);
        }
        tessellator.getWorldRenderer().setTranslation(0.0D, 0.0D, 0.0D);
        GlStateManager.colorMask(true, true, true, true);
        GlStateManager.matrixMode(5889);
        GlStateManager.popMatrix();
        GlStateManager.matrixMode(5888);
        GlStateManager.popMatrix();
        GlStateManager.depthMask(true);
        GlStateManager.enableCull();
        GlStateManager.enableDepth();
    }

    private static void blur(Minecraft mc, GuiMainMenu menu, float zLevel, ResourceLocation background, int quads) {
        mc.getTextureManager().bindTexture(background);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, 256, 256);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.colorMask(true, true, true, false);
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer buffer = tessellator.getWorldRenderer();
        buffer.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
        GlStateManager.disableAlpha();
        int spread = 3;
        for (int i = 0; i < quads; i++) {
            float alpha = 1.0F / (i + 1);
            int w = menu.width;
            int h = menu.height;
            float offset = (float) (i - spread / 2) / 256.0F;
            buffer.pos(w, h, zLevel).tex(0.0F + offset, 1.0D).color(1.0F, 1.0F, 1.0F, alpha).endVertex();
            buffer.pos(w, 0.0D, zLevel).tex(1.0F + offset, 1.0D).color(1.0F, 1.0F, 1.0F, alpha).endVertex();
            buffer.pos(0.0D, 0.0D, zLevel).tex(1.0F + offset, 0.0D).color(1.0F, 1.0F, 1.0F, alpha).endVertex();
            buffer.pos(0.0D, h, zLevel).tex(0.0F + offset, 0.0D).color(1.0F, 1.0F, 1.0F, alpha).endVertex();
        }
        tessellator.draw();
        GlStateManager.enableAlpha();
        GlStateManager.colorMask(true, true, true, true);
    }
}
