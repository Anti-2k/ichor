package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.shaderpack.GameTextures;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The game's textures for shader packs: where the resource packs' normal and specular maps of each would be. */
final class ShaderTextures {
    private static final String PNG = ".png";

    private ShaderTextures() {
    }

    static GameTextures.Maps maps(int id) {
        TextureManager textures = Minecraft.getMinecraft().getTextureManager();
        for (Object o : textures.mapTextureObjects.entrySet()) {
            Map.Entry<?, ?> entry = (Map.Entry<?, ?>) o;
            ITextureObject texture = (ITextureObject) entry.getValue();
            if (texture.getGlTextureId() != id) {
                continue;
            }
            if (texture instanceof TextureMap) {
                return atlas((TextureMap) texture);
            }
            ResourceLocation location = (ResourceLocation) entry.getKey();
            return location.getResourcePath().endsWith(PNG)
                    ? new GameTextures.Maps(false, List.of(part(location, 0, 0, 0, 0, 0))) : null;
        }
        return null;
    }

    static int texture(String location) {
        ITextureObject texture = Minecraft.getMinecraft().getTextureManager().getTexture(new ResourceLocation(location));
        return texture == null ? 0 : texture.getGlTextureId();
    }

    private static GameTextures.Maps atlas(TextureMap map) {
        List<GameTextures.Part> parts = new ArrayList<>();
        for (Object o : map.mapUploadedSprites.values()) {
            TextureAtlasSprite sprite = (TextureAtlasSprite) o;
            // With anisotropic filtering the game puts 8 texels of a sprite's other side around it.
            int border = sprite.useAnisotropicFiltering ? 8 : 0;
            ResourceLocation location = map.completeResourceLocation(new ResourceLocation(sprite.getIconName()), 0);
            if (location.getResourcePath().endsWith(PNG)) {
                parts.add(part(location, sprite.getOriginX(), sprite.getOriginY(), sprite.width, sprite.height, border));
            }
        }
        return new GameTextures.Maps(true, parts);
    }

    private static GameTextures.Part part(ResourceLocation location, int x, int y, int width, int height, int border) {
        return new GameTextures.Part(x, y, width, height, border, file(location, "_n"), file(location, "_s"));
    }

    private static GameTextures.File file(ResourceLocation location, String suffix) {
        IResourceManager resources = Minecraft.getMinecraft().getResourceManager();
        String path = location.getResourcePath();
        ResourceLocation map = new ResourceLocation(location.getResourceDomain(), path.substring(0, path.length() - PNG.length()) + suffix + PNG);
        return () -> resources.getResource(map).getInputStream();
    }
}
