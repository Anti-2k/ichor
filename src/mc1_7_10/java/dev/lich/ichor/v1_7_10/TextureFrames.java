package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.gl.AnimatedSprites;
import dev.lich.ichor.gl.SpriteFrames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

import java.util.List;

/**
 * The animated sprites' frames for the renderer ({@link SpriteFrames}): handed over when an atlas is stitched, and
 * copied by the GPU when the game uploads one of them (`TextureMapMixin`, `TextureUtilMixin`).
 */
public final class TextureFrames {
    private TextureFrames() {
    }

    /** At the end of `TextureMap.loadTextureAtlas`: every frame of the atlas's animated sprites, mip levels made. */
    public static void stitched(int texture, boolean blockAtlas, List<TextureAtlasSprite> animated) {
        int[] rects = new int[animated.size() * 4];
        int width = 0;
        int height = 0;
        for (int i = 0; i < animated.size(); i++) {
            TextureAtlasSprite sprite = animated.get(i);
            rects[4 * i] = sprite.getOriginX();
            rects[4 * i + 1] = sprite.getOriginY();
            rects[4 * i + 2] = sprite.getIconWidth();
            rects[4 * i + 3] = sprite.getIconHeight();
            // The atlas's size, from a sprite's place in it as texture coordinates.
            if (width == 0 && sprite.getMaxU() > sprite.getMinU() && sprite.getMaxV() > sprite.getMinV()) {
                width = Math.round(sprite.getIconWidth() / (sprite.getMaxU() - sprite.getMinU()));
                height = Math.round(sprite.getIconHeight() / (sprite.getMaxV() - sprite.getMinV()));
            }
        }
        if (width > 0) {
            AnimatedSprites.stitched(texture, blockAtlas, width, height, rects);
        }
        SpriteFrames.begin(texture);
        for (TextureAtlasSprite sprite : animated) {
            for (int i = 0; i < sprite.getFrameCount(); i++) {
                SpriteFrames.frame(sprite.getFrameTextureData(i), sprite.getIconWidth(), sprite.getIconHeight());
            }
        }
        SpriteFrames.end();
    }

    /** At the start of the atlas's texture tick ({@link AnimatedSprites}). */
    public static void tickStarted(int texture) {
        AnimatedSprites.tickStarted(texture);
    }

    /** Whether an animated sprite moves on at this tick: its kind isn't off, and it's shown (Animate Only Visible Textures). */
    public static boolean animate(int texture, TextureAtlasSprite sprite) {
        return dev.lich.ichor.patch.Settings.animate(sprite.getIconName())
                && AnimatedSprites.animate(texture, sprite.getOriginX(), sprite.getOriginY());
    }

    /**
     * `TextureUtil.uploadTextureMipmap`: whether the GPU copies the frame instead. Not with 3D anaglyph, where the
     * game turns each upload's colours first.
     */
    public static boolean upload(int[][] levels, int x, int y, boolean blur, boolean clamp) {
        return !Minecraft.getMinecraft().gameSettings.anaglyph && SpriteFrames.upload(levels, x, y, blur, clamp);
    }
}
