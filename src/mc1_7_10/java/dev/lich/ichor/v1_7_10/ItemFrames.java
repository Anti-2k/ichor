package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.gl.QuadBatch;
import dev.lich.ichor.options.Options;
import dev.lich.ichor.patch.MapAtlas;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.MapItemRenderer;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityItemFrame;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraft.world.storage.MapData;
import org.lwjgl.opengl.GL11;

import java.lang.ref.WeakReference;

/**
 * Fast Item Frames: a frame's box (its background and four bars, five blocks drawn as items by the game, thirty faces
 * one by one in every frame) as a display list, and one item entity for the items in all of them, where the game makes
 * a new entity for each in every frame, with a random UUID. With Vulkan, maps in frames are drawn together after the
 * frame's entities ({@link MapAtlas}).
 */
public final class ItemFrames {
    /** A box's list and the sprites it was made with: a resource reload makes new ones. */
    private static final class Box {
        IIcon background;
        IIcon wood;
        int list;
    }

    private static final Box FRAME = new Box();
    private static final Box MAP = new Box();
    private static WeakReference<EntityItem> item = new WeakReference<>(null);

    private ItemFrames() {
    }

    /** Draws the box of a frame, the large one of a frame with a map or the small one; false: the game does. */
    public static boolean box(EntityItemFrame frame, RenderBlocks blocks, IIcon background, boolean map) {
        if (!Options.FAST_ITEM_FRAMES.on() || background == null) {
            return false;
        }
        Box box = map ? MAP : FRAME;
        IIcon wood = Blocks.planks.getIcon(1, 2);
        if (box.list == 0 || box.background != background || box.wood != wood) {
            if (box.list == 0) {
                box.list = GL11.glGenLists(1);
                if (box.list == 0) {
                    return false;
                }
            }
            box.background = background;
            box.wood = wood;
            GL11.glNewList(box.list, GL11.GL_COMPILE);
            build(blocks, background, wood, map ? 1.0F : 0.75F, map ? 0.0625F : 0.0625F * 0.5F);
            GL11.glEndList();
        }
        GL11.glPushMatrix();
        GL11.glRotatef(frame.rotationYaw, 0.0F, 1.0F, 0.0F);
        // As renderBlockAsItem turns a full block.
        GL11.glRotatef(90.0F, 0.0F, 1.0F, 0.0F);
        GL11.glTranslatef(-0.5F, -0.5F, -0.5F);
        RenderManager.instance.renderEngine.bindTexture(TextureMap.locationBlocksTexture);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glCallList(box.list);
        GL11.glPopMatrix();
        return true;
    }

    /** {@code RenderItemFrame}'s five boxes, {@code size} across, the background {@code depth} thick. */
    private static void build(RenderBlocks blocks, IIcon background, IIcon wood, float size, float depth) {
        float bar = 0.0625F;
        float half = size / 2.0F;
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        blocks.overrideBlockBounds(0.0D, 0.5F - half + 0.0625F, 0.5F - half + 0.0625F, depth, 0.5F + half - 0.0625F, 0.5F + half - 0.0625F);
        faces(blocks, tessellator, background);
        blocks.overrideBlockBounds(0.0D, 0.5F - half, 0.5F - half, bar + 1.0E-4F, bar + 0.5F - half, 0.5F + half);
        faces(blocks, tessellator, wood);
        blocks.overrideBlockBounds(0.0D, 0.5F + half - bar, 0.5F - half, bar + 1.0E-4F, 0.5F + half, 0.5F + half);
        faces(blocks, tessellator, wood);
        blocks.overrideBlockBounds(0.0D, 0.5F - half, 0.5F - half, bar, 0.5F + half, bar + 0.5F - half);
        faces(blocks, tessellator, wood);
        blocks.overrideBlockBounds(0.0D, 0.5F - half, 0.5F + half - bar, bar, 0.5F + half, 0.5F + half);
        faces(blocks, tessellator, wood);
        blocks.unlockBlockBounds();
        tessellator.draw();
    }

    private static void faces(RenderBlocks blocks, Tessellator tessellator, IIcon icon) {
        Block planks = Blocks.planks;
        tessellator.setNormal(0.0F, -1.0F, 0.0F);
        blocks.renderFaceYNeg(planks, 0.0D, 0.0D, 0.0D, icon);
        tessellator.setNormal(0.0F, 1.0F, 0.0F);
        blocks.renderFaceYPos(planks, 0.0D, 0.0D, 0.0D, icon);
        tessellator.setNormal(0.0F, 0.0F, -1.0F);
        blocks.renderFaceZNeg(planks, 0.0D, 0.0D, 0.0D, icon);
        tessellator.setNormal(0.0F, 0.0F, 1.0F);
        blocks.renderFaceZPos(planks, 0.0D, 0.0D, 0.0D, icon);
        tessellator.setNormal(-1.0F, 0.0F, 0.0F);
        blocks.renderFaceXNeg(planks, 0.0D, 0.0D, 0.0D, icon);
        tessellator.setNormal(1.0F, 0.0F, 0.0F);
        blocks.renderFaceXPos(planks, 0.0D, 0.0D, 0.0D, icon);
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
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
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
        MapItemRenderer.Instance map = renderer.func_148248_b(data);
        MapAtlas.map(((MapAtlas.Holder) (Object) map).ichor$map(), map.field_148241_e, TEXTURES);
        int shown = 0;
        for (Object value : data.playersVisibleOnMap.values()) {
            MapData.MapCoord icon = (MapData.MapCoord) value;
            if (icon.iconSize == 1) { // The only kind shown in a frame: the frame's own.
                MapAtlas.icon(icon.iconSize, icon.centerX, icon.centerZ, icon.iconRotation, shown++ * 0.001F);
            }
        }
        return true;
    }

    /** After the frame's entities: the maps kept, with the state the game draws each with, then their markers. */
    public static void drawMaps() {
        if (!MapAtlas.pending()) {
            return;
        }
        GL11.glEnable(GL11.GL_BLEND);
        OpenGlHelper.glBlendFunc(1, 771, 0, 1);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        MapAtlas.drawMaps(texture -> GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture));
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_BLEND);
        if (MapAtlas.hasIcons()) {
            Minecraft.getMinecraft().getTextureManager().bindTexture(MAP_ICONS);
        }
        MapAtlas.drawIcons();
    }
}
