package dev.lich.ichor.v1_8_9;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.util.BlockPos;
import net.minecraft.world.World;

import java.lang.ref.WeakReference;

/**
 * Forge's sky colour, blended over the biomes up to 34 blocks around (thousands of biome and temperature lookups).
 * Forge keeps the last one, but notes the position's height as its z, so it blended them again for every one of the
 * several times a frame the colour is asked for. Kept here by everything it depends on, for a second, as the chunks
 * around may have come in since.
 */
public final class SkyBlend {
    private static final long KEPT = 1_000_000_000;

    private static WeakReference<World> world = new WeakReference<>(null);
    private static BlockPos position;
    private static int renderDistance;
    private static boolean fancy;
    private static long until;
    private static int colour;

    private SkyBlend() {
    }

    public static int colour(World in, BlockPos at, Operation<Integer> forge) {
        GameSettings settings = Minecraft.getMinecraft().gameSettings;
        long now = System.nanoTime();
        if (!at.equals(position) || world.get() != in || renderDistance != settings.renderDistanceChunks
                || fancy != settings.fancyGraphics || until - now <= 0) {
            colour = forge.call(in, at);
            world = new WeakReference<>(in);
            position = new BlockPos(at);
            renderDistance = settings.renderDistanceChunks;
            fancy = settings.fancyGraphics;
            until = now + KEPT;
        }
        return colour;
    }
}
