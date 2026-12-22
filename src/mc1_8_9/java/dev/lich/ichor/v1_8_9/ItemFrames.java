package dev.lich.ichor.v1_8_9;

import dev.lich.ichor.gl.QuadBatch;
import dev.lich.ichor.options.Options;
import dev.lich.ichor.patch.MapAtlas;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.MapItemRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Vec4b;
import net.minecraft.world.World;
import net.minecraft.world.storage.MapData;
import org.lwjgl.opengl.GL11;

import java.lang.ref.WeakReference;

/**
 * Fast Item Frames: a frame's model (which the game draws quad by quad in every frame) as a display list, and one item
 * entity for the items in all of them, where the game makes a new entity for each in every frame. With Vulkan, maps in
 * frames are drawn together after the frame's entities ({@link MapAtlas}).
 */
public final class ItemFrames {
    /** The models with a list (the frame, the frame with a map), by identity: a resource reload makes new ones. */
    private static final IBakedModel[] MODELS = new IBakedModel[2];
    private static final int[] LISTS = new int[2];
    private static int next;
    private static WeakReference<EntityItem> item = new WeakReference<>(null);

    private ItemFrames() {
    }

    /** Draws a frame's model, {@code draw} being the game's draw of it. */
    public static void model(IBakedModel model, Runnable draw) {
        if (!Options.FAST_ITEM_FRAMES.on()) {
            draw.run();
            return;
        }
        int slot = MODELS[0] == model ? 0 : MODELS[1] == model ? 1 : -1;
        if (slot < 0) {
            slot = next;
            next = 1 - next;
            if (LISTS[slot] == 0) {
                LISTS[slot] = GL11.glGenLists(1);
                if (LISTS[slot] == 0) {
                    draw.run();
                    return;
                }
            }
            MODELS[slot] = model;
            GL11.glNewList(LISTS[slot], GL11.GL_COMPILE);
            try {
                draw.run();
            } finally {
                GL11.glEndList();
            }
        }
        GL11.glCallList(LISTS[slot]);
        // As after the game's draw: its vertices have colours, which leave the current one undefined.
        GlStateManager.resetColor();
    }

    /** The entity for the item in a frame, as {@code new EntityItem} at 0, 0, 0 (the renderer sets its hoverStart). */
    public static EntityItem item(World world, ItemStack stack) {
        EntityItem entity = Options.FAST_ITEM_FRAMES.on() ? item.get() : null;
        if (entity == null || entity.worldObj != world) {
            entity = new EntityItem(world, 0.0D, 0.0D, 0.0D, stack);
            item = new WeakReference<>(entity); // Weakly: it would keep its world loaded.
            return entity;
        }
        entity.setEntityItemStack(stack);
        return entity;
    }

    private static final ResourceLocation MAP_ICONS = new ResourceLocation("textures/map/map_icons.png");

    private static final MapAtlas.Textures TEXTURES = new MapAtlas.Textures() {
        @Override
        public int create() {
            int texture = TextureUtil.glGenTextures();
            TextureUtil.allocateTexture(texture, MapAtlas.PAGE, MapAtlas.PAGE);
            return texture;
        }

        @Override
        public void upload(int texture, int[] colors, int x, int y) {
            GlStateManager.bindTexture(texture);
            TextureUtil.uploadTextureMipmap(new int[][]{colors}, MapAtlas.MAP, MapAtlas.MAP, x, y, false, false);
        }
    };

    /**
     * The map in a frame {@code renderEntities} is drawing: kept for {@link #drawMaps}. False: the game draws it.
     */
    public static boolean map(MapItemRenderer renderer, MapData data) {
        if (!Options.FAST_ITEM_FRAMES.on() || !Entities.drawing() || !QuadBatch.available()) {
            return false;
        }
        MapItemRenderer.Instance map = renderer.getMapRendererInstance(data);
        MapAtlas.map(((MapAtlas.Holder) (Object) map).ichor$map(), map.mapTextureData, TEXTURES);
        int shown = 0;
        for (Object value : data.mapDecorations.values()) {
            Vec4b icon = (Vec4b) value;
            if (icon.func_176110_a() == 1) { // The only kind shown in a frame: the frame's own.
                MapAtlas.icon(icon.func_176110_a(), icon.func_176112_b(), icon.func_176113_c(), icon.func_176111_d(), shown++ * -0.001F);
            }
        }
        return true;
    }

    /** After the frame's entities: the maps kept, with the state the game draws each with, then their markers. */
    public static void drawMaps() {
        if (!MapAtlas.pending()) {
            return;
        }
        GlStateManager.disableLighting();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(1, 771, 0, 1);
        GlStateManager.disableAlpha();
        MapAtlas.drawMaps(GlStateManager::bindTexture);
        GlStateManager.enableAlpha();
        GlStateManager.disableBlend();
        if (MapAtlas.hasIcons()) {
            Minecraft.getMinecraft().getTextureManager().bindTexture(MAP_ICONS);
        }
        MapAtlas.drawIcons();
        GlStateManager.enableLighting();
    }
}
