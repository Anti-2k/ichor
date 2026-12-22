package dev.lich.ichor.v1_8_9;

import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;

/** Helpers for patches that leave out something the game draws through the Tessellator. */
public final class Draws {
    private Draws() {
    }

    /** Ends the Tessellator's shape without drawing it, so the next one can begin. */
    public static void discard(Tessellator tessellator) {
        WorldRenderer buffer = tessellator.getWorldRenderer();
        buffer.finishDrawing();
        buffer.reset();
    }
}
