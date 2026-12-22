package dev.lich.ichor.v1_7_10;

import dev.lich.api.entrypoint.PreLaunchEntrypoint;
import dev.lich.ichor.Ichor;
import dev.lich.ichor.v1_7_10.chunk.BoundsRedirect;
import dev.lich.ichor.v1_7_10.chunk.TessellatorRedirect;
import net.minecraft.launchwrapper.Launch;

/**
 * Minecraft 1.7.10's part of the start: the per-thread Tessellator and block bounds the chunk builder threads need
 * ({@link TessellatorRedirect}, {@link BoundsRedirect}), unless OptiFine is there (then none of the game patches apply).
 */
public final class PreLaunch implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        if (Ichor.optiFine() == null) {
            // Its own classes (the visitors) load while it transforms, so nothing may transform them.
            Launch.classLoader.addTransformerExclusion(TessellatorRedirect.class.getName());
            Launch.classLoader.registerTransformer(TessellatorRedirect.class.getName());
            Launch.classLoader.addTransformerExclusion(BoundsRedirect.class.getName());
            Launch.classLoader.registerTransformer(BoundsRedirect.class.getName());
        }
    }
}
