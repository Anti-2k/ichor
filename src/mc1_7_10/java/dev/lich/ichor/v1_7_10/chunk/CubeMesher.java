package dev.lich.ichor.v1_7_10.chunk;

import dev.lich.ichor.v1_7_10.BetterGrass;
import dev.lich.ichor.v1_7_10.pack.Colors;
import dev.lich.ichor.pack.NaturalTextures;
import dev.lich.ichor.v1_7_10.pack.ConnectedTextures;
import dev.lich.ichor.v1_7_10.pack.Natural;
import net.minecraft.block.Block;
import net.minecraft.block.BlockGrass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.init.Blocks;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

/**
 * The mod's own mesher for full cubes (stone, dirt, ores, grass, leaves, glass, ...), used by the chunk builder in place
 * of {@code RenderBlocks.renderStandardBlock} when Chunk Mesher is Ichor.
 * <p>
 * It makes the same vertices, bit for bit, as the game's standard block renderer does for a block with full bounds:
 * the smooth-lighting path ({@code renderStandardBlockWithAmbientOcclusion}) and the flat one
 * ({@code renderStandardBlockWithColorMultiplier}) are followed step by step, with the same float arithmetic in the same
 * order and the vertices in the same order, so translucent sorting and screenshots don't change. What it saves is the
 * reading: the blocks and light come from the section's flat copy ({@link SectionCopy}), each block's mixed brightness
 * is worked out once instead of up to a dozen times, and nothing goes through {@code RenderBlocks}' fields and its
 * general code for any bounds and texture rotation. Better Grass is applied as {@code RenderBlocksMixin} does in the
 * game's renderer.
 * <p>
 * Blocks it doesn't take ({@link #handles}) are drawn by the game's renderers, as before.
 */
final class CubeMesher {
    /** Whether a block class draws with Block's own brightness lookup ({@code getMixedBrightnessForBlock}). */
    private static final ClassValue<Boolean> PLAIN = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                // SRG name of getMixedBrightnessForBlock, which is what the game runs with.
                return ChunkBuilder.fixedBounds(type)
                        && type.getMethod("func_149677_c", IBlockAccess.class, int.class, int.class, int.class).getDeclaringClass() == Block.class;
            } catch (NoSuchMethodException e) {
                return false;
            }
        }
    };

    /** Whether a block class decides which faces to draw as Block does: those towards a block that isn't an opaque cube. */
    private static final ClassValue<Boolean> PLAIN_SIDES = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                // SRG name of shouldSideBeRendered.
                return type.getMethod("func_149646_a", IBlockAccess.class, int.class, int.class, int.class, int.class).getDeclaringClass() == Block.class;
            } catch (NoSuchMethodException e) {
                return false;
            }
        }
    };

    private final SectionCopy world;
    private final Tessellator tessellator;
    /** Smooth lighting on ({@code Minecraft.isAmbientOcclusionEnabled}), as when the build started. */
    private final boolean smooth;

    // The four corners' colours and brightness of the face being drawn, as RenderBlocks keeps them.
    private float colorRedTopLeft;
    private float colorRedBottomLeft;
    private float colorRedBottomRight;
    private float colorRedTopRight;
    private float colorGreenTopLeft;
    private float colorGreenBottomLeft;
    private float colorGreenBottomRight;
    private float colorGreenTopRight;
    private float colorBlueTopLeft;
    private float colorBlueBottomLeft;
    private float colorBlueBottomRight;
    private float colorBlueTopRight;
    private int brightnessTopLeft;
    private int brightnessBottomLeft;
    private int brightnessBottomRight;
    private int brightnessTopRight;
    /** Whether the face is drawn with the corners' colours (smooth lighting) or the Tessellator's one colour. */
    private boolean enableAO;
    /** The block being drawn and where, for connected textures. */
    private Block drawing;
    private int drawX;
    private int drawY;
    private int drawZ;

    CubeMesher(SectionCopy world, Tessellator tessellator) {
        this.world = world;
        this.tessellator = tessellator;
        this.smooth = Minecraft.isAmbientOcclusionEnabled();
    }

    /**
     * Whether this mesher draws the block: a standard block (render type 0), log (31) or quartz pillar (39), which
     * are standard blocks with their textures turned, whose bounds are the whole block.
     */
    static boolean handles(Block block) {
        int type = block.getRenderType();
        return (type == 0 || type == 31 || type == 39) && PLAIN.get(block.getClass())
                && block.getBlockBoundsMinX() == 0.0 && block.getBlockBoundsMinY() == 0.0 && block.getBlockBoundsMinZ() == 0.0
                && block.getBlockBoundsMaxX() == 1.0 && block.getBlockBoundsMaxY() == 1.0 && block.getBlockBoundsMaxZ() == 1.0;
    }

    /** Whether the block decides which faces to draw as Block does: those towards a block that isn't an opaque cube. */
    static boolean plainSides(Block block) {
        return PLAIN_SIDES.get(block.getClass());
    }

    /**
     * {@code RenderBlocks.renderStandardBlock} (by way of renderBlockLog or renderBlockQuartz) for a block it
     * {@link #handles}, with its {@link BlockInfo} flags; whether it drew anything.
     */
    boolean render(Block block, int x, int y, int z, int flags) {
        boolean plain = (flags & BlockInfo.PLAIN_SIDES) != 0;
        rotation(flags, x, y, z);
        drawing = block;
        drawX = x;
        drawY = y;
        drawZ = z;
        int color = Colors.block(block, world, x, y, z);
        float r = (float) (color >> 16 & 255) / 255.0F;
        float g = (float) (color >> 8 & 255) / 255.0F;
        float b = (float) (color & 255) / 255.0F;
        if (EntityRenderer.anaglyphEnable) {
            float gray = (r * 30.0F + g * 59.0F + b * 11.0F) / 100.0F;
            float green = (r * 30.0F + g * 70.0F) / 100.0F;
            float blue = (r * 30.0F + b * 70.0F) / 100.0F;
            r = gray;
            g = green;
            b = blue;
        }
        return smooth && block.getLightValue() == 0 ? renderSmooth(block, x, y, z, r, g, b, plain) : renderFlat(block, x, y, z, r, g, b, plain);
    }

    private float ao(int x, int y, int z) {
        return world.ao(x, y, z);
    }

    private boolean grass(int x, int y, int z) {
        return world.blocksGrass(x, y, z);
    }

    /**
     * {@code block.shouldSideBeRendered(world, x, y, z, side)} for the face towards x, y, z: Block's own, for full
     * bounds, is whether the block there isn't an opaque cube, which the copy knows; other classes are asked.
     */
    private boolean side(Block block, boolean plain, int x, int y, int z, int side) {
        return plain ? !world.opaque(x, y, z) : block.shouldSideBeRendered(world, x, y, z, side);
    }

    private int mixed(int x, int y, int z) {
        return world.mixed(x, y, z);
    }

    /** {@code RenderBlocks.getAoBrightness}. */
    private static int aoBrightness(int a, int b, int c, int center) {
        if (a == 0) {
            a = center;
        }
        if (b == 0) {
            b = center;
        }
        if (c == 0) {
            c = center;
        }
        return a + b + c + center >> 2 & 16711935;
    }

    /** {@code RenderBlocks.getBlockIcon} with {@code getIconSafe}, and Better Grass's choice. */
    private IIcon icon(Block block, int x, int y, int z, int side) {
        return BetterGrass.icon(safe(block.getIcon(world, x, y, z, side)), block, world, x, y, z, side);
    }

    /** {@code RenderBlocks.getIconSafe}: the missing texture for no icon. */
    private static IIcon safe(IIcon icon) {
        if (icon == null) {
            return ((TextureMap) Minecraft.getMinecraft().getTextureManager().getTexture(TextureMap.locationBlocksTexture)).getAtlasSprite("missingno");
        }
        return icon;
    }

    /** Whether the face takes the game's grass side overlay (Graphics Fancy). */
    private static boolean overlay(IIcon icon) {
        return RenderBlocks.fancyGrass && icon.getIconName().equals("grass_side");
    }

    /** Multiplies the corners' colours by r, g, b: the grass colour on a side's overlay, or Better Grass's tint. */
    private void tintCorners(float r, float g, float b) {
        colorRedTopLeft *= r;
        colorRedBottomLeft *= r;
        colorRedBottomRight *= r;
        colorRedTopRight *= r;
        colorGreenTopLeft *= g;
        colorGreenBottomLeft *= g;
        colorGreenBottomRight *= g;
        colorGreenTopRight *= g;
        colorBlueTopLeft *= b;
        colorBlueBottomLeft *= b;
        colorBlueBottomRight *= b;
        colorBlueTopRight *= b;
    }

    /** Sets the four corners to one colour times their ambient occlusion: top left, bottom left, bottom right, top right. */
    private void corners(float r, float g, float b, float topLeft, float bottomLeft, float bottomRight, float topRight) {
        colorRedTopLeft = r;
        colorRedBottomLeft = r;
        colorRedBottomRight = r;
        colorRedTopRight = r;
        colorGreenTopLeft = g;
        colorGreenBottomLeft = g;
        colorGreenBottomRight = g;
        colorGreenTopRight = g;
        colorBlueTopLeft = b;
        colorBlueBottomLeft = b;
        colorBlueBottomRight = b;
        colorBlueTopRight = b;
        colorRedTopLeft *= topLeft;
        colorGreenTopLeft *= topLeft;
        colorBlueTopLeft *= topLeft;
        colorRedBottomLeft *= bottomLeft;
        colorGreenBottomLeft *= bottomLeft;
        colorBlueBottomLeft *= bottomLeft;
        colorRedBottomRight *= bottomRight;
        colorGreenBottomRight *= bottomRight;
        colorBlueBottomRight *= bottomRight;
        colorRedTopRight *= topRight;
        colorGreenTopRight *= topRight;
        colorBlueTopRight *= topRight;
    }

    /** {@code renderStandardBlockWithAmbientOcclusion} with the block's bounds the whole block. */
    private boolean renderSmooth(Block block, int x, int y, int z, float r, float g, float b, boolean plain) {
        enableAO = true;
        boolean drawn = false;
        tessellator.setBrightness(983055);
        // Faces other than the top take the block's colour unless it's grass (whose sides only tint their overlay).
        boolean tint = !safe(block.getBlockTextureFromSide(1)).getIconName().equals("grass_top");

        if (side(block, plain, x, y - 1, z, 0)) {
            int yb = y - 1;
            int bXYNN = mixed(x - 1, yb, z);
            int bYZNN = mixed(x, yb, z - 1);
            int bYZNP = mixed(x, yb, z + 1);
            int bXYPN = mixed(x + 1, yb, z);
            float aXYNN = ao(x - 1, yb, z);
            float aYZNN = ao(x, yb, z - 1);
            float aYZNP = ao(x, yb, z + 1);
            float aXYPN = ao(x + 1, yb, z);
            boolean f16 = grass(x + 1, yb - 1, z);
            boolean f17 = grass(x - 1, yb - 1, z);
            boolean f18 = grass(x, yb - 1, z + 1);
            boolean f19 = grass(x, yb - 1, z - 1);
            float aNNN;
            int bNNN;
            if (!f19 && !f17) {
                aNNN = aXYNN;
                bNNN = bXYNN;
            } else {
                aNNN = ao(x - 1, yb, z - 1);
                bNNN = mixed(x - 1, yb, z - 1);
            }
            float aNNP;
            int bNNP;
            if (!f18 && !f17) {
                aNNP = aXYNN;
                bNNP = bXYNN;
            } else {
                aNNP = ao(x - 1, yb, z + 1);
                bNNP = mixed(x - 1, yb, z + 1);
            }
            float aPNN;
            int bPNN;
            if (!f19 && !f16) {
                aPNN = aXYPN;
                bPNN = bXYPN;
            } else {
                aPNN = ao(x + 1, yb, z - 1);
                bPNN = mixed(x + 1, yb, z - 1);
            }
            float aPNP;
            int bPNP;
            if (!f18 && !f16) {
                aPNP = aXYPN;
                bPNP = bXYPN;
            } else {
                aPNP = ao(x + 1, yb, z + 1);
                bPNP = mixed(x + 1, yb, z + 1);
            }
            int center = mixed(x, y - 1, z);
            float aCenter = ao(x, y - 1, z);
            float topLeft = (aNNP + aXYNN + aYZNP + aCenter) / 4.0F;
            float topRight = (aYZNP + aCenter + aPNP + aXYPN) / 4.0F;
            float bottomRight = (aCenter + aYZNN + aXYPN + aPNN) / 4.0F;
            float bottomLeft = (aXYNN + aNNN + aCenter + aYZNN) / 4.0F;
            brightnessTopLeft = aoBrightness(bNNP, bXYNN, bYZNP, center);
            brightnessTopRight = aoBrightness(bYZNP, bPNP, bXYPN, center);
            brightnessBottomRight = aoBrightness(bYZNN, bXYPN, bPNN, center);
            brightnessBottomLeft = aoBrightness(bXYNN, bNNN, bYZNN, center);
            if (tint) {
                corners(r * 0.5F, g * 0.5F, b * 0.5F, topLeft, bottomLeft, bottomRight, topRight);
            } else {
                corners(0.5F, 0.5F, 0.5F, topLeft, bottomLeft, bottomRight, topRight);
            }
            faceYNeg(x, y, z, icon(block, x, y, z, 0));
            drawn = true;
        }

        if (side(block, plain, x, y + 1, z, 1)) {
            int yt = y + 1;
            int bXYNP = mixed(x - 1, yt, z);
            int bXYPP = mixed(x + 1, yt, z);
            int bYZPN = mixed(x, yt, z - 1);
            int bYZPP = mixed(x, yt, z + 1);
            float aXYNP = ao(x - 1, yt, z);
            float aXYPP = ao(x + 1, yt, z);
            float aYZPN = ao(x, yt, z - 1);
            float aYZPP = ao(x, yt, z + 1);
            boolean f16 = grass(x + 1, yt + 1, z);
            boolean f17 = grass(x - 1, yt + 1, z);
            boolean f18 = grass(x, yt + 1, z + 1);
            boolean f19 = grass(x, yt + 1, z - 1);
            float aNPN;
            int bNPN;
            if (!f19 && !f17) {
                aNPN = aXYNP;
                bNPN = bXYNP;
            } else {
                aNPN = ao(x - 1, yt, z - 1);
                bNPN = mixed(x - 1, yt, z - 1);
            }
            float aPPN;
            int bPPN;
            if (!f19 && !f16) {
                aPPN = aXYPP;
                bPPN = bXYPP;
            } else {
                aPPN = ao(x + 1, yt, z - 1);
                bPPN = mixed(x + 1, yt, z - 1);
            }
            float aNPP;
            int bNPP;
            if (!f18 && !f17) {
                aNPP = aXYNP;
                bNPP = bXYNP;
            } else {
                aNPP = ao(x - 1, yt, z + 1);
                bNPP = mixed(x - 1, yt, z + 1);
            }
            float aPPP;
            int bPPP;
            if (!f18 && !f16) {
                aPPP = aXYPP;
                bPPP = bXYPP;
            } else {
                aPPP = ao(x + 1, yt, z + 1);
                bPPP = mixed(x + 1, yt, z + 1);
            }
            int center = mixed(x, y + 1, z);
            float aCenter = ao(x, y + 1, z);
            float topRight = (aNPP + aXYNP + aYZPP + aCenter) / 4.0F;
            float topLeft = (aYZPP + aCenter + aPPP + aXYPP) / 4.0F;
            float bottomLeft = (aCenter + aYZPN + aXYPP + aPPN) / 4.0F;
            float bottomRight = (aXYNP + aNPN + aCenter + aYZPN) / 4.0F;
            brightnessTopRight = aoBrightness(bNPP, bXYNP, bYZPP, center);
            brightnessTopLeft = aoBrightness(bYZPP, bPPP, bXYPP, center);
            brightnessBottomLeft = aoBrightness(bYZPN, bXYPP, bPPN, center);
            brightnessBottomRight = aoBrightness(bXYNP, bNPN, bYZPN, center);
            corners(r, g, b, topLeft, bottomLeft, bottomRight, topRight);
            faceYPos(x, y, z, icon(block, x, y, z, 1));
            drawn = true;
        }

        if (side(block, plain, x, y, z - 1, 2)) {
            int zn = z - 1;
            float aXZNN = ao(x - 1, y, zn);
            float aYZNN = ao(x, y - 1, zn);
            float aYZPN = ao(x, y + 1, zn);
            float aXZPN = ao(x + 1, y, zn);
            int bXZNN = mixed(x - 1, y, zn);
            int bYZNN = mixed(x, y - 1, zn);
            int bYZPN = mixed(x, y + 1, zn);
            int bXZPN = mixed(x + 1, y, zn);
            boolean f16 = grass(x + 1, y, zn - 1);
            boolean f17 = grass(x - 1, y, zn - 1);
            boolean f18 = grass(x, y + 1, zn - 1);
            boolean f19 = grass(x, y - 1, zn - 1);
            float aNNN;
            int bNNN;
            if (!f17 && !f19) {
                aNNN = aXZNN;
                bNNN = bXZNN;
            } else {
                aNNN = ao(x - 1, y - 1, zn);
                bNNN = mixed(x - 1, y - 1, zn);
            }
            float aNPN;
            int bNPN;
            if (!f17 && !f18) {
                aNPN = aXZNN;
                bNPN = bXZNN;
            } else {
                aNPN = ao(x - 1, y + 1, zn);
                bNPN = mixed(x - 1, y + 1, zn);
            }
            float aPNN;
            int bPNN;
            if (!f16 && !f19) {
                aPNN = aXZPN;
                bPNN = bXZPN;
            } else {
                aPNN = ao(x + 1, y - 1, zn);
                bPNN = mixed(x + 1, y - 1, zn);
            }
            float aPPN;
            int bPPN;
            if (!f16 && !f18) {
                aPPN = aXZPN;
                bPPN = bXZPN;
            } else {
                aPPN = ao(x + 1, y + 1, zn);
                bPPN = mixed(x + 1, y + 1, zn);
            }
            int center = mixed(x, y, z - 1);
            float aCenter = ao(x, y, z - 1);
            float topLeft = (aXZNN + aNPN + aCenter + aYZPN) / 4.0F;
            float bottomLeft = (aCenter + aYZPN + aXZPN + aPPN) / 4.0F;
            float bottomRight = (aYZNN + aCenter + aPNN + aXZPN) / 4.0F;
            float topRight = (aNNN + aXZNN + aYZNN + aCenter) / 4.0F;
            brightnessTopLeft = aoBrightness(bXZNN, bNPN, bYZPN, center);
            brightnessBottomLeft = aoBrightness(bYZPN, bXZPN, bPPN, center);
            brightnessBottomRight = aoBrightness(bYZNN, bPNN, bXZPN, center);
            brightnessTopRight = aoBrightness(bNNN, bXZNN, bYZNN, center);
            sideSmooth(block, x, y, z, 2, tint, 0.8F, r, g, b, topLeft, bottomLeft, bottomRight, topRight);
            drawn = true;
        }

        if (side(block, plain, x, y, z + 1, 3)) {
            int zp = z + 1;
            float aXZNP = ao(x - 1, y, zp);
            float aXZPP = ao(x + 1, y, zp);
            float aYZNP = ao(x, y - 1, zp);
            float aYZPP = ao(x, y + 1, zp);
            int bXZNP = mixed(x - 1, y, zp);
            int bXZPP = mixed(x + 1, y, zp);
            int bYZNP = mixed(x, y - 1, zp);
            int bYZPP = mixed(x, y + 1, zp);
            boolean f16 = grass(x + 1, y, zp + 1);
            boolean f17 = grass(x - 1, y, zp + 1);
            boolean f18 = grass(x, y + 1, zp + 1);
            boolean f19 = grass(x, y - 1, zp + 1);
            float aNNP;
            int bNNP;
            if (!f17 && !f19) {
                aNNP = aXZNP;
                bNNP = bXZNP;
            } else {
                aNNP = ao(x - 1, y - 1, zp);
                bNNP = mixed(x - 1, y - 1, zp);
            }
            float aNPP;
            int bNPP;
            if (!f17 && !f18) {
                aNPP = aXZNP;
                bNPP = bXZNP;
            } else {
                aNPP = ao(x - 1, y + 1, zp);
                bNPP = mixed(x - 1, y + 1, zp);
            }
            float aPNP;
            int bPNP;
            if (!f16 && !f19) {
                aPNP = aXZPP;
                bPNP = bXZPP;
            } else {
                aPNP = ao(x + 1, y - 1, zp);
                bPNP = mixed(x + 1, y - 1, zp);
            }
            float aPPP;
            int bPPP;
            if (!f16 && !f18) {
                aPPP = aXZPP;
                bPPP = bXZPP;
            } else {
                aPPP = ao(x + 1, y + 1, zp);
                bPPP = mixed(x + 1, y + 1, zp);
            }
            int center = mixed(x, y, z + 1);
            float aCenter = ao(x, y, z + 1);
            float topLeft = (aXZNP + aNPP + aCenter + aYZPP) / 4.0F;
            float topRight = (aCenter + aYZPP + aXZPP + aPPP) / 4.0F;
            float bottomRight = (aYZNP + aCenter + aPNP + aXZPP) / 4.0F;
            float bottomLeft = (aNNP + aXZNP + aYZNP + aCenter) / 4.0F;
            brightnessTopLeft = aoBrightness(bXZNP, bNPP, bYZPP, center);
            brightnessTopRight = aoBrightness(bYZPP, bXZPP, bPPP, center);
            brightnessBottomRight = aoBrightness(bYZNP, bPNP, bXZPP, center);
            brightnessBottomLeft = aoBrightness(bNNP, bXZNP, bYZNP, center);
            sideSmooth(block, x, y, z, 3, tint, 0.8F, r, g, b, topLeft, bottomLeft, bottomRight, topRight);
            drawn = true;
        }

        if (side(block, plain, x - 1, y, z, 4)) {
            int xn = x - 1;
            float aXYNN = ao(xn, y - 1, z);
            float aXZNN = ao(xn, y, z - 1);
            float aXZNP = ao(xn, y, z + 1);
            float aXYNP = ao(xn, y + 1, z);
            int bXYNN = mixed(xn, y - 1, z);
            int bXZNN = mixed(xn, y, z - 1);
            int bXZNP = mixed(xn, y, z + 1);
            int bXYNP = mixed(xn, y + 1, z);
            boolean f16 = grass(xn - 1, y + 1, z);
            boolean f17 = grass(xn - 1, y - 1, z);
            boolean f18 = grass(xn - 1, y, z - 1);
            boolean f19 = grass(xn - 1, y, z + 1);
            float aNNN;
            int bNNN;
            if (!f18 && !f17) {
                aNNN = aXZNN;
                bNNN = bXZNN;
            } else {
                aNNN = ao(xn, y - 1, z - 1);
                bNNN = mixed(xn, y - 1, z - 1);
            }
            float aNNP;
            int bNNP;
            if (!f19 && !f17) {
                aNNP = aXZNP;
                bNNP = bXZNP;
            } else {
                aNNP = ao(xn, y - 1, z + 1);
                bNNP = mixed(xn, y - 1, z + 1);
            }
            float aNPN;
            int bNPN;
            if (!f18 && !f16) {
                aNPN = aXZNN;
                bNPN = bXZNN;
            } else {
                aNPN = ao(xn, y + 1, z - 1);
                bNPN = mixed(xn, y + 1, z - 1);
            }
            float aNPP;
            int bNPP;
            if (!f19 && !f16) {
                aNPP = aXZNP;
                bNPP = bXZNP;
            } else {
                aNPP = ao(xn, y + 1, z + 1);
                bNPP = mixed(xn, y + 1, z + 1);
            }
            int center = mixed(x - 1, y, z);
            float aCenter = ao(x - 1, y, z);
            float topRight = (aXYNN + aNNP + aCenter + aXZNP) / 4.0F;
            float topLeft = (aCenter + aXZNP + aXYNP + aNPP) / 4.0F;
            float bottomLeft = (aXZNN + aCenter + aNPN + aXYNP) / 4.0F;
            float bottomRight = (aNNN + aXYNN + aXZNN + aCenter) / 4.0F;
            brightnessTopRight = aoBrightness(bXYNN, bNNP, bXZNP, center);
            brightnessTopLeft = aoBrightness(bXZNP, bXYNP, bNPP, center);
            brightnessBottomLeft = aoBrightness(bXZNN, bNPN, bXYNP, center);
            brightnessBottomRight = aoBrightness(bNNN, bXYNN, bXZNN, center);
            sideSmooth(block, x, y, z, 4, tint, 0.6F, r, g, b, topLeft, bottomLeft, bottomRight, topRight);
            drawn = true;
        }

        if (side(block, plain, x + 1, y, z, 5)) {
            int xp = x + 1;
            float aXYPN = ao(xp, y - 1, z);
            float aXZPN = ao(xp, y, z - 1);
            float aXZPP = ao(xp, y, z + 1);
            float aXYPP = ao(xp, y + 1, z);
            int bXYPN = mixed(xp, y - 1, z);
            int bXZPN = mixed(xp, y, z - 1);
            int bXZPP = mixed(xp, y, z + 1);
            int bXYPP = mixed(xp, y + 1, z);
            boolean f16 = grass(xp + 1, y + 1, z);
            boolean f17 = grass(xp + 1, y - 1, z);
            boolean f18 = grass(xp + 1, y, z + 1);
            boolean f19 = grass(xp + 1, y, z - 1);
            float aPNN;
            int bPNN;
            if (!f17 && !f19) {
                aPNN = aXZPN;
                bPNN = bXZPN;
            } else {
                aPNN = ao(xp, y - 1, z - 1);
                bPNN = mixed(xp, y - 1, z - 1);
            }
            float aPNP;
            int bPNP;
            if (!f17 && !f18) {
                aPNP = aXZPP;
                bPNP = bXZPP;
            } else {
                aPNP = ao(xp, y - 1, z + 1);
                bPNP = mixed(xp, y - 1, z + 1);
            }
            float aPPN;
            int bPPN;
            if (!f16 && !f19) {
                aPPN = aXZPN;
                bPPN = bXZPN;
            } else {
                aPPN = ao(xp, y + 1, z - 1);
                bPPN = mixed(xp, y + 1, z - 1);
            }
            float aPPP;
            int bPPP;
            if (!f16 && !f18) {
                aPPP = aXZPP;
                bPPP = bXZPP;
            } else {
                aPPP = ao(xp, y + 1, z + 1);
                bPPP = mixed(xp, y + 1, z + 1);
            }
            int center = mixed(x + 1, y, z);
            float aCenter = ao(x + 1, y, z);
            float topLeft = (aXYPN + aPNP + aCenter + aXZPP) / 4.0F;
            float bottomLeft = (aPNN + aXYPN + aXZPN + aCenter) / 4.0F;
            float bottomRight = (aXZPN + aCenter + aPPN + aXYPP) / 4.0F;
            float topRight = (aCenter + aXZPP + aXYPP + aPPP) / 4.0F;
            brightnessTopLeft = aoBrightness(bXYPN, bPNP, bXZPP, center);
            brightnessTopRight = aoBrightness(bXZPP, bXYPP, bPPP, center);
            brightnessBottomRight = aoBrightness(bXZPN, bPPN, bXYPP, center);
            brightnessBottomLeft = aoBrightness(bPNN, bXYPN, bXZPN, center);
            sideSmooth(block, x, y, z, 5, tint, 0.6F, r, g, b, topLeft, bottomLeft, bottomRight, topRight);
            drawn = true;
        }

        enableAO = false;
        return drawn;
    }

    /** A side face with smooth lighting: its colours, Better Grass's tint, the face, and grass's overlay. */
    private void sideSmooth(Block block, int x, int y, int z, int side, boolean tint, float shade, float r, float g, float b,
                            float topLeft, float bottomLeft, float bottomRight, float topRight) {
        if (tint) {
            corners(r * shade, g * shade, b * shade, topLeft, bottomLeft, bottomRight, topRight);
        } else {
            corners(shade, shade, shade, topLeft, bottomLeft, bottomRight, topRight);
        }
        IIcon game = safe(block.getIcon(world, x, y, z, side));
        IIcon icon = BetterGrass.icon(game, block, world, x, y, z, side);
        if (BetterGrass.tinted(block, game, icon)) {
            tintCorners(r, g, b);
        }
        face(side, x, y, z, icon);
        if (overlay(icon)) {
            tintCorners(r, g, b);
            face(side, x, y, z, BlockGrass.getIconSideOverlay());
        }
    }

    /** {@code renderStandardBlockWithColorMultiplier} with the block's bounds the whole block. */
    private boolean renderFlat(Block block, int x, int y, int z, float r, float g, float b, boolean plain) {
        enableAO = false;
        boolean drawn = false;
        float bottom = 0.5F;
        float top = 1.0F;
        float zSide = 0.8F;
        float xSide = 0.6F;
        float topR = top * r;
        float topG = top * g;
        float topB = top * b;
        float bottomR = bottom;
        float zR = zSide;
        float xR = xSide;
        float bottomG = bottom;
        float zG = zSide;
        float xG = xSide;
        float bottomB = bottom;
        float zB = zSide;
        float xB = xSide;
        if (block != Blocks.grass) {
            bottomR = bottom * r;
            zR = zSide * r;
            xR = xSide * r;
            bottomG = bottom * g;
            zG = zSide * g;
            xG = xSide * g;
            bottomB = bottom * b;
            zB = zSide * b;
            xB = xSide * b;
        }

        if (side(block, plain, x, y - 1, z, 0)) {
            tessellator.setBrightness(mixed(x, y - 1, z));
            tessellator.setColorOpaque_F(bottomR, bottomG, bottomB);
            faceYNeg(x, y, z, icon(block, x, y, z, 0));
            drawn = true;
        }
        if (side(block, plain, x, y + 1, z, 1)) {
            tessellator.setBrightness(mixed(x, y + 1, z));
            tessellator.setColorOpaque_F(topR, topG, topB);
            faceYPos(x, y, z, icon(block, x, y, z, 1));
            drawn = true;
        }
        if (side(block, plain, x, y, z - 1, 2)) {
            tessellator.setBrightness(mixed(x, y, z - 1));
            sideFlat(block, x, y, z, 2, zSide, zR, zG, zB, r, g, b);
            drawn = true;
        }
        if (side(block, plain, x, y, z + 1, 3)) {
            tessellator.setBrightness(mixed(x, y, z + 1));
            sideFlat(block, x, y, z, 3, zSide, zR, zG, zB, r, g, b);
            drawn = true;
        }
        if (side(block, plain, x - 1, y, z, 4)) {
            tessellator.setBrightness(mixed(x - 1, y, z));
            sideFlat(block, x, y, z, 4, xSide, xR, xG, xB, r, g, b);
            drawn = true;
        }
        if (side(block, plain, x + 1, y, z, 5)) {
            tessellator.setBrightness(mixed(x + 1, y, z));
            sideFlat(block, x, y, z, 5, xSide, xR, xG, xB, r, g, b);
            drawn = true;
        }
        return drawn;
    }

    /** A side face without smooth lighting: its colour, Better Grass's tint, the face, and grass's overlay. */
    private void sideFlat(Block block, int x, int y, int z, int side, float shade, float sideR, float sideG, float sideB,
                          float r, float g, float b) {
        tessellator.setColorOpaque_F(sideR, sideG, sideB);
        IIcon game = safe(block.getIcon(world, x, y, z, side));
        IIcon icon = BetterGrass.icon(game, block, world, x, y, z, side);
        if (BetterGrass.tinted(block, game, icon)) {
            tessellator.setColorOpaque_F(shade * r, shade * g, shade * b);
        }
        face(side, x, y, z, icon);
        if (overlay(icon)) {
            tessellator.setColorOpaque_F(sideR * r, sideG * g, sideB * b);
            face(side, x, y, z, BlockGrass.getIconSideOverlay());
        }
    }

    private void face(int side, int x, int y, int z, IIcon icon) {
        switch (side) {
            case 2 -> faceZNeg(x, y, z, icon);
            case 3 -> faceZPos(x, y, z, icon);
            case 4 -> faceXNeg(x, y, z, icon);
            default -> faceXPos(x, y, z, icon);
        }
    }

    // RenderBlocks.renderFace* for bounds 0..1 without flipping: each corner's position in the game's order (top left,
    // bottom left, bottom right, top right), and its texture coordinates from CORNER_UV. With full bounds every
    // coordinate the game works out is getInterpolatedU/V of 0 or 16, whatever the rotation, so a corner only picks
    // one of the two; the values are the game's, bit for bit.

    /**
     * Per face (0 to 5, as {@code side}) and texture rotation ({@code uvRotate*}, 0 to 3): two bits per corner, in
     * vertex order, the low one for u = 16 (else 0), the high one for v = 16. Worked out from {@code renderFace*}.
     */
    private static final int[][] CORNER_UV = {
            {0xd2, 0xb4, 0x4b, 0x2d},
            {0x87, 0xe1, 0x1e, 0x78},
            {0xe1, 0x2d, 0xd2, 0x1e},
            {0x78, 0x1e, 0xe1, 0x87},
            {0xe1, 0x78, 0x87, 0x1e},
            {0x1e, 0xd2, 0x2d, 0xe1},
    };

    /** {@code RenderBlocks.uvRotate*} by face: bottom, top, east (z-), west (z+), north (x-), south (x+). */
    private final int[] rotate = new int[6];

    /** The texture rotation of logs and quartz pillars on their side, as renderBlockLog and renderBlockQuartz set it. */
    private void rotation(int flags, int x, int y, int z) {
        java.util.Arrays.fill(rotate, 0);
        if ((flags & (BlockInfo.LOG | BlockInfo.PILLAR)) == 0) {
            return;
        }
        int meta = world.getBlockMetadata(x, y, z);
        int axis = (flags & BlockInfo.LOG) != 0 ? meta & 12 : meta == 3 ? 4 : meta == 4 ? 8 : 0;
        if (axis == 4) {
            rotate[2] = 1;
            rotate[3] = 1;
            rotate[1] = 1;
            rotate[0] = 1;
        } else if (axis == 8) {
            rotate[5] = 1;
            rotate[4] = 1;
        }
    }

    private void vertex(float red, float green, float blue, int brightness, double x, double y, double z, double u, double v) {
        if (enableAO) {
            tessellator.setColorOpaque_F(red, green, blue);
            tessellator.setBrightness(brightness);
        }
        tessellator.addVertexWithUV(x, y, z, u, v);
    }

    /** The four corners of a face, each at x, y, z (one of the block's 0 or 1 offsets) with its texture coordinates. */
    private void quad(int side, IIcon icon, double xa, double ya, double za, double xb, double yb, double zb,
                      double xc, double yc, double zc, double xd, double yd, double zd) {
        // What the game's renderFace* gets from RenderBlocksMixin.
        icon = ConnectedTextures.icon(world, drawing, drawX, drawY, drawZ, side, icon);
        double u0 = icon.getInterpolatedU(0.0);
        double u1 = icon.getInterpolatedU(16.0);
        double v0 = icon.getInterpolatedV(0.0);
        double v1 = icon.getInterpolatedV(16.0);
        int rotation = rotate[side];
        NaturalTextures.Natural natural = rotation == 0 ? Natural.of(icon) : null;
        if (natural != null) {
            // As RenderBlocksMixin sets uvRotate and flipTexture: the game mirrors only an unturned face.
            int variant = NaturalTextures.variant(natural, drawX, drawY, drawZ, side, false);
            rotation = variant & 3;
            if (rotation == 0 && (variant & 4) != 0) {
                double swap = u0;
                u0 = u1;
                u1 = swap;
            }
        }
        int uv = CORNER_UV[side][rotation];
        vertex(colorRedTopLeft, colorGreenTopLeft, colorBlueTopLeft, brightnessTopLeft, xa, ya, za,
                (uv & 1) != 0 ? u1 : u0, (uv & 2) != 0 ? v1 : v0);
        vertex(colorRedBottomLeft, colorGreenBottomLeft, colorBlueBottomLeft, brightnessBottomLeft, xb, yb, zb,
                (uv & 4) != 0 ? u1 : u0, (uv & 8) != 0 ? v1 : v0);
        vertex(colorRedBottomRight, colorGreenBottomRight, colorBlueBottomRight, brightnessBottomRight, xc, yc, zc,
                (uv & 16) != 0 ? u1 : u0, (uv & 32) != 0 ? v1 : v0);
        vertex(colorRedTopRight, colorGreenTopRight, colorBlueTopRight, brightnessTopRight, xd, yd, zd,
                (uv & 64) != 0 ? u1 : u0, (uv & 128) != 0 ? v1 : v0);
    }

    private void faceYNeg(double x, double y, double z, IIcon icon) {
        double y0 = y + 0.0;
        quad(0, icon, x + 0.0, y0, z + 1.0, x + 0.0, y0, z + 0.0, x + 1.0, y0, z + 0.0, x + 1.0, y0, z + 1.0);
    }

    private void faceYPos(double x, double y, double z, IIcon icon) {
        double y1 = y + 1.0;
        quad(1, icon, x + 1.0, y1, z + 1.0, x + 1.0, y1, z + 0.0, x + 0.0, y1, z + 0.0, x + 0.0, y1, z + 1.0);
    }

    private void faceZNeg(double x, double y, double z, IIcon icon) {
        double z0 = z + 0.0;
        quad(2, icon, x + 0.0, y + 1.0, z0, x + 1.0, y + 1.0, z0, x + 1.0, y + 0.0, z0, x + 0.0, y + 0.0, z0);
    }

    private void faceZPos(double x, double y, double z, IIcon icon) {
        double z1 = z + 1.0;
        quad(3, icon, x + 0.0, y + 1.0, z1, x + 0.0, y + 0.0, z1, x + 1.0, y + 0.0, z1, x + 1.0, y + 1.0, z1);
    }

    private void faceXNeg(double x, double y, double z, IIcon icon) {
        double x0 = x + 0.0;
        quad(4, icon, x0, y + 1.0, z + 1.0, x0, y + 1.0, z + 0.0, x0, y + 0.0, z + 0.0, x0, y + 0.0, z + 1.0);
    }

    private void faceXPos(double x, double y, double z, IIcon icon) {
        double x1 = x + 1.0;
        quad(5, icon, x1, y + 0.0, z + 1.0, x1, y + 0.0, z + 0.0, x1, y + 1.0, z + 0.0, x1, y + 1.0, z + 1.0);
    }
}
