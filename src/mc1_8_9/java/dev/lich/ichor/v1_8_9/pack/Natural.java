package dev.lich.ichor.v1_8_9.pack;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.pack.NaturalTextures;
import dev.lich.ichor.pack.PackFiles;
import dev.lich.ichor.v1_8_9.Packs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.BlockPos;
import net.minecraft.util.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Natural Textures ({@link NaturalTextures}) as OptiFine on 1.8.9 has them, by sprite of the block atlas; read on every
 * resource reload and when the setting changes. Applied to the quads of the models of the chunks' blocks
 * ({@link ConnectedTextures}), where connected textures left a quad as it was.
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

    /** Each quad's turned and mirrored copies, by variant. */
    private static volatile Map<BakedQuad, BakedQuad[]> variants = new ConcurrentHashMap<>();

    /** Whether any texture is natural. */
    public static boolean active() {
        return !table.isEmpty();
    }

    /** A quad of a block's model at {@code pos} turned and mirrored, or the quad itself. */
    public static BakedQuad quad(BakedQuad quad, TextureAtlasSprite sprite, BlockPos pos) {
        NaturalTextures.Natural natural = of(sprite);
        if (natural == null) {
            return quad;
        }
        int variant = NaturalTextures.variant(natural, pos.getX(), pos.getY(), pos.getZ(), quad.getFace().getIndex(), true);
        if (variant == 0) {
            return quad;
        }
        BakedQuad[] made = variants.computeIfAbsent(quad, q -> new BakedQuad[8]);
        BakedQuad result = made[variant];
        if (result == null) {
            result = make(quad, sprite, variant);
            made[variant] = result;
        }
        return result;
    }

    /** The corners' texture coordinates shifted round (a turn) or reversed (mirrored). */
    private static BakedQuad make(BakedQuad quad, TextureAtlasSprite sprite, int variant) {
        int[] data = quad.getVertexData().clone();
        int stride = data.length / 4;
        int rotate = variant & 3;
        boolean flip = (variant & 4) != 0;
        if (!fullSprite(data, stride, sprite)) {
            rotate = 0;
        }
        if (rotate == 0 && !flip) {
            return quad;
        }
        int[] source = quad.getVertexData();
        for (int j = 0; j < 4; j++) {
            int from = flip ? Math.floorMod(3 - rotate - j, 4) : (j + rotate) % 4;
            data[j * stride + 4] = source[from * stride + 4];
            data[j * stride + 5] = source[from * stride + 5];
        }
        return new BakedQuad(data, quad.getTintIndex(), quad.getFace());
    }

    private static boolean fullSprite(int[] data, int stride, TextureAtlasSprite sprite) {
        float du = (sprite.getMaxU() - sprite.getMinU()) / 256.0F;
        float dv = (sprite.getMaxV() - sprite.getMinV()) / 256.0F;
        for (int i = 0; i < 4; i++) {
            float u = Float.intBitsToFloat(data[i * stride + 4]);
            float v = Float.intBitsToFloat(data[i * stride + 5]);
            boolean onU = Math.abs(u - sprite.getMinU()) < du || Math.abs(u - sprite.getMaxU()) < du;
            boolean onV = Math.abs(v - sprite.getMinV()) < dv || Math.abs(v - sprite.getMaxV()) < dv;
            if (!onU || !onV) {
                return false;
            }
        }
        return true;
    }

    public static void reload(IResourceManager resources) {
        variants = new ConcurrentHashMap<>();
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
            names = NaturalTextures.defaults(NaturalTextures.DEFAULTS_1_8_9);
            defaults = true;
        }
        for (Map.Entry<String, NaturalTextures.Natural> entry : names.entrySet()) {
            String name = entry.getKey();
            if (defaults && files.has("textures/blocks/" + name + ".png")) {
                // The built-in list names a texture a pack replaces: none are used then.
                map.clear();
                return;
            }
            TextureAtlasSprite sprite = atlas.mapUploadedSprites.get("minecraft:blocks/" + name);
            if (sprite == null) {
                LOG.warn("Ichor: natural textures: no texture {}", name);
                continue;
            }
            map.put(sprite, entry.getValue());
        }
    }
}
