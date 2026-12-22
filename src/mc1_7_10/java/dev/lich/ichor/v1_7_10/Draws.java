package dev.lich.ichor.v1_7_10;

import net.minecraft.client.renderer.Tessellator;

/** Helpers for patches that leave out something the game draws through the Tessellator. */
public final class Draws {
    private Draws() {
    }

    /** Ends the Tessellator's shape without drawing it, so the next one can begin; the vertex count draw would return. */
    public static int discard(Tessellator tessellator) {
        tessellator.isDrawing = false;
        tessellator.reset();
        return 0;
    }
}
