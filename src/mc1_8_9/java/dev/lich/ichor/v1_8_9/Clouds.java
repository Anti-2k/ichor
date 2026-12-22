package dev.lich.ichor.v1_8_9;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.patch.CloudMesh;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.entity.Entity;
import net.minecraft.util.Vec3;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.InputStream;

/**
 * Minecraft 1.8.9's fancy clouds from {@link CloudMesh}: the position, colour and state {@code renderCloudsFancy}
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

    /** Whether this frame's clouds were drawn before the translucent layer (the game's call after it is then skipped). */
    private static boolean drawnEarly;

    /**
     * Whether the clouds below the camera are drawn before the translucent layer: the game draws them after it, which
     * doesn't write depth, so they showed through glass and water in front of them. Not in anaglyph, which the game
     * draws in two passes of colour masks.
     */
    public static boolean early(Minecraft mc) {
        Entity camera = mc.getRenderViewEntity();
        drawnEarly = camera != null && !mc.gameSettings.anaglyph && camera.posY + camera.getEyeHeight() >= 128.0D;
        if (drawnEarly) {
            // The state the game draws them in, after the translucent layer.
            GlStateManager.shadeModel(7424);
            GlStateManager.depthMask(true);
            GlStateManager.enableCull();
            GlStateManager.disableBlend();
            GlStateManager.disableFog();
        }
        return drawnEarly;
    }

    /** After the early clouds: the state the translucent layer is drawn in, but the fog (the caller sets it). */
    public static void afterEarly() {
        GlStateManager.enableCull();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.alphaFunc(516, 0.1F);
    }

    /** After the fog: the rest of the translucent layer's state. */
    public static void translucentState(Minecraft mc) {
        GlStateManager.enableBlend();
        GlStateManager.depthMask(false);
        mc.getTextureManager().bindTexture(net.minecraft.client.renderer.texture.TextureMap.locationBlocksTexture);
        GlStateManager.shadeModel(7425);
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
    public static boolean renderFancy(RenderGlobal global, float partialTicks, int pass) {
        if (!CloudMesh.ready()) {
            return false;
        }
        Minecraft mc = Minecraft.getMinecraft();
        Entity view = mc.getRenderViewEntity();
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
        if (pass != 2) {
            float grey = (r * 30 + g * 59 + b * 11) / 100;
            float red = (r * 30 + g * 70) / 100;
            float blue = (r * 30 + b * 70) / 100;
            r = grey;
            g = red;
            b = blue;
        }

        GlStateManager.disableCull();
        global.renderEngine.bindTexture(RenderGlobal.locationCloudsPng);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.pushMatrix();
        GlStateManager.scale(12.0f, 1.0f, 12.0f);
        GlStateManager.translate((float) CloudMesh.offset(cellX, true), y, (float) CloudMesh.offset(cellZ, false));
        // The game's two passes: depth only, so only the nearest cloud face is coloured, then colour.
        for (int i = 0; i < 2; i++) {
            if (i == 0) {
                GlStateManager.colorMask(false, false, false, false);
            } else if (pass == 0) {
                GlStateManager.colorMask(false, true, true, true);
            } else if (pass == 1) {
                GlStateManager.colorMask(true, false, false, true);
            } else {
                GlStateManager.colorMask(true, true, true, true);
            }
            for (int group = CloudMesh.BOTTOM; group <= CloudMesh.SIDE_Z; group++) {
                float shade = CloudMesh.shade(group);
                GlStateManager.color(r * shade, g * shade, b * shade, 0.8f);
                CloudMesh.draw(group);
            }
        }
        GlStateManager.popMatrix();
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        GlStateManager.disableBlend();
        GlStateManager.enableCull();
        return true;
    }
}
