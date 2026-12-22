package dev.lich.ichor.v1_8_9;

import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.patch.ShaderWorld;
import dev.lich.ichor.patch.ShadowGrid;
import dev.lich.ichor.shaderpack.ShadowCamera;
import dev.lich.ichor.v1_8_9.pack.RandomMobs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.ViewFrustum;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.entity.Entity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityBeacon;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumWorldBlockLayer;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A shader pack's shadow map: the chunk sections, entities and block entities that can cast a shadow into view
 * ({@link ShadowCamera}), drawn as the light sees them. The sections are found in the game's grid, not among those the
 * camera sees: what casts a shadow is often behind it. The game builds only sections the camera sees, so those the
 * light does are given to the builder threads too, after the camera's ({@link #build}).
 */
public final class Shadows {
    /** Sections given to the builder threads in a frame for the light alone. */
    private static final int BUILDS = 16;

    private static final ShadowGrid GRID = new ShadowGrid();
    private static final List<RenderChunk> SECTIONS = new ArrayList<>();
    /** The nearest sections only the light needs built, nearest first, and the squares of their distances. */
    private static final RenderChunk[] UNBUILT = new RenderChunk[BUILDS];
    private static final double[] DISTANCES = new double[BUILDS];
    private static int unbuilt;
    /** How long this frame's shadow map took, in ns, until {@link #finishTime} has it. */
    private static long took;

    private Shadows() {
    }

    /** Draws it, between the camera's setup and the sky. */
    static void draw(Minecraft mc, double x, double y, double z, float partialTicks) {
        ShadowCamera light = ShaderWorld.beginShadows();
        if (light == null) {
            return;
        }
        long started = System.nanoTime();
        try {
            GlStateManager.enableDepth();
            GlStateManager.depthFunc(GL11.GL_LEQUAL);
            GlStateManager.depthMask(true);
            GlStateManager.colorMask(true, true, true, true);
            GlStateManager.disableCull();
            GlStateManager.disableBlend();
            GlStateManager.shadeModel(GL11.GL_SMOOTH);
            GlStateManager.enableTexture2D();
            GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1F);
            boolean terrain = ShaderWorld.casts("shadowTerrain");
            if (terrain) {
                find(mc, light, x, y, z);
                ITextureObject blocks = mc.getTextureManager().getTexture(TextureMap.locationBlocksTexture);
                mc.getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
                ShaderWorld.shadowSections(false);
                GlStateManager.disableAlpha();
                sections(mc, EnumWorldBlockLayer.SOLID, x, y, z);
                GlStateManager.enableAlpha();
                ShaderWorld.shadowSections(true);
                sections(mc, EnumWorldBlockLayer.CUTOUT_MIPPED, x, y, z);
                blocks.setBlurMipmap(false, false);
                sections(mc, EnumWorldBlockLayer.CUTOUT, x, y, z);
                blocks.restoreLastBlurMipmap();
                ShaderWorld.shadowSections(null);
            }
            GlStateManager.enableAlpha();
            entities(mc, light, x, y, z, partialTicks);
            if (ShaderWorld.shadowTranslucent() && terrain) {
                GlStateManager.disableBlend();
                GlStateManager.disableCull();
                GlStateManager.depthMask(true);
                mc.getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
                sections(mc, EnumWorldBlockLayer.TRANSLUCENT, x, y, z);
            }
        } finally {
            SECTIONS.clear();
            ShaderWorld.endShadows();
            // As the game has it here.
            GlStateManager.enableAlpha();
            GlStateManager.alphaFunc(GL11.GL_GREATER, 0.5F);
            GlStateManager.shadeModel(GL11.GL_FLAT);
            GlStateManager.depthMask(true);
            GlStateManager.disableBlend();
            GlStateManager.enableCull();
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            took = System.nanoTime() - started;
        }
    }

    /**
     * When the game stops uploading and queueing sections for this frame. It allows itself a quarter of a frame from
     * the frame's start, which the shadow map alone can take: one upload a frame was left then, and a world took
     * minutes to load. So the shadow map's time isn't counted.
     */
    public static long finishTime(long finish) {
        long later = finish + took;
        took = 0;
        return later;
    }

    /**
     * Gives the sections found for the light to the builder threads, once the game has queued the camera's. Not through
     * the game's own set of sections to build: it builds those near the camera that are in it at once in the frame,
     * again in every frame until their turn comes. What no thread has begun by the next frame the game takes back and
     * marks as unbuilt, as it does with the camera's, so it is found again.
     */
    public static void build(RenderGlobal global) {
        if (global.chunksToUpdate.isEmpty()) {
            for (int i = 0; i < unbuilt; i++) {
                RenderChunk section = UNBUILT[i];
                if (section.isNeedsUpdate()) {
                    if (!global.renderDispatcher.updateChunkLater(section)) {
                        break;
                    }
                    section.setNeedsUpdate(false);
                }
            }
        }
        forget();
    }

    /** The sections found are no longer the grid's, or given to the threads. */
    public static void forget() {
        Arrays.fill(UNBUILT, 0, unbuilt, null);
        unbuilt = 0;
    }

    private static void unbuilt(RenderChunk section, double distance) {
        if (unbuilt == BUILDS && distance >= DISTANCES[BUILDS - 1]) {
            return;
        }
        int at = unbuilt == BUILDS ? BUILDS - 1 : unbuilt++;
        for (; at > 0 && DISTANCES[at - 1] > distance; at--) {
            UNBUILT[at] = UNBUILT[at - 1];
            DISTANCES[at] = DISTANCES[at - 1];
        }
        UNBUILT[at] = section;
        DISTANCES[at] = distance;
    }

    private static void find(Minecraft mc, ShadowCamera light, double x, double y, double z) {
        RenderGlobal global = mc.renderGlobal;
        ViewFrustum frustum = global.viewFrustum;
        if (frustum == null || frustum.renderChunks == null) {
            return;
        }
        int wide = frustum.countChunksX;
        int tall = frustum.countChunksY;
        int deep = frustum.countChunksZ;
        forget();
        GRID.begin(mc.theWorld, light, x, y, z, wide, tall, deep, (cx, cz) -> ShadowGrid.least(mc.theWorld.getChunkFromChunkCoords(cx, cz).getHeightMap()));
        // What the camera sees is found section by section as they are built, so these would hold it up: only once
        // none of its waits, and few at a time, the nearest.
        boolean idle = global.chunksToUpdate.isEmpty();
        for (int cz = GRID.z0; cz <= GRID.z1; cz++) {
            for (int cx = GRID.x0; cx <= GRID.x1; cx++) {
                for (int cy = GRID.bottom(cx, cz); cy <= GRID.y1; cy++) {
                    RenderChunk section = frustum.renderChunks[(Math.floorMod(cz, deep) * tall + cy) * wide + Math.floorMod(cx, wide)];
                    BlockPos position = section.getPosition();
                    if (position.getX() == cx << 4 && position.getZ() == cz << 4 && GRID.casts(cx, cy, cz)) {
                        if (idle && section.isNeedsUpdate() && !mc.theWorld.getChunkFromChunkCoords(cx, cz).isEmpty()) {
                            unbuilt(section, position.distanceSqToCenter(x, y, z));
                        }
                        SECTIONS.add(section);
                    }
                }
            }
        }
    }

    private static void sections(Minecraft mc, EnumWorldBlockLayer layer, double x, double y, double z) {
        RenderGlobal global = mc.renderGlobal;
        global.renderContainer.initialize(x, y, z);
        for (RenderChunk section : SECTIONS) {
            if (!section.getCompiledChunk().isLayerEmpty(layer)) {
                global.renderContainer.addRenderChunk(section, layer);
            }
        }
        RenderHelper.disableStandardItemLighting();
        global.renderBlockLayer(layer);
    }

    private static void entities(Minecraft mc, ShadowCamera light, double x, double y, double z, float partialTicks) {
        Entity view = mc.getRenderViewEntity();
        RenderManager manager = mc.getRenderManager();
        TileEntityRendererDispatcher.instance.cacheActiveRenderInfo(mc.theWorld, mc.getTextureManager(), mc.fontRendererObj, view, partialTicks);
        manager.cacheActiveRenderInfo(mc.theWorld, mc.fontRendererObj, view, mc.pointedEntity, mc.gameSettings, partialTicks);
        TileEntityRendererDispatcher.staticPlayerX = x;
        TileEntityRendererDispatcher.staticPlayerY = y;
        TileEntityRendererDispatcher.staticPlayerZ = z;
        manager.setRenderPosition(x, y, z);
        mc.entityRenderer.enableLightmap();
        RenderHelper.enableStandardItemLighting();
        boolean others = ShaderWorld.casts("shadowEntities");
        boolean player = ShaderWorld.playerCasts() && !mc.thePlayer.isSpectator();
        for (Entity entity : mc.theWorld.loadedEntityList) {
            AxisAlignedBB box = entity.getEntityBoundingBox();
            if ((entity == mc.thePlayer ? player : others) && Settings.drawEntity(entity.getClass()) && entity.isInRangeToRender3d(x, y, z)
                    && (entity.ignoreFrustumCheck || light.reaches(box.minX - x, box.minY - y, box.minZ - z, box.maxX - x, box.maxY - y, box.maxZ - z))) {
                RandomMobs.begin(entity);
                ShaderIds.drawing(entity);
                try {
                    manager.renderEntitySimple(entity, partialTicks);
                } finally {
                    ShaderIds.drawn();
                    RandomMobs.end();
                }
            }
        }
        if (ShaderWorld.shadowBlockEntities()) {
            RenderHelper.enableStandardItemLighting();
            for (RenderChunk section : SECTIONS) {
                for (TileEntity entity : section.getCompiledChunk().getTileEntities()) {
                    // A beacon's renderer draws only its beam, which is light.
                    if (!(entity instanceof TileEntityBeacon) && Settings.drawBlockEntity(entity.getClass())) {
                        TileEntityRendererDispatcher.instance.renderTileEntity(entity, partialTicks, -1);
                    }
                }
            }
        }
        RenderHelper.disableStandardItemLighting();
        mc.entityRenderer.disableLightmap();
    }
}
