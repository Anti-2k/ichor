package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.patch.CloudMesh;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.Vec3;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.opengl.GL11;

import java.io.IOException;
import java.io.InputStream;

/**
 * Minecraft 1.7.10's fancy clouds from {@link CloudMesh}: the position, colour and state {@code renderCloudsFancy}
 * computes, then the cached mesh instead of the Tessellator.
 */
public final class Clouds {
    private static final Logger LOG = LogManager.getLogger("Ichor");

    private Clouds() {
    }

    static void reload(IResourceManager resources) {
        try (InputStream in = resources.getResource(RenderGlobal.locationCloudsPng).getInputStream()) {
            CloudMesh.readTexture(in);
        } catch (IOException | RuntimeException e) {
            LOG.warn("Ichor couldn't read the cloud texture (" + e + "); the game draws its own clouds");
        }
    }

    /** Whether this frame's clouds were drawn before the water pass (the game's call after it is then skipped). */
    private static boolean drawnEarly;

    /**
     * Whether the clouds below the camera are drawn before the water pass (glass, water, ice): the game draws them after
     * it, which writes no depth, so they showed through glass and water in front of them. Not in anaglyph.
     */
    public static boolean early(Minecraft mc) {
        EntityLivingBase camera = mc.renderViewEntity;
        drawnEarly = camera != null && !mc.gameSettings.anaglyph && camera.posY >= 128.0D;
        if (drawnEarly) {
            // The state the game draws them in, after the water pass.
            GL11.glDepthMask(true);
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_FOG);
        }
        return drawnEarly;
    }

    /** After the early clouds: the state the water pass is drawn in, but the fog (the caller sets it). */
    public static void afterEarly() {
        GL11.glEnable(GL11.GL_CULL_FACE);
        OpenGlHelper.glBlendFunc(770, 771, 1, 0);
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
    }

    /** After the fog: the rest of the water pass' state. */
    public static void translucentState(Minecraft mc) {
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glDepthMask(false);
        mc.getTextureManager().bindTexture(net.minecraft.client.renderer.texture.TextureMap.locationBlocksTexture);
    }

    /** Whether the game's own call draws the clouds (not when they were drawn early this frame). */
    public static boolean late() {
        if (drawnEarly) {
            drawnEarly = false;
            return false;
        }
        return true;
    }

    /** Draws the fancy clouds; {@code false} if the mesh can't be drawn and the game should draw them. */
    public static boolean renderFancy(RenderGlobal global, float partialTicks) {
        if (!CloudMesh.ready()) {
            return false;
        }
        Minecraft mc = Minecraft.getMinecraft();
        EntityLivingBase view = mc.renderViewEntity;
        double ticks = global.cloudTickCounter + partialTicks;
        double cellX = (view.prevPosX + (view.posX - view.prevPosX) * partialTicks + ticks * 0.03f) / 12.0;
        double cellZ = (view.prevPosZ + (view.posZ - view.prevPosZ) * partialTicks) / 12.0 + 0.33f;
        cellX -= Math.floor(cellX / 2048) * 2048;
        cellZ -= Math.floor(cellZ / 2048) * 2048;
        float cameraY = (float) (view.lastTickPosY + (view.posY - view.lastTickPosY) * partialTicks);
        float y = global.theWorld.provider.getCloudHeight() + Options.CLOUD_HEIGHT.get() - cameraY + 0.33f;
        CloudMesh.prepare(cellX, cellZ, 32 * Options.CLOUD_DISTANCE.get() / 100);

        Vec3 colour = global.theWorld.getCloudColour(partialTicks);
        float r = (float) colour.xCoord;
        float g = (float) colour.yCoord;
        float b = (float) colour.zCoord;
        boolean anaglyph = mc.gameSettings.anaglyph;
        if (anaglyph) {
            float grey = (r * 30 + g * 59 + b * 11) / 100;
            float red = (r * 30 + g * 70) / 100;
            float blue = (r * 30 + b * 70) / 100;
            r = grey;
            g = red;
            b = blue;
        }

        GL11.glDisable(GL11.GL_CULL_FACE);
        global.renderEngine.bindTexture(RenderGlobal.locationCloudsPng);
        GL11.glEnable(GL11.GL_BLEND);
        OpenGlHelper.glBlendFunc(770, 771, 1, 0);
        GL11.glPushMatrix();
        GL11.glScalef(12.0f, 1.0f, 12.0f);
        GL11.glTranslatef((float) CloudMesh.offset(cellX, true), y, (float) CloudMesh.offset(cellZ, false));
        // The game's two passes: depth only, so only the nearest cloud face is coloured, then colour.
        for (int i = 0; i < 2; i++) {
            if (i == 0) {
                GL11.glColorMask(false, false, false, false);
            } else if (!anaglyph) {
                GL11.glColorMask(true, true, true, true);
            } else if (EntityRenderer.anaglyphField == 0) {
                GL11.glColorMask(false, true, true, true);
            } else {
                GL11.glColorMask(true, false, false, true);
            }
            for (int group = CloudMesh.BOTTOM; group <= CloudMesh.SIDE_Z; group++) {
                float shade = CloudMesh.shade(group);
                GL11.glColor4f(r * shade, g * shade, b * shade, 0.8f);
                CloudMesh.draw(group);
            }
        }
        GL11.glPopMatrix();
        GL11.glColor4f(1.0f, 1.0f, 1.0f, 1.0f);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_CULL_FACE);
        return true;
    }
}
