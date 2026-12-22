package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.patch.ChestModels;
import dev.lich.ichor.v1_7_10.chunk.ChunkBuilder;
import dev.lich.ichor.v1_7_10.chunk.SectionCopy;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.data.AnimationMetadataSection;
import net.minecraft.client.renderer.tileentity.TileEntityChestRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityEnderChestRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityEnderChest;
import net.minecraft.util.ResourceLocation;

import java.awt.image.BufferedImage;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Fast Chests: closed chests and ender chests baked into their chunk section's mesh by the builder threads
 * ({@link ChunkBuilder}), with their textures as sprites of the block atlas ({@link ChestModels} has the geometry), and
 * left out of the section's block entities, so the game's renderer doesn't draw them. A chest that opens is built
 * again without (its block event marks the section), and the renderer draws it until its lid has shut; then it asks for
 * the section once more ({@link #drawn}). Only the game's own chests drawn by the game's own renderers, and not with
 * the game's chunk building (Chunk Builder Threads 0).
 */
public final class BakedChests {
    /** The chest textures, as named in the atlas: textures/entity/chest/<name>.png. */
    private static final String[] NAMES = {"normal", "normal_double", "trapped", "trapped_double", "christmas",
            "christmas_double", "ender"};
    private static final String PREFIX = "entity/chest/";
    private static volatile Sprite[] icons;
    /** Whether the game's renderers draw its chests and ender chests (a mod may have put its own in their place). */
    private static volatile boolean chests;
    private static volatile boolean enderChests;
    private static final boolean CHRISTMAS = ChestModels.christmas();
    /** Chests drawn by the renderer whose section was asked to bake them. Render thread. */
    private static final Set<TileEntity> REQUESTED = Collections.newSetFromMap(new WeakHashMap<>());

    private BakedChests() {
    }

    /** The block atlas is loading: the chest textures go in it (whatever the setting, so it changes without a reload). */
    public static void register(Map<String, TextureAtlasSprite> sprites) {
        Sprite[] made = new Sprite[NAMES.length];
        for (int i = 0; i < NAMES.length; i++) {
            TextureAtlasSprite sprite = sprites.get(PREFIX + NAMES[i]);
            if (!(sprite instanceof Sprite)) {
                sprite = new Sprite(PREFIX + NAMES[i]);
                sprites.put(PREFIX + NAMES[i], sprite);
            }
            made[i] = (Sprite) sprite;
        }
        icons = made;
    }

    /** {@code completeResourceLocation} for the chest sprites: their own files, not textures/blocks; null for others. */
    public static ResourceLocation location(ResourceLocation name, int mipmap) {
        String path = name.getResourcePath();
        if (!path.startsWith(PREFIX)) {
            return null;
        }
        return new ResourceLocation(name.getResourceDomain(), "textures/" + path + (mipmap == 0 ? ".png" : "." + mipmap + ".png"));
    }

    /** Each frame, render thread: whether the chests' renderers are the game's (looked up where only it looks). */
    public static void frame() {
        TileEntityRendererDispatcher dispatcher = TileEntityRendererDispatcher.instance;
        TileEntitySpecialRenderer chest = dispatcher.getSpecialRendererByClass(TileEntityChest.class);
        TileEntitySpecialRenderer ender = dispatcher.getSpecialRendererByClass(TileEntityEnderChest.class);
        chests = chest != null && chest.getClass() == TileEntityChestRenderer.class;
        enderChests = ender != null && ender.getClass() == TileEntityEnderChestRenderer.class;
    }

    private static boolean on() {
        return icons != null && Options.FAST_CHESTS.on() && ChunkBuilder.threaded();
    }

    /**
     * On a builder thread, for a block with a block entity: 0 when the game's renderer is to draw it; 1 when it's a
     * closed chest, whose quads are now in the Tessellator; 2 when it's the second half of a large chest, which the
     * renderer draws nothing for (the first half draws both). Either of the last two leaves the block entity out of the
     * section's.
     */
    public static int bake(SectionCopy world, Tessellator tessellator, Block block, int x, int y, int z) {
        Sprite[] sprites = icons;
        if (sprites == null || !Options.FAST_CHESTS.on()) {
            return 0;
        }
        boolean ender = block == Blocks.ender_chest;
        if (ender ? !enderChests : (block != Blocks.chest && block != Blocks.trapped_chest) || !chests) {
            return 0;
        }
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile == null || tile.getClass() != (ender ? TileEntityEnderChest.class : TileEntityChest.class)) {
            return 0;
        }
        int meta = world.getBlockMetadata(x, y, z);
        if (meta < 2 || meta > 5) {
            // The renderer works out a placed chest's facing first.
            return 0;
        }
        if (ender) {
            if (!closed(tile)) {
                return 0;
            }
            emit(tessellator, sprites[6], world.getLightBrightnessForSkyBlocks(x, y, z, 0), x, y, z, meta, false, false);
            return 1;
        }
        // TileEntityChest.checkForAdjacentChests: the same kind of chest next to it makes a large one, drawn from the
        // half at the lower x or z.
        if (world.getBlock(x - 1, y, z) == block || world.getBlock(x, y, z - 1) == block) {
            return 2;
        }
        if (!closed(tile)) {
            return 0;
        }
        boolean alongX = world.getBlock(x + 1, y, z) == block;
        boolean large = alongX || world.getBlock(x, y, z + 1) == block;
        int kind = CHRISTMAS ? 4 : block == Blocks.trapped_chest ? 2 : 0;
        emit(tessellator, sprites[kind + (large ? 1 : 0)], world.getLightBrightnessForSkyBlocks(x, y, z, 0), x, y, z, meta, large, alongX);
        return 1;
    }

    /** Whether a chest's lid is shut and stays so: the renderer would draw it closed. */
    private static boolean closed(TileEntity tile) {
        if (tile instanceof TileEntityChest chest) {
            return chest.lidAngle == 0 && chest.prevLidAngle == 0 && chest.numPlayersUsing == 0;
        }
        TileEntityEnderChest chest = (TileEntityEnderChest) tile;
        return chest.field_145972_a == 0 && chest.field_145975_i == 0 && chest.field_145973_j == 0;
    }

    private static void emit(Tessellator tessellator, Sprite icon, int light, int x, int y, int z, int meta, boolean large, boolean alongX) {
        tessellator.setBrightness(light);
        float u0 = icon.getMinU();
        float du = (icon.getMaxU() - u0) * icon.widthShare;
        float v0 = icon.getMinV();
        float dv = (icon.getMaxV() - v0) * icon.heightShare;
        ChestModels.chest((px, py, pz, u, v, shade) -> {
            tessellator.setColorOpaque_F(shade, shade, shade);
            tessellator.addVertexWithUV(px, py, pz, u0 + du * u, v0 + dv * v);
        }, x, y, z, meta, large, alongX);
    }

    /** A chest's block event (render thread): one opened or closed is built again, without it while it moves. */
    public static void event(TileEntity tile, int id) {
        if (id == 1 && on() && tile.getWorldObj() != null) {
            REQUESTED.remove(tile);
            tile.getWorldObj().markBlockRangeForRenderUpdate(tile.xCoord, tile.yCoord, tile.zCoord, tile.xCoord, tile.yCoord, tile.zCoord);
        }
    }

    /**
     * The game's renderer draws a block entity (render thread): a chest it draws though it could be baked (its lid has
     * shut, or its section was built before its block entity came) has its section built again, once.
     */
    public static void drawn(TileEntity tile) {
        boolean ender = tile instanceof TileEntityEnderChest;
        if (!(ender || tile instanceof TileEntityChest) || !on() || tile.getWorldObj() == null
                || tile.getClass() != (ender ? TileEntityEnderChest.class : TileEntityChest.class) || !(ender ? enderChests : chests)) {
            return;
        }
        int meta = tile.getBlockMetadata();
        if (meta < 2 || meta > 5 || !closed(tile) || !REQUESTED.add(tile)) {
            return;
        }
        tile.getWorldObj().markBlockRangeForRenderUpdate(tile.xCoord, tile.yCoord, tile.zCoord, tile.xCoord, tile.yCoord, tile.zCoord);
    }

    /**
     * A chest texture as a sprite of the block atlas. The atlas takes only square images (or animations): one that
     * isn't (the large chest's is twice as wide as high) is padded to a square with clear pixels, and the quads use
     * the part the texture fills.
     */
    static final class Sprite extends TextureAtlasSprite {
        /** The share of the sprite's width and height the texture fills. */
        volatile float widthShare = 1;
        volatile float heightShare = 1;

        Sprite(String name) {
            super(name);
        }

        @Override
        public void loadSprite(BufferedImage[] images, AnimationMetadataSection animation, boolean anisotropic) {
        BufferedImage image = images.length > 0 ? images[0] : null;
        widthShare = 1;
        heightShare = 1;
        if (animation == null && image != null && image.getWidth() != image.getHeight()) {
            int width = image.getWidth();
            int height = image.getHeight();
            int side = Math.max(width, height);
            BufferedImage square = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
            square.setRGB(0, 0, width, height, image.getRGB(0, 0, width, height, null, 0, width), 0, width);
            images[0] = square;
            // A pack's own mip levels would have the old shape; the atlas makes them from the square.
            for (int i = 1; i < images.length; i++) {
                images[i] = null;
            }
            widthShare = width / (float) side;
            heightShare = height / (float) side;
        }
            super.loadSprite(images, animation, anisotropic);
        }
    }
}
