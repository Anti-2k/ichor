package dev.lich.ichor.v1_8_9;

import dev.lich.ichor.patch.SpriteImages;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;

import java.io.IOException;
import java.util.Map;

/** An atlas' sprite images started on worker threads ({@link SpriteImages}) once its sprites are registered. */
public final class SpriteLoads {
    private SpriteLoads() {
    }

    /** {@code TextureMap.loadTextureAtlas}' first image of each sprite, at the location its loop opens. */
    public static void prefetch(TextureMap map, Map<String, TextureAtlasSprite> sprites, IResourceManager resources) {
        SpriteImages.start();
        boolean first = true;
        for (TextureAtlasSprite sprite : sprites.values()) {
            ResourceLocation location = map.completeResourceLocation(new ResourceLocation(sprite.getIconName()), 0);
            if (first) {
                first = false;
                warm(resources, location);
            }
            SpriteImages.prefetch(location, () -> resources.getResource(location).getInputStream());
        }
    }

    /**
     * Opens one resource here first: a zipped resource pack opens its file when first asked, and not under a lock, so
     * the workers' first reads would open it several times.
     */
    private static void warm(IResourceManager resources, ResourceLocation location) {
        try {
            resources.getResource(location).getInputStream().close();
        } catch (IOException | RuntimeException ignored) {
            // The game's own read reports it.
        }
    }
}
