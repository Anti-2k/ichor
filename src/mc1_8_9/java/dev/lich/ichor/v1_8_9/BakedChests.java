package dev.lich.ichor.v1_8_9;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.patch.ChestModels;
import dev.lich.ichor.v1_8_9.pack.Cem;
import dev.lich.ichor.v1_8_9.pack.Emissive;
import dev.lich.ichor.v1_8_9.pack.RandomMobs;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.data.AnimationMetadataSection;
import net.minecraft.client.renderer.tileentity.TileEntityChestRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityEnderChestRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityEnderChest;
import net.minecraft.util.BlockPos;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.IBlockAccess;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Fast Chests: closed chests and ender chests baked into their chunk section's mesh as it's built
 * ({@code RenderChunk.rebuildChunk}), with their textures as sprites of the block atlas ({@link ChestModels} has the
 * geometry), and left out of the section's block entities, so the game's renderer doesn't draw them. A chest that
 * opens is built again without (its block event marks the section), and the renderer draws it until its lid has shut;
 * then it asks for the section once more ({@link #drawn}). Only the game's own chests drawn by the game's own
 * renderers, and not where a resource pack gives them random textures, emissive ones or its own model.
 */
public final class BakedChests {
    private static final String[] NAMES = {"normal", "normal_double", "trapped", "trapped_double", "christmas",
            "christmas_double", "ender"};
    private static volatile Sprite[] sprites;
    private static volatile boolean chests;
    private static volatile boolean enderChests;
    private static final boolean CHRISTMAS = ChestModels.christmas();
    private static final Set<TileEntity> REQUESTED = Collections.newSetFromMap(new WeakHashMap<>());
    /** The chest a builder thread left out of its section's block entities, drawn when its block is. */
    private static final ThreadLocal<Pending> PENDING = ThreadLocal.withInitial(Pending::new);

    private static final class Pending {
        /** The region of the section being built, as its block entities are looked up. */
        IBlockAccess region;
        BlockPos pos;
        Sprite sprite;
        int light;
        int meta;
        boolean large;
        boolean alongX;
    }

    private BakedChests() {
    }

    /** The block atlas is loading: the chest textures go in it (whatever the setting, so it changes without a reload). */
    public static void register(TextureMap atlas, Map<String, TextureAtlasSprite> registered) {
        Sprite[] made = new Sprite[NAMES.length];
        for (int i = 0; i < NAMES.length; i++) {
            // registerSprite for what the mod's hooks on it do (emissive textures), then the chest's sprite in its place.
            ResourceLocation location = new ResourceLocation("entity/chest/" + NAMES[i]);
            atlas.registerSprite(location);
            made[i] = new Sprite(location.toString());
            registered.put(location.toString(), made[i]);
        }
        sprites = made;
    }

    /**
     * Each frame, render thread: whether the chests' renderers are the game's (looked up where only it looks), and no
     * resource pack changes how they look.
     */
    public static void frame() {
        TileEntityRendererDispatcher dispatcher = TileEntityRendererDispatcher.instance;
        TileEntitySpecialRenderer<?> chest = dispatcher.getSpecialRendererByClass(TileEntityChest.class);
        TileEntitySpecialRenderer<?> ender = dispatcher.getSpecialRendererByClass(TileEntityEnderChest.class);
        Sprite[] made = sprites;
        boolean emissive = false;
        if (made != null) {
            for (TextureAtlasSprite sprite : made) {
                emissive |= Emissive.sprite(sprite) != null;
            }
        }
        chests = chest != null && chest.getClass() == TileEntityChestRenderer.class && !emissive && !Cem.replaces("chest")
                && !Cem.replaces("chest_large") && !varies("normal") && !varies("normal_double") && !varies("trapped")
                && !varies("trapped_double") && !varies("christmas") && !varies("christmas_double");
        enderChests = ender != null && ender.getClass() == TileEntityEnderChestRenderer.class && !emissive
                && !Cem.replaces("ender_chest") && !varies("ender");
    }

    private static boolean varies(String name) {
        return RandomMobs.varies("textures/entity/chest/" + name + ".png");
    }

    /**
     * On a builder thread, as a block entity goes in its section's ({@code CompiledChunk.addTileEntity}): whether to
     * leave it out, as it's a closed chest whose quads its block's draw adds ({@link #render}), or the second half of
     * a large chest, which the renderer draws nothing for (the first half draws both).
     */
    public static boolean take(TileEntity tile) {
        Sprite[] made = sprites;
        IBlockAccess world = PENDING.get().region;
        if (made == null || !Options.FAST_CHESTS.on() || tile == null || world == null) {
            return false;
        }
        boolean ender = tile.getClass() == TileEntityEnderChest.class;
        if (ender ? !enderChests : tile.getClass() != TileEntityChest.class || !chests) {
            return false;
        }
        BlockPos pos = tile.getPos();
        IBlockState state = world.getBlockState(pos);
        Block block = state.getBlock();
        if (block != (ender ? Blocks.ender_chest : block == Blocks.trapped_chest ? Blocks.trapped_chest : Blocks.chest)) {
            return false;
        }
        int meta = block.getMetaFromState(state);
        if (meta < 2 || meta > 5) {
            return false;
        }
        Pending pending = PENDING.get();
        if (ender) {
            if (!closed(tile)) {
                return false;
            }
            pending.sprite = made[6];
            pending.large = false;
            pending.alongX = false;
        } else {
            // TileEntityChest.checkForAdjacentChests: the same kind of chest next to it makes a large one, drawn from
            // the half at the lower x or z.
            if (world.getBlockState(pos.west()).getBlock() == block || world.getBlockState(pos.north()).getBlock() == block) {
                return true;
            }
            if (!closed(tile)) {
                return false;
            }
            pending.alongX = world.getBlockState(pos.east()).getBlock() == block;
            pending.large = pending.alongX || world.getBlockState(pos.south()).getBlock() == block;
            int kind = CHRISTMAS ? 4 : block == Blocks.trapped_chest ? 2 : 0;
            pending.sprite = made[kind + (pending.large ? 1 : 0)];
        }
        pending.pos = pos;
        pending.meta = meta;
        pending.light = world.getCombinedLight(pos, 0);
        return true;
    }

    /** A builder thread looks up a block entity in its section's region (the one {@link #take} then reads). */
    public static void region(IBlockAccess region) {
        PENDING.get().region = region;
    }

    /** A block's draw in a section build: the chest {@link #take} left out, if it's this one. True if drawn. */
    public static boolean render(IBlockState state, BlockPos pos, WorldRenderer buffer) {
        Pending pending = PENDING.get();
        if (pending.pos == null || !pending.pos.equals(pos)) {
            return false;
        }
        pending.pos = null;
        Sprite sprite = pending.sprite;
        float u0 = sprite.getMinU();
        float du = (sprite.getMaxU() - u0) * sprite.widthShare;
        float v0 = sprite.getMinV();
        float dv = (sprite.getMaxV() - v0) * sprite.heightShare;
        int sky = pending.light >> 16 & 65535;
        int block = pending.light & 65535;
        ChestModels.chest((x, y, z, u, v, shade) -> buffer.pos(x, y, z).color(shade, shade, shade, 1.0f)
                .tex(u0 + du * u, v0 + dv * v).lightmap(sky, block).endVertex(), pos.getX(), pos.getY(), pos.getZ(), pending.meta,
                pending.large, pending.alongX);
        return true;
    }

    private static boolean closed(TileEntity tile) {
        if (tile instanceof TileEntityChest chest) {
            return chest.lidAngle == 0 && chest.prevLidAngle == 0 && chest.numPlayersUsing == 0;
        }
        TileEntityEnderChest chest = (TileEntityEnderChest) tile;
        return chest.lidAngle == 0 && chest.prevLidAngle == 0 && chest.numPlayersUsing == 0;
    }

    private static boolean on() {
        return sprites != null && Options.FAST_CHESTS.on();
    }

    /** A chest's block event (render thread): one opened or closed is built again, without it while it moves. */
    public static void event(TileEntity tile, int id) {
        if (id == 1 && on() && tile.getWorld() != null) {
            REQUESTED.remove(tile);
            tile.getWorld().markBlockRangeForRenderUpdate(tile.getPos(), tile.getPos());
        }
    }

    /**
     * The game's renderer draws a block entity (render thread; not for its breaking texture): a chest it draws though it
     * could be baked (its lid has shut, or its section was built before its block entity came) has its section built
     * again, once.
     */
    public static void drawn(TileEntity tile, int destroyStage) {
        boolean ender = tile instanceof TileEntityEnderChest;
        if (destroyStage >= 0 || !(ender || tile instanceof TileEntityChest) || !on() || tile.getWorld() == null
                || tile.getClass() != (ender ? TileEntityEnderChest.class : TileEntityChest.class) || !(ender ? enderChests : chests)) {
            return;
        }
        int meta = tile.getBlockMetadata();
        if (meta < 2 || meta > 5 || !closed(tile) || !REQUESTED.add(tile)) {
            return;
        }
        tile.getWorld().markBlockRangeForRenderUpdate(tile.getPos(), tile.getPos());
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
        public void loadSprite(BufferedImage[] images, AnimationMetadataSection animation) throws IOException {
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
            super.loadSprite(images, animation);
        }
    }
}
