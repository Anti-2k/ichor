package dev.lich.ichor.patch;

import dev.lich.ichor.DebugWorld;
import dev.lich.ichor.gl.GL;
import dev.lich.ichor.vk.Renderer;

/**
 * The end of the game's frame, for the renderer: LWJGL 2's {@code Display.update} (Lich's too) doesn't swap the
 * buffers while the window is minimized, so the renderer, which ends a frame at the swap, would go on recording one
 * frame for as long as the window stays down (memory growing all the while, and a long stall when it's submitted).
 * The debug world ({@link DebugWorld}) also runs some of its commands here.
 */
public final class Frames {
    private Frames() {
    }

    /**
     * After the game's {@code Minecraft.updateDisplay}: a frame that wasn't swapped ends too; and the debug world's
     * tasks that can't be scheduled tasks run ({@link DebugWorld#frameEnded}).
     */
    public static void displayUpdated() {
        Renderer renderer = GL.renderer;
        if (renderer != null) {
            renderer.displayUpdated();
        }
        DebugWorld.frameEnded();
    }
}
