package dev.lich.ichor.v1_8_9.pack;

import dev.lich.ichor.pack.CtmDefaults;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.data.AnimationMetadataSection;

import java.awt.image.BufferedImage;
import java.io.IOException;

/**
 * A sprite of the block atlas that a resource pack's rules add, named by its path (slashes and all). The built-in
 * connected textures' tiles load their vanilla texture and are made from it here ({@link CtmDefaults}).
 */
public final class PackSprite extends TextureAtlasSprite {
    public PackSprite(String name) {
        super(name);
    }

    @Override
    public void loadSprite(BufferedImage[] images, AnimationMetadataSection animation) throws IOException {
        if (images.length > 0 && images[0] != null && CtmDefaults.base(getIconName()) != null) {
            images[0] = CtmDefaults.generate(images[0], getIconName());
        }
        super.loadSprite(images, animation);
    }
}
