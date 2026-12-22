package dev.lich.ichor.v1_8_9.pack;

import net.minecraft.util.ResourceLocation;

/**
 * The texture the game binds, as resource packs' OptiFine formats swap it ({@code TextureManagerMixin} on
 * {@code bindTexture}): random entity textures first, then custom GUIs, as OptiFine does, then emissive textures.
 */
public final class Binds {
    private Binds() {
    }

    public static ResourceLocation bind(ResourceLocation location) {
        return Emissive.bind(Guis.texture(RandomMobs.texture(location)));
    }
}
