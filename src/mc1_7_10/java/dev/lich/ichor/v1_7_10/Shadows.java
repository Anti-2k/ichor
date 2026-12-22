package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.patch.ShaderWorld;
import dev.lich.ichor.patch.ShadowGrid;
import dev.lich.ichor.shaderpack.ShadowCamera;
import dev.lich.ichor.v1_7_10.pack.RandomMobs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityBeacon;
import net.minecraft.util.AxisAlignedBB;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.List;

/**
 * A shader pack's shadow map: the chunk sections, entities and block entities that can cast a shadow into view
 * ({@link ShadowCamera}), drawn as the light sees them. The sections are found in the game's grid, not among those the
 * camera sees: what casts a shadow is often behind it. The mod's chunk builder builds every section in time.
 */
final class Shadows {
    private static final ShadowGrid GRID = new ShadowGrid();
    private static final List<WorldRenderer> SECTIONS = new ArrayList<>();

    private Shadows() {
    }

    /** Draws it, between the camera's setup and the sky. */
    static void draw(Minecraft mc, double x, double y, double z, float partialTicks) {
        ShadowCamera light = ShaderWorld.beginShadows();
        if (light == null) {
            return;
        }
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            GL11.glDepthMask(true);
            GL11.glColorMask(true, true, true, true);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glShadeModel(GL11.GL_SMOOTH);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
            RenderHelper.disableStandardItemLighting();
            boolean terrain = ShaderWorld.casts("shadowTerrain");
            if (terrain) {
                find(mc, light, x, y, z);
                ShaderWorld.shadowSections(true);
                sections(mc, 0, x, y, z, partialTicks);
                ShaderWorld.shadowSections(null);
            }
            entities(mc, light, x, y, z, partialTicks);
            if (ShaderWorld.shadowTranslucent() && terrain) {
                GL11.glDisable(GL11.GL_BLEND);
                GL11.glDisable(GL11.GL_CULL_FACE);
                GL11.glDepthMask(true);
                sections(mc, 1, x, y, z, partialTicks);
            }
        } finally {
            SECTIONS.clear();
            // First, as it also puts the shadow map's viewport back.
            GL11.glPopAttrib();
            ShaderWorld.endShadows();
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    private static void find(Minecraft mc, ShadowCamera light, double x, double y, double z) {
        RenderGlobal global = mc.renderGlobal;
        WorldRenderer[] all = global.worldRenderers;
        if (all == null || all.length == 0) {
            return;
        }
        int wide = global.renderChunksWide;
        int tall = global.renderChunksTall;
        int deep = global.renderChunksDeep;
        GRID.begin(mc.theWorld, light, x, y, z, wide, tall, deep, (cx, cz) -> ShadowGrid.least(mc.theWorld.getChunkFromChunkCoords(cx, cz).heightMap));
        for (int cz = GRID.z0; cz <= GRID.z1; cz++) {
            for (int cx = GRID.x0; cx <= GRID.x1; cx++) {
                for (int cy = GRID.bottom(cx, cz); cy <= GRID.y1; cy++) {
                    WorldRenderer section = all[(Math.floorMod(cz, deep) * tall + cy) * wide + Math.floorMod(cx, wide)];
                    if (section.posX == cx << 4 && section.posZ == cz << 4 && !(section.skipRenderPass[0] && section.skipRenderPass[1])
                            && GRID.casts(cx, cy, cz)) {
                        SECTIONS.add(section);
                    }
                }
            }
        }
    }

    private static void sections(Minecraft mc, int pass, double x, double y, double z, float partialTicks) {
        mc.getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
        mc.entityRenderer.enableLightmap(partialTicks);
        for (WorldRenderer section : SECTIONS) {
            if (!section.skipRenderPass[pass]) {
                GL11.glPushMatrix();
                GL11.glTranslatef((float) (section.posXMinus - x), (float) (section.posYMinus - y), (float) (section.posZMinus - z));
                GL11.glCallList(section.glRenderList + pass);
                GL11.glPopMatrix();
            }
        }
        mc.entityRenderer.disableLightmap(partialTicks);
    }

    private static void entities(Minecraft mc, ShadowCamera light, double x, double y, double z, float partialTicks) {
        EntityLivingBase view = mc.renderViewEntity;
        TileEntityRendererDispatcher.instance.cacheActiveRenderInfo(mc.theWorld, mc.getTextureManager(), mc.fontRenderer, view, partialTicks);
        RenderManager.instance.cacheActiveRenderInfo(mc.theWorld, mc.getTextureManager(), mc.fontRenderer, view, mc.pointedEntity,
                mc.gameSettings, partialTicks);
        RenderManager.renderPosX = TileEntityRendererDispatcher.staticPlayerX = x;
        RenderManager.renderPosY = TileEntityRendererDispatcher.staticPlayerY = y;
        RenderManager.renderPosZ = TileEntityRendererDispatcher.staticPlayerZ = z;
        mc.entityRenderer.enableLightmap(partialTicks);
        RenderHelper.enableStandardItemLighting();
        boolean others = ShaderWorld.casts("shadowEntities");
        boolean player = ShaderWorld.playerCasts();
        for (Object each : mc.theWorld.loadedEntityList) {
            Entity entity = (Entity) each;
            AxisAlignedBB box = entity.boundingBox;
            if ((entity == mc.thePlayer ? player : others) && Settings.drawEntity(entity.getClass()) && entity.isInRangeToRender3d(x, y, z)
                    && (entity.ignoreFrustumCheck || light.reaches(box.minX - x, box.minY - y, box.minZ - z, box.maxX - x, box.maxY - y, box.maxZ - z))) {
                RandomMobs.begin(entity);
                ShaderIds.drawing(entity);
                try {
                    RenderManager.instance.renderEntitySimple(entity, partialTicks);
                } finally {
                    ShaderIds.drawn();
                    RandomMobs.end();
                }
            }
        }
        if (ShaderWorld.shadowBlockEntities()) {
            RenderHelper.enableStandardItemLighting();
            for (Object each : mc.renderGlobal.tileEntities) {
                TileEntity entity = (TileEntity) each;
                double minX = entity.xCoord - 1 - x;
                double minY = entity.yCoord - 1 - y;
                double minZ = entity.zCoord - 1 - z;
                // A beacon's renderer draws only its beam, which is light.
                if (!(entity instanceof TileEntityBeacon) && Settings.drawBlockEntity(entity.getClass())
                        && light.reaches(minX, minY, minZ, minX + 3, minY + 3, minZ + 3)) {
                    TileEntityRendererDispatcher.instance.renderTileEntity(entity, partialTicks);
                }
            }
        }
        RenderHelper.disableStandardItemLighting();
        mc.entityRenderer.disableLightmap(partialTicks);
    }
}
