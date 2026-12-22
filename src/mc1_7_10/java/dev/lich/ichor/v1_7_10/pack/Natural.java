package dev.lich.ichor.v1_7_10.pack;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.pack.NaturalTextures;
import dev.lich.ichor.pack.PackFiles;
import dev.lich.ichor.v1_7_10.Packs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Natural Textures ({@link NaturalTextures}) as OptiFine on 1.7.10 has them, by sprite of the block atlas; read on
 * every resource reload and when the setting changes. Applied in RenderBlocks' renderFace* ({@code RenderBlocksMixin})
 * and the mod's mesher, as the faces' uvRotate and flipTexture.
 */
public final class Natural {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static volatile Map<Object, NaturalTextures.Natural> table = Map.of();

    private Natural() {
    }

    /** How a sprite may change, or null. */
    public static NaturalTextures.Natural of(Object sprite) {
        Map<Object, NaturalTextures.Natural> map = table;
        return map.isEmpty() ? null : map.get(sprite);
    }

    /**
     * At the start of {@code renderFace*}: the face's uvRotate (if the game left it 0) and flipTexture set for the icon
     * at this block; whether they were, so {@link #end} puts them back after the face.
     */
    public static boolean begin(RenderBlocks renderer, Object icon, int x, int y, int z, int side) {
        NaturalTextures.Natural natural = of(icon);
        if (natural == null) {
            return false;
        }
        int rotation = switch (side) {
            case 0 -> renderer.uvRotateBottom;
            case 1 -> renderer.uvRotateTop;
            case 2 -> renderer.uvRotateEast;
            case 3 -> renderer.uvRotateWest;
            case 4 -> renderer.uvRotateNorth;
            default -> renderer.uvRotateSouth;
        };
        if (rotation != 0) {
            return false;
        }
        int variant = NaturalTextures.variant(natural, x, y, z, side, false);
        set(renderer, side, variant & 3);
        if (natural.flip()) {
            renderer.flipTexture = (variant & 4) != 0;
        }
        return true;
    }

    public static void end(RenderBlocks renderer, int side) {
        set(renderer, side, 0);
        renderer.flipTexture = false;
    }

    private static void set(RenderBlocks renderer, int side, int rotate) {
        switch (side) {
            case 0 -> renderer.uvRotateBottom = rotate;
            case 1 -> renderer.uvRotateTop = rotate;
            case 2 -> renderer.uvRotateEast = rotate;
            case 3 -> renderer.uvRotateWest = rotate;
            case 4 -> renderer.uvRotateNorth = rotate;
            default -> renderer.uvRotateSouth = rotate;
        }
    }

    public static void reload(IResourceManager resources) {
        Map<Object, NaturalTextures.Natural> map = new IdentityHashMap<>();
        try {
            if (Options.NATURAL_TEXTURES.on()) {
                read(resources, map);
            }
        } catch (RuntimeException e) {
            LOG.error("Ichor: can't read natural textures", e);
            map.clear();
        }
        table = map;
    }

    private static void read(IResourceManager resources, Map<Object, NaturalTextures.Natural> map) {
        TextureMap atlas = (TextureMap) Minecraft.getMinecraft().getTextureManager().getTexture(TextureMap.locationBlocksTexture);
        if (atlas == null) {
            return;
        }
        PackFiles files = Packs.files();
        Map<String, NaturalTextures.Natural> names;
        boolean defaults;
        String text = null;
        try (InputStream in = resources.getResource(new ResourceLocation("optifine/natural.properties")).getInputStream()) {
            text = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        } catch (Exception e) {
            // The built-in list then.
        }
        if (text != null) {
            names = NaturalTextures.parse(text);
            defaults = false;
        } else {
            names = NaturalTextures.defaults(NaturalTextures.DEFAULTS_1_7_10);
            defaults = true;
        }
        for (Map.Entry<String, NaturalTextures.Natural> entry : names.entrySet()) {
            String name = entry.getKey();
            if (defaults && files.has("textures/blocks/" + name + ".png")) {
                // A texture a pack replaces is left out.
                continue;
            }
            TextureAtlasSprite sprite = (TextureAtlasSprite) atlas.mapUploadedSprites.get(name);
            if (sprite == null) {
                LOG.warn("Ichor: natural textures: no texture {}", name);
                continue;
            }
            map.put(sprite, entry.getValue());
        }
    }
}
