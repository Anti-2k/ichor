package dev.lich.ichor.v1_7_10.pack;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.v1_7_10.chunk.Tessellators;
import net.minecraft.block.Block;
import net.minecraft.block.BlockPane;
import net.minecraft.block.BlockStainedGlassPane;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

/**
 * Connected textures on glass panes, as OptiFine 1.7.10 draws them: the game's {@code renderBlockStainedGlassPane}
 * (glass and stained glass panes) with the panels running along x textured as the pane's south face and those running
 * along z as its west face, each connected; a pane on top of another of the same kind and colour runs to the block's
 * edge there instead of leaving a capped gap. Everything else is the game's method as it is.
 * <p>
 * Iron bars (and other panes of render type 18, {@code renderBlockPane}) get connected textures as OptiFine 1.7.10
 * gives them: the game draws them, then each panel's quads are re-pointed at the connected icon for the way they face
 * (the east-west panels' quad seen from the south at side 2's icon, from the north at side 3's; the north-south panels'
 * quad seen from the west at side 4's, from the east at side 5's), keeping their part of the texture. The caps and the
 * narrow edges keep the game's icon.
 */
public final class Panes {
    /** Where {@code renderBlockPane}'s vertices start in the Tessellator's buffer, per thread (chunk builders). */
    private static final ThreadLocal<int[]> BARS = ThreadLocal.withInitial(() -> new int[1]);

    private Panes() {
    }

    /** Before the game's {@code renderBlockPane}: notes where its vertices will start. */
    public static void barsStart() {
        BARS.get()[0] = Tessellators.current().rawBufferIndex;
    }

    /** After it: the quads it drew get the connected icons of the sides they face (see the class comment). */
    public static void bars(RenderBlocks renderer, Block block, int x, int y, int z) {
        if (renderer.hasOverrideBlockTexture() || Options.CONNECTED_TEXTURES.get() == Options.Level.OFF) {
            return;
        }
        Tessellator t = Tessellators.current();
        int start = BARS.get()[0];
        int end = t.rawBufferIndex;
        // The Tessellator draws and empties itself when full: then the vertices are gone and stay as they were.
        if (end <= start || (end - start) % 32 != 0) {
            return;
        }
        IBlockAccess world = renderer.blockAccess;
        IIcon icon = renderer.getBlockIconFromSideAndMetadata(block, 0, world.getBlockMetadata(x, y, z));
        IIcon south = ConnectedTextures.icon(world, block, x, y, z, 2, icon);
        IIcon north = ConnectedTextures.icon(world, block, x, y, z, 3, icon);
        IIcon west = ConnectedTextures.icon(world, block, x, y, z, 4, icon);
        IIcon east = ConnectedTextures.icon(world, block, x, y, z, 5, icon);
        // Where the block's corner is in the buffer's coordinates (the Tessellator adds its translation).
        double ox = x + t.xOffset;
        double oz = z + t.zOffset;
        int[] buffer = t.rawBuffer;
        for (int q = start; q < end; q += 32) {
            float x0 = Float.intBitsToFloat(buffer[q]);
            float y0 = Float.intBitsToFloat(buffer[q + 1]);
            float z0 = Float.intBitsToFloat(buffer[q + 2]);
            float minX = x0, maxX = x0, minY = y0, maxY = y0, minZ = z0, maxZ = z0;
            for (int v = 1; v < 4; v++) {
                float vx = Float.intBitsToFloat(buffer[q + v * 8]);
                float vy = Float.intBitsToFloat(buffer[q + v * 8 + 1]);
                float vz = Float.intBitsToFloat(buffer[q + v * 8 + 2]);
                minX = Math.min(minX, vx);
                maxX = Math.max(maxX, vx);
                minY = Math.min(minY, vy);
                maxY = Math.max(maxY, vy);
                minZ = Math.min(minZ, vz);
                maxZ = Math.max(maxZ, vz);
            }
            if (maxY == minY) {
                continue; // a cap, drawn with the pane's top icon
            }
            // The facing from the winding: (v1 - v0) x (v2 - v0) points to the side the quad is seen from.
            float ax = Float.intBitsToFloat(buffer[q + 8]) - x0;
            float ay = Float.intBitsToFloat(buffer[q + 9]) - y0;
            float az = Float.intBitsToFloat(buffer[q + 10]) - z0;
            float bx = Float.intBitsToFloat(buffer[q + 16]) - x0;
            float by = Float.intBitsToFloat(buffer[q + 17]) - y0;
            float bz = Float.intBitsToFloat(buffer[q + 18]) - z0;
            int side;
            if (maxZ == minZ) {
                if (maxX - minX < 0.2F) {
                    continue; // the narrow edge of a pane ending here
                }
                side = ax * by - ay * bx > 0 ? 2 : 3;
            } else if (maxX == minX) {
                if (maxZ - minZ < 0.2F) {
                    continue;
                }
                side = ay * bz - az * by < 0 ? 4 : 5;
            } else {
                continue;
            }
            IIcon to = side == 2 ? south : side == 3 ? north : side == 4 ? west : east;
            // u runs across the block as that face's texture does (south x, north 1 - x, west z,
            // east 1 - z), also where the game mirrors a panel's back; v stays the game's.
            for (int v = 0; v < 4; v++) {
                int at = q + v * 8;
                double fx = Float.intBitsToFloat(buffer[at]) - ox;
                double fz = Float.intBitsToFloat(buffer[at + 2]) - oz;
                double u = side == 2 ? fx : side == 3 ? 1 - fx : side == 4 ? fz : 1 - fz;
                double w = (Float.intBitsToFloat(buffer[at + 4]) - icon.getMinV()) / (icon.getMaxV() - icon.getMinV()) * 16.0D;
                buffer[at + 3] = Float.floatToRawIntBits(to.getInterpolatedU(Math.round(u * 32) / 2.0D));
                buffer[at + 4] = Float.floatToRawIntBits(to.getInterpolatedV(w));
            }
        }
    }

    /** Draws the pane at x, y, z if a connected texture changes it; false leaves it to the game's renderer. */
    public static boolean render(RenderBlocks renderer, Block block, int x, int y, int z) {
        if (renderer.hasOverrideBlockTexture()) {
            return false;
        }
        IBlockAccess world = renderer.blockAccess;
        int metadata = world.getBlockMetadata(x, y, z);
        IIcon glass = renderer.getBlockIconFromSideAndMetadata(block, 0, metadata);
        IIcon iconX = ConnectedTextures.icon(world, block, x, y, z, 4, glass);
        IIcon iconZ = ConnectedTextures.icon(world, block, x, y, z, 3, glass);
        if (iconX == glass && iconZ == glass) {
            return false;
        }
        boolean drawTop = world.getBlock(x, y + 1, z) != block || world.getBlockMetadata(x, y + 1, z) != metadata;
        boolean drawBottom = world.getBlock(x, y - 1, z) != block || world.getBlockMetadata(x, y - 1, z) != metadata;

        Tessellator t = Tessellators.current();
        t.setBrightness(block.getMixedBrightnessForBlock(world, x, y, z));
        int color = block.colorMultiplier(world, x, y, z);
        float r = (float) (color >> 16 & 255) / 255.0F;
        float g = (float) (color >> 8 & 255) / 255.0F;
        float b = (float) (color & 255) / 255.0F;
        if (EntityRenderer.anaglyphEnable) {
            float ar = (r * 30.0F + g * 59.0F + b * 11.0F) / 100.0F;
            float ag = (r * 30.0F + g * 70.0F) / 100.0F;
            float ab = (r * 30.0F + b * 70.0F) / 100.0F;
            r = ar;
            g = ag;
            b = ab;
        }
        t.setColorOpaque_F(r, g, b);
        boolean stained = block instanceof BlockStainedGlassPane;
        IIcon top = stained ? ((BlockStainedGlassPane) block).func_150104_b(metadata) : ((BlockPane) block).func_150097_e();

        double gMinU = iconX.getMinU();
        double gHalf7U = iconX.getInterpolatedU(7.0D);
        double gHalf9U = iconX.getInterpolatedU(9.0D);
        double gMaxU = iconX.getMaxU();
        double gMinV = iconX.getMinV();
        double gMaxV = iconX.getMaxV();
        double gMinUz = iconZ.getMinU();
        double gHalf7Uz = iconZ.getInterpolatedU(7.0D);
        double gHalf9Uz = iconZ.getInterpolatedU(9.0D);
        double gMaxUz = iconZ.getMaxU();
        double gMinVz = iconZ.getMinV();
        double gMaxVz = iconZ.getMaxV();
        double topU7 = top.getInterpolatedU(7.0D);
        double topU9 = top.getInterpolatedU(9.0D);
        double topMinV = top.getMinV();
        double topMaxV = top.getMaxV();
        double topV7 = top.getInterpolatedV(7.0D);
        double topV9 = top.getInterpolatedV(9.0D);
        double x0 = x;
        double x1 = x + 1;
        double z0 = z;
        double z1 = z + 1;
        double xHalfMin = (double) x + 0.5D - 0.0625D;
        double xHalfMax = (double) x + 0.5D + 0.0625D;
        double zHalfMin = (double) z + 0.5D - 0.0625D;
        double zHalfMax = (double) z + 0.5D + 0.0625D;
        boolean connZNeg = connects(block, stained, world.getBlock(x, y, z - 1));
        boolean connZPos = connects(block, stained, world.getBlock(x, y, z + 1));
        boolean connXNeg = connects(block, stained, world.getBlock(x - 1, y, z));
        boolean connXPos = connects(block, stained, world.getBlock(x + 1, y, z));
        double yTop = drawTop ? (double) y + 0.999D : y + 1;
        double yBottom = drawBottom ? (double) y + 0.001D : y;
        boolean disconnected = !connZNeg && !connZPos && !connXNeg && !connXPos;
        if (!connXNeg && !disconnected) {
            if (!connZNeg && !connZPos) {
                t.addVertexWithUV(xHalfMin, yTop, zHalfMin, gHalf7U, gMinV);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMin, gHalf7U, gMaxV);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMax, gHalf9U, gMaxV);
                t.addVertexWithUV(xHalfMin, yTop, zHalfMax, gHalf9U, gMinV);
            }
        } else if (connXNeg && connXPos) {
            if (!connZNeg) {
                t.addVertexWithUV(x1, yTop, zHalfMin, gMaxUz, gMinVz);
                t.addVertexWithUV(x1, yBottom, zHalfMin, gMaxUz, gMaxVz);
                t.addVertexWithUV(x0, yBottom, zHalfMin, gMinUz, gMaxVz);
                t.addVertexWithUV(x0, yTop, zHalfMin, gMinUz, gMinVz);
            } else {
                t.addVertexWithUV(xHalfMin, yTop, zHalfMin, gHalf7Uz, gMinVz);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMin, gHalf7Uz, gMaxVz);
                t.addVertexWithUV(x0, yBottom, zHalfMin, gMinUz, gMaxVz);
                t.addVertexWithUV(x0, yTop, zHalfMin, gMinUz, gMinVz);
                t.addVertexWithUV(x1, yTop, zHalfMin, gMaxUz, gMinVz);
                t.addVertexWithUV(x1, yBottom, zHalfMin, gMaxUz, gMaxVz);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMin, gHalf9Uz, gMaxVz);
                t.addVertexWithUV(xHalfMax, yTop, zHalfMin, gHalf9Uz, gMinVz);
            }

            if (!connZPos) {
                t.addVertexWithUV(x0, yTop, zHalfMax, gMinUz, gMinVz);
                t.addVertexWithUV(x0, yBottom, zHalfMax, gMinUz, gMaxVz);
                t.addVertexWithUV(x1, yBottom, zHalfMax, gMaxUz, gMaxVz);
                t.addVertexWithUV(x1, yTop, zHalfMax, gMaxUz, gMinVz);
            } else {
                t.addVertexWithUV(x0, yTop, zHalfMax, gMinUz, gMinVz);
                t.addVertexWithUV(x0, yBottom, zHalfMax, gMinUz, gMaxVz);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMax, gHalf7Uz, gMaxVz);
                t.addVertexWithUV(xHalfMin, yTop, zHalfMax, gHalf7Uz, gMinVz);
                t.addVertexWithUV(xHalfMax, yTop, zHalfMax, gHalf9Uz, gMinVz);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMax, gHalf9Uz, gMaxVz);
                t.addVertexWithUV(x1, yBottom, zHalfMax, gMaxUz, gMaxVz);
                t.addVertexWithUV(x1, yTop, zHalfMax, gMaxUz, gMinVz);
            }

            if (drawTop) {
                t.addVertexWithUV(x0, yTop, zHalfMax, topU9, topMinV);
                t.addVertexWithUV(x1, yTop, zHalfMax, topU9, topMaxV);
                t.addVertexWithUV(x1, yTop, zHalfMin, topU7, topMaxV);
                t.addVertexWithUV(x0, yTop, zHalfMin, topU7, topMinV);
            }
            if (drawBottom) {
                t.addVertexWithUV(x1, yBottom, zHalfMax, topU7, topMaxV);
                t.addVertexWithUV(x0, yBottom, zHalfMax, topU7, topMinV);
                t.addVertexWithUV(x0, yBottom, zHalfMin, topU9, topMinV);
                t.addVertexWithUV(x1, yBottom, zHalfMin, topU9, topMaxV);
            }
        } else {
            if (!connZNeg && !disconnected) {
                t.addVertexWithUV(xHalfMax, yTop, zHalfMin, gHalf9Uz, gMinVz);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMin, gHalf9Uz, gMaxVz);
                t.addVertexWithUV(x0, yBottom, zHalfMin, gMinUz, gMaxVz);
                t.addVertexWithUV(x0, yTop, zHalfMin, gMinUz, gMinVz);
            } else {
                t.addVertexWithUV(xHalfMin, yTop, zHalfMin, gHalf7Uz, gMinVz);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMin, gHalf7Uz, gMaxVz);
                t.addVertexWithUV(x0, yBottom, zHalfMin, gMinUz, gMaxVz);
                t.addVertexWithUV(x0, yTop, zHalfMin, gMinUz, gMinVz);
            }

            if (!connZPos && !disconnected) {
                t.addVertexWithUV(x0, yTop, zHalfMax, gMinUz, gMinVz);
                t.addVertexWithUV(x0, yBottom, zHalfMax, gMinUz, gMaxVz);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMax, gHalf9Uz, gMaxVz);
                t.addVertexWithUV(xHalfMax, yTop, zHalfMax, gHalf9Uz, gMinVz);
            } else {
                t.addVertexWithUV(x0, yTop, zHalfMax, gMinUz, gMinVz);
                t.addVertexWithUV(x0, yBottom, zHalfMax, gMinUz, gMaxVz);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMax, gHalf7Uz, gMaxVz);
                t.addVertexWithUV(xHalfMin, yTop, zHalfMax, gHalf7Uz, gMinVz);
            }

            if (drawTop) {
                t.addVertexWithUV(x0, yTop, zHalfMax, topU9, topMinV);
                t.addVertexWithUV(xHalfMin, yTop, zHalfMax, topU9, topV7);
                t.addVertexWithUV(xHalfMin, yTop, zHalfMin, topU7, topV7);
                t.addVertexWithUV(x0, yTop, zHalfMin, topU7, topMinV);
            }
            if (drawBottom) {
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMax, topU7, topV7);
                t.addVertexWithUV(x0, yBottom, zHalfMax, topU7, topMinV);
                t.addVertexWithUV(x0, yBottom, zHalfMin, topU9, topMinV);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMin, topU9, topV7);
            }
        }

        if ((connXPos || disconnected) && !connXNeg) {
            if (!connZPos && !disconnected) {
                t.addVertexWithUV(xHalfMin, yTop, zHalfMax, gHalf7Uz, gMinVz);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMax, gHalf7Uz, gMaxVz);
                t.addVertexWithUV(x1, yBottom, zHalfMax, gMaxUz, gMaxVz);
                t.addVertexWithUV(x1, yTop, zHalfMax, gMaxUz, gMinVz);
            } else {
                t.addVertexWithUV(xHalfMax, yTop, zHalfMax, gHalf9Uz, gMinVz);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMax, gHalf9Uz, gMaxVz);
                t.addVertexWithUV(x1, yBottom, zHalfMax, gMaxUz, gMaxVz);
                t.addVertexWithUV(x1, yTop, zHalfMax, gMaxUz, gMinVz);
            }

            if (!connZNeg && !disconnected) {
                t.addVertexWithUV(x1, yTop, zHalfMin, gMaxUz, gMinVz);
                t.addVertexWithUV(x1, yBottom, zHalfMin, gMaxUz, gMaxVz);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMin, gHalf7Uz, gMaxVz);
                t.addVertexWithUV(xHalfMin, yTop, zHalfMin, gHalf7Uz, gMinVz);
            } else {
                t.addVertexWithUV(x1, yTop, zHalfMin, gMaxUz, gMinVz);
                t.addVertexWithUV(x1, yBottom, zHalfMin, gMaxUz, gMaxVz);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMin, gHalf9Uz, gMaxVz);
                t.addVertexWithUV(xHalfMax, yTop, zHalfMin, gHalf9Uz, gMinVz);
            }

            if (drawTop) {
                t.addVertexWithUV(xHalfMax, yTop, zHalfMax, topU9, topV9);
                t.addVertexWithUV(x1, yTop, zHalfMax, topU9, topMinV);
                t.addVertexWithUV(x1, yTop, zHalfMin, topU7, topMinV);
                t.addVertexWithUV(xHalfMax, yTop, zHalfMin, topU7, topV9);
            }
            if (drawBottom) {
                t.addVertexWithUV(x1, yBottom, zHalfMax, topU7, topMaxV);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMax, topU7, topV9);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMin, topU9, topV9);
                t.addVertexWithUV(x1, yBottom, zHalfMin, topU9, topMaxV);
            }
        } else if (!connXPos && !connZNeg && !connZPos) {
            t.addVertexWithUV(xHalfMax, yTop, zHalfMax, gHalf7U, gMinV);
            t.addVertexWithUV(xHalfMax, yBottom, zHalfMax, gHalf7U, gMaxV);
            t.addVertexWithUV(xHalfMax, yBottom, zHalfMin, gHalf9U, gMaxV);
            t.addVertexWithUV(xHalfMax, yTop, zHalfMin, gHalf9U, gMinV);
        }

        if (!connZNeg && !disconnected) {
            if (!connXPos && !connXNeg) {
                t.addVertexWithUV(xHalfMax, yTop, zHalfMin, gHalf9Uz, gMinVz);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMin, gHalf9Uz, gMaxVz);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMin, gHalf7Uz, gMaxVz);
                t.addVertexWithUV(xHalfMin, yTop, zHalfMin, gHalf7Uz, gMinVz);
            }
        } else if (connZNeg && connZPos) {
            if (!connXNeg) {
                t.addVertexWithUV(xHalfMin, yTop, z0, gMinU, gMinV);
                t.addVertexWithUV(xHalfMin, yBottom, z0, gMinU, gMaxV);
                t.addVertexWithUV(xHalfMin, yBottom, z1, gMaxU, gMaxV);
                t.addVertexWithUV(xHalfMin, yTop, z1, gMaxU, gMinV);
            } else {
                t.addVertexWithUV(xHalfMin, yTop, z0, gMinU, gMinV);
                t.addVertexWithUV(xHalfMin, yBottom, z0, gMinU, gMaxV);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMin, gHalf7U, gMaxV);
                t.addVertexWithUV(xHalfMin, yTop, zHalfMin, gHalf7U, gMinV);
                t.addVertexWithUV(xHalfMin, yTop, zHalfMax, gHalf9U, gMinV);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMax, gHalf9U, gMaxV);
                t.addVertexWithUV(xHalfMin, yBottom, z1, gMaxU, gMaxV);
                t.addVertexWithUV(xHalfMin, yTop, z1, gMaxU, gMinV);
            }

            if (!connXPos) {
                t.addVertexWithUV(xHalfMax, yTop, z1, gMaxU, gMinV);
                t.addVertexWithUV(xHalfMax, yBottom, z1, gMaxU, gMaxV);
                t.addVertexWithUV(xHalfMax, yBottom, z0, gMinU, gMaxV);
                t.addVertexWithUV(xHalfMax, yTop, z0, gMinU, gMinV);
            } else {
                t.addVertexWithUV(xHalfMax, yTop, zHalfMin, gHalf7U, gMinV);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMin, gHalf7U, gMaxV);
                t.addVertexWithUV(xHalfMax, yBottom, z0, gMinU, gMaxV);
                t.addVertexWithUV(xHalfMax, yTop, z0, gMinU, gMinV);
                t.addVertexWithUV(xHalfMax, yTop, z1, gMaxU, gMinV);
                t.addVertexWithUV(xHalfMax, yBottom, z1, gMaxU, gMaxV);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMax, gHalf9U, gMaxV);
                t.addVertexWithUV(xHalfMax, yTop, zHalfMax, gHalf9U, gMinV);
            }

            if (drawTop) {
                t.addVertexWithUV(xHalfMax, yTop, z0, topU9, topMinV);
                t.addVertexWithUV(xHalfMin, yTop, z0, topU7, topMinV);
                t.addVertexWithUV(xHalfMin, yTop, z1, topU7, topMaxV);
                t.addVertexWithUV(xHalfMax, yTop, z1, topU9, topMaxV);
            }
            if (drawBottom) {
                t.addVertexWithUV(xHalfMin, yBottom, z0, topU7, topMinV);
                t.addVertexWithUV(xHalfMax, yBottom, z0, topU9, topMinV);
                t.addVertexWithUV(xHalfMax, yBottom, z1, topU9, topMaxV);
                t.addVertexWithUV(xHalfMin, yBottom, z1, topU7, topMaxV);
            }
        } else {
            if (!connXNeg && !disconnected) {
                t.addVertexWithUV(xHalfMin, yTop, z0, gMinU, gMinV);
                t.addVertexWithUV(xHalfMin, yBottom, z0, gMinU, gMaxV);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMax, gHalf9U, gMaxV);
                t.addVertexWithUV(xHalfMin, yTop, zHalfMax, gHalf9U, gMinV);
            } else {
                t.addVertexWithUV(xHalfMin, yTop, z0, gMinU, gMinV);
                t.addVertexWithUV(xHalfMin, yBottom, z0, gMinU, gMaxV);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMin, gHalf7U, gMaxV);
                t.addVertexWithUV(xHalfMin, yTop, zHalfMin, gHalf7U, gMinV);
            }

            if (!connXPos && !disconnected) {
                t.addVertexWithUV(xHalfMax, yTop, zHalfMax, gHalf9U, gMinV);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMax, gHalf9U, gMaxV);
                t.addVertexWithUV(xHalfMax, yBottom, z0, gMinU, gMaxV);
                t.addVertexWithUV(xHalfMax, yTop, z0, gMinU, gMinV);
            } else {
                t.addVertexWithUV(xHalfMax, yTop, zHalfMin, gHalf7U, gMinV);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMin, gHalf7U, gMaxV);
                t.addVertexWithUV(xHalfMax, yBottom, z0, gMinU, gMaxV);
                t.addVertexWithUV(xHalfMax, yTop, z0, gMinU, gMinV);
            }

            if (drawTop) {
                t.addVertexWithUV(xHalfMax, yTop, z0, topU9, topMinV);
                t.addVertexWithUV(xHalfMin, yTop, z0, topU7, topMinV);
                t.addVertexWithUV(xHalfMin, yTop, zHalfMin, topU7, topV7);
                t.addVertexWithUV(xHalfMax, yTop, zHalfMin, topU9, topV7);
            }
            if (drawBottom) {
                t.addVertexWithUV(xHalfMin, yBottom, z0, topU7, topMinV);
                t.addVertexWithUV(xHalfMax, yBottom, z0, topU9, topMinV);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMin, topU9, topV7);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMin, topU7, topV7);
            }
        }

        if ((connZPos || disconnected) && !connZNeg) {
            if (!connXNeg && !disconnected) {
                t.addVertexWithUV(xHalfMin, yTop, zHalfMin, gHalf7U, gMinV);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMin, gHalf7U, gMaxV);
                t.addVertexWithUV(xHalfMin, yBottom, z1, gMaxU, gMaxV);
                t.addVertexWithUV(xHalfMin, yTop, z1, gMaxU, gMinV);
            } else {
                t.addVertexWithUV(xHalfMin, yTop, zHalfMax, gHalf9U, gMinV);
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMax, gHalf9U, gMaxV);
                t.addVertexWithUV(xHalfMin, yBottom, z1, gMaxU, gMaxV);
                t.addVertexWithUV(xHalfMin, yTop, z1, gMaxU, gMinV);
            }

            if (!connXPos && !disconnected) {
                t.addVertexWithUV(xHalfMax, yTop, z1, gMaxU, gMinV);
                t.addVertexWithUV(xHalfMax, yBottom, z1, gMaxU, gMaxV);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMin, gHalf7U, gMaxV);
                t.addVertexWithUV(xHalfMax, yTop, zHalfMin, gHalf7U, gMinV);
            } else {
                t.addVertexWithUV(xHalfMax, yTop, z1, gMaxU, gMinV);
                t.addVertexWithUV(xHalfMax, yBottom, z1, gMaxU, gMaxV);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMax, gHalf9U, gMaxV);
                t.addVertexWithUV(xHalfMax, yTop, zHalfMax, gHalf9U, gMinV);
            }

            if (drawTop) {
                t.addVertexWithUV(xHalfMax, yTop, zHalfMax, topU9, topV9);
                t.addVertexWithUV(xHalfMin, yTop, zHalfMax, topU7, topV9);
                t.addVertexWithUV(xHalfMin, yTop, z1, topU7, topMaxV);
                t.addVertexWithUV(xHalfMax, yTop, z1, topU9, topMaxV);
            }
            if (drawBottom) {
                t.addVertexWithUV(xHalfMin, yBottom, zHalfMax, topU7, topV9);
                t.addVertexWithUV(xHalfMax, yBottom, zHalfMax, topU9, topV9);
                t.addVertexWithUV(xHalfMax, yBottom, z1, topU9, topMaxV);
                t.addVertexWithUV(xHalfMin, yBottom, z1, topU7, topMaxV);
            }
        } else if (!connZPos && !connXPos && !connXNeg) {
            t.addVertexWithUV(xHalfMin, yTop, zHalfMax, gHalf7Uz, gMinVz);
            t.addVertexWithUV(xHalfMin, yBottom, zHalfMax, gHalf7Uz, gMaxVz);
            t.addVertexWithUV(xHalfMax, yBottom, zHalfMax, gHalf9Uz, gMaxVz);
            t.addVertexWithUV(xHalfMax, yTop, zHalfMax, gHalf9Uz, gMinVz);
        }

        if (drawTop) {
            t.addVertexWithUV(xHalfMax, yTop, zHalfMin, topU9, topV7);
            t.addVertexWithUV(xHalfMin, yTop, zHalfMin, topU7, topV7);
            t.addVertexWithUV(xHalfMin, yTop, zHalfMax, topU7, topV9);
            t.addVertexWithUV(xHalfMax, yTop, zHalfMax, topU9, topV9);
        }
        if (drawBottom) {
            t.addVertexWithUV(xHalfMin, yBottom, zHalfMin, topU7, topV7);
            t.addVertexWithUV(xHalfMax, yBottom, zHalfMin, topU9, topV7);
            t.addVertexWithUV(xHalfMax, yBottom, zHalfMax, topU9, topV9);
            t.addVertexWithUV(xHalfMin, yBottom, zHalfMax, topU7, topV9);
        }
        if (disconnected) {
            t.addVertexWithUV(x0, yTop, zHalfMin, gHalf7U, gMinV);
            t.addVertexWithUV(x0, yBottom, zHalfMin, gHalf7U, gMaxV);
            t.addVertexWithUV(x0, yBottom, zHalfMax, gHalf9U, gMaxV);
            t.addVertexWithUV(x0, yTop, zHalfMax, gHalf9U, gMinV);
            t.addVertexWithUV(x1, yTop, zHalfMax, gHalf7U, gMinV);
            t.addVertexWithUV(x1, yBottom, zHalfMax, gHalf7U, gMaxV);
            t.addVertexWithUV(x1, yBottom, zHalfMin, gHalf9U, gMaxV);
            t.addVertexWithUV(x1, yTop, zHalfMin, gHalf9U, gMinV);
            t.addVertexWithUV(xHalfMax, yTop, z0, gHalf9Uz, gMinVz);
            t.addVertexWithUV(xHalfMax, yBottom, z0, gHalf9Uz, gMaxVz);
            t.addVertexWithUV(xHalfMin, yBottom, z0, gHalf7Uz, gMaxVz);
            t.addVertexWithUV(xHalfMin, yTop, z0, gHalf7Uz, gMinVz);
            t.addVertexWithUV(xHalfMin, yTop, z1, gHalf7Uz, gMinVz);
            t.addVertexWithUV(xHalfMin, yBottom, z1, gHalf7Uz, gMaxVz);
            t.addVertexWithUV(xHalfMax, yBottom, z1, gHalf9Uz, gMaxVz);
            t.addVertexWithUV(xHalfMax, yTop, z1, gHalf9Uz, gMinVz);
        }
        return true;
    }

    private static boolean connects(Block block, boolean stained, Block neighbour) {
        return stained ? ((BlockStainedGlassPane) block).canPaneConnectToBlock(neighbour) : ((BlockPane) block).canPaneConnectToBlock(neighbour);
    }
}
