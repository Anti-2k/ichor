package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.v1_7_10.pack.Colors;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.init.Blocks;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

/**
 * Better Grass on 1.7.10: grass, mycelium and podzol take their top texture on the sides (snow on snowy ones), where
 * {@code RenderBlocks}' standard block renderers ask for a side's icon ({@code RenderBlocksMixin}). Fast does every side,
 * Fancy those whose block one down beside it is of the same kind, so the top seems to run on down the slope.
 *
 * <p>The game draws grass's sides untinted and lays the tinted overlay over them only with Graphics Fancy, so a side
 * that becomes grass's top is tinted here, in the renderer's colours for the face it's about to draw: the four corner
 * colours with smooth lighting, the Tessellator's colour without.
 */
public final class BetterGrass {
    /** The side tinted last in the block being drawn: smooth lighting asks twice for the +Z side's icon. */
    public interface Mark {
        int ichor$tinted();

        void ichor$tinted(int side);
    }

    private BetterGrass() {
    }

    /** At the start of a standard block renderer: no side tinted yet. */
    public static void start(RenderBlocks renderer) {
        ((Mark) renderer).ichor$tinted(-1);
    }

    /** The icon {@code side} of the block at x, y, z is drawn with, the game's being {@code icon}; tints it if it's grass's top. */
    public static IIcon side(RenderBlocks renderer, IIcon icon, Block block, IBlockAccess world, int x, int y, int z, int side) {
        if (renderer.hasOverrideBlockTexture()) {
            return icon;
        }
        IIcon chosen = icon(icon, block, world, x, y, z, side);
        if (tinted(block, icon, chosen)) {
            tint(renderer, block, world, x, y, z, side);
        }
        return chosen;
    }

    /** The icon {@code side} of the block at x, y, z is drawn with, the game's being {@code icon}. */
    public static IIcon icon(IIcon icon, Block block, IBlockAccess world, int x, int y, int z, int side) {
        if (side < 2) {
            return icon;
        }
        Options.Level level = Options.BETTER_GRASS.get();
        if (level == Options.Level.OFF || block != Blocks.grass && block != Blocks.mycelium && block != Blocks.dirt) {
            return icon;
        }
        int meta = world.getBlockMetadata(x, y, z);
        if (block == Blocks.dirt && meta != 2) {
            return icon;
        }
        int dx = side == 4 ? -1 : side == 5 ? 1 : 0;
        int dz = side == 2 ? -1 : side == 3 ? 1 : 0;
        boolean fancy = level == Options.Level.FANCY;
        if (icon == block.getIcon(side, meta)) {
            // The plain side (not snowy, nor podzol's dirt under dirt).
            if (fancy && !sameKind(block, world, x + dx, y - 1, z + dz)) {
                return icon;
            }
            return block.getIcon(1, meta);
        }
        if (snow(world.getBlock(x, y + 1, z).getMaterial())) {
            if (fancy && world.getBlock(x + dx, y, z + dz) != Blocks.snow_layer) {
                return icon;
            }
            return Blocks.snow.getIcon(1, 0);
        }
        return icon;
    }

    /**
     * Whether a side that {@link #icon} gave {@code chosen} in place of {@code icon} is to be tinted with the grass
     * colour: grass's top on grass's side.
     */
    public static boolean tinted(Block block, IIcon icon, IIcon chosen) {
        return block == Blocks.grass && chosen != icon && chosen == block.getIcon(1, 0);
    }

    private static boolean snow(Material material) {
        return material == Material.snow || material == Material.craftedSnow;
    }

    private static boolean sameKind(Block block, IBlockAccess world, int x, int y, int z) {
        Block other = world.getBlock(x, y, z);
        return other == block && (block != Blocks.dirt || world.getBlockMetadata(x, y, z) == 2);
    }

    /** Tints the face {@code side} with the grass colour, as the game does its top. */
    private static void tint(RenderBlocks renderer, Block block, IBlockAccess world, int x, int y, int z, int side) {
        Mark mark = (Mark) renderer;
        if (mark.ichor$tinted() == side) {
            return;
        }
        mark.ichor$tinted(side);
        int color = Colors.block(block, world, x, y, z);
        float r = (color >> 16 & 0xFF) / 255.0f;
        float g = (color >> 8 & 0xFF) / 255.0f;
        float b = (color & 0xFF) / 255.0f;
        if (EntityRenderer.anaglyphEnable) {
            float gray = (r * 30.0f + g * 59.0f + b * 11.0f) / 100.0f;
            float green = (r * 30.0f + g * 70.0f) / 100.0f;
            float blue = (r * 30.0f + b * 70.0f) / 100.0f;
            r = gray;
            g = green;
            b = blue;
        }
        if (renderer.enableAO) {
            renderer.colorRedTopLeft *= r;
            renderer.colorRedBottomLeft *= r;
            renderer.colorRedBottomRight *= r;
            renderer.colorRedTopRight *= r;
            renderer.colorGreenTopLeft *= g;
            renderer.colorGreenBottomLeft *= g;
            renderer.colorGreenBottomRight *= g;
            renderer.colorGreenTopRight *= g;
            renderer.colorBlueTopLeft *= b;
            renderer.colorBlueBottomLeft *= b;
            renderer.colorBlueBottomRight *= b;
            renderer.colorBlueTopRight *= b;
        } else {
            // The game shades the sides facing Z by 0.8 and those facing X by 0.6.
            float shade = side < 4 ? 0.8f : 0.6f;
            Tessellator.instance.setColorOpaque_F(shade * r, shade * g, shade * b);
        }
    }
}
