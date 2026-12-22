package dev.lich.ichor.v1_8_9.pack;

import dev.lich.ichor.options.Options;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Emissive textures as OptiFine on 1.8.9 has them: with
 * {@code optifine/emissive.properties} naming a suffix ({@code suffix.emissive=_e}), a texture {@code x_e.png} beside
 * {@code x.png} is drawn over it at full block light.
 * <ul>
 * <li>Block atlas sprites: {@code x_e} is registered with {@code x} ({@code TextureMapMixin}); a block quad with such a
 * sprite gets a copy on the emissive sprite, drawn after the block ({@link Overlays}) into the cutout mipped layer
 * (or the block's own if it isn't solid) at block light 15; an item model is drawn again with only those copies at
 * full lightmap ({@code RenderItemMixin}).</li>
 * <li>Other textures (entities, tile entities): a living entity's model and each of its layers, and each tile entity
 * drawn in the world, are drawn again at full lightmap with every texture bound swapped for its emissive one, or for
 * a transparent one where it has none, if the first draw bound any texture with an emissive one.</li>
 * </ul>
 * Read when the block atlas is loaded, and on every resource reload for the other textures, while Emissive Textures
 * is on. An emissive block quad is lit as flat lighting does (sky light from the side's neighbour), at block
 * light 15.
 */
public final class Emissive {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    /** Bound in the emissive pass for a texture without an emissive one: a transparent pixel. */
    private static final ResourceLocation EMPTY = new ResourceLocation("ichor", "emissive_empty");
    private static volatile String suffix;
    /** The emissive sprite of each block atlas sprite that has one. */
    private static volatile Map<TextureAtlasSprite, TextureAtlasSprite> sprites = Map.of();
    /** While the atlas loads: sprite name to its emissive sprite's name. */
    private static final Map<String, String> registered = new HashMap<>();
    private static final Map<ResourceLocation, ResourceLocation> TEXTURES = new HashMap<>();
    private static final Map<BakedQuad, BakedQuad> ITEM_QUADS = new IdentityHashMap<>();
    private static IResourceManager resources;

    /** The lightmap coordinates last set ({@code OpenGlHelperMixin}): vanilla keeps none (Forge's lastBrightnessX). */
    private static float lightmapX;
    private static float lightmapY;

    private static boolean render;
    private static boolean hasEmissive;
    private static boolean renderEmissive;

    private Emissive() {
    }

    /** {@code OpenGlHelper.setLightmapTextureCoords} was called. */
    public static void lightmap(int unit, float x, float y) {
        if (unit == OpenGlHelper.lightmapTexUnit) {
            lightmapX = x;
            lightmapY = y;
        }
    }

    /** Whether what's drawn now is drawn again with only the emissive textures ({@link #twice}). */
    public static boolean secondPass() {
        return renderEmissive;
    }

    /** Whether a pack has emissive textures and the setting is on. */
    public static boolean active() {
        return suffix != null;
    }

    /** The block atlas starts loading: emissive.properties read anew. */
    public static void atlasStarted(IResourceManager manager, String basePath) {
        if (!basePath.equals("textures")) {
            return;
        }
        resources = manager;
        registered.clear();
        String found = null;
        if (Options.EMISSIVE_TEXTURES.on()) {
            Properties props = new Properties();
            try (InputStream in = manager.getResource(new ResourceLocation("optifine/emissive.properties")).getInputStream()) {
                props.load(in);
                found = props.getProperty("suffix.emissive");
            } catch (Exception e) {
                // No emissive textures.
            }
        }
        suffix = found;
        sprites = Map.of();
        if (found != null) {
            LOG.info("Ichor: emissive textures, suffix {}", found);
        }
    }

    /** A sprite was registered in the block atlas: its emissive one is registered too, if a pack has it. */
    public static void registered(TextureMap map, String basePath, ResourceLocation location) {
        String s = suffix;
        if (s == null || !basePath.equals("textures") || location.getResourcePath().endsWith(s) || resources == null) {
            return;
        }
        ResourceLocation emissive = new ResourceLocation(location.getResourceDomain(), location.getResourcePath() + s);
        try {
            resources.getResource(new ResourceLocation(emissive.getResourceDomain(), "textures/" + emissive.getResourcePath() + ".png"))
                    .getInputStream().close();
        } catch (Exception e) {
            return;
        }
        registered.put(location.toString(), emissive.toString());
        map.registerSprite(emissive);
    }

    /** The block atlas is stitched: the sprites are linked to their emissive ones. */
    public static void stitched(String basePath, Map<String, TextureAtlasSprite> uploaded) {
        if (!basePath.equals("textures")) {
            return;
        }
        Map<TextureAtlasSprite, TextureAtlasSprite> links = new IdentityHashMap<>();
        for (Map.Entry<String, String> entry : registered.entrySet()) {
            TextureAtlasSprite sprite = uploaded.get(entry.getKey());
            TextureAtlasSprite emissive = uploaded.get(entry.getValue());
            if (sprite != null && emissive != null) {
                links.put(sprite, emissive);
            }
        }
        registered.clear();
        sprites = links;
        synchronized (ITEM_QUADS) {
            ITEM_QUADS.clear();
        }
        if (!links.isEmpty()) {
            LOG.info("Ichor: emissive textures: {} sprites", links.size());
        }
    }

    /** The emissive sprite of a block atlas sprite, or null. */
    public static TextureAtlasSprite sprite(TextureAtlasSprite sprite) {
        Map<TextureAtlasSprite, TextureAtlasSprite> map = sprites;
        return map.isEmpty() || sprite == null ? null : map.get(sprite);
    }

    /** Every resource reload: the other textures' emissive ones are looked up anew. */
    public static void reload(IResourceManager manager) {
        resources = manager;
        TEXTURES.clear();
        if (Minecraft.getMinecraft().getTextureManager().getTexture(EMPTY) == null) {
            Minecraft.getMinecraft().getTextureManager().loadTexture(EMPTY, new DynamicTexture(1, 1));
        }
    }

    /** The texture to bind for {@code location} in an entity's or tile entity's draw (see {@link #twice}). */
    public static ResourceLocation bind(ResourceLocation location) {
        if (!render || location == null) {
            return location;
        }
        ITextureObject texture = Minecraft.getMinecraft().getTextureManager().getTexture(location);
        if (texture != null && !(texture instanceof SimpleTexture)) {
            return location;
        }
        ResourceLocation emissive = emissive(location);
        if (!renderEmissive) {
            if (emissive != null) {
                hasEmissive = true;
            }
            return location;
        }
        return emissive != null ? emissive : EMPTY;
    }

    private static ResourceLocation emissive(ResourceLocation location) {
        String s = suffix;
        String path = location.getResourcePath();
        if (s == null || !path.endsWith(".png") || path.endsWith(s + ".png")) {
            return null;
        }
        ResourceLocation cached = TEXTURES.get(location);
        if (cached == null) {
            cached = location;
            ResourceLocation candidate = new ResourceLocation(location.getResourceDomain(), path.substring(0, path.length() - 4) + s + ".png");
            try {
                resources.getResource(candidate).getInputStream().close();
                cached = candidate;
            } catch (Exception e) {
                // None.
            }
            TEXTURES.put(location, cached);
        }
        return cached == location ? null : cached;
    }

    /**
     * Draws an entity's model or layer, or a tile entity, and again at full lightmap with the emissive textures if
     * the first draw bound any texture that has one. Nested draws (an entity in a spawner) keep their own state.
     */
    public static void twice(Runnable draw) {
        if (suffix == null) {
            draw.run();
            return;
        }
        boolean outerRender = render;
        boolean outerHas = hasEmissive;
        boolean outerEmissive = renderEmissive;
        render = true;
        hasEmissive = false;
        renderEmissive = false;
        try {
            draw.run();
            if (hasEmissive) {
                float x = lightmapX;
                float y = lightmapY;
                OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240.0F, y);
                renderEmissive = true;
                try {
                    draw.run();
                } finally {
                    renderEmissive = false;
                    OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, x, y);
                }
            }
        } finally {
            render = outerRender;
            hasEmissive = outerHas;
            renderEmissive = outerEmissive;
        }
    }

    /** After {@code RenderItem} drew an item's model: its emissive quads again at full lightmap. */
    public static void item(RenderItem renderer, IBakedModel model, ItemStack stack) {
        if (sprites.isEmpty()) {
            return;
        }
        List<BakedQuad> quads = new ArrayList<>();
        for (EnumFacing facing : EnumFacing.values()) {
            itemQuads(model.getFaceQuads(facing), quads);
        }
        itemQuads(model.getGeneralQuads(), quads);
        if (quads.isEmpty()) {
            return;
        }
        float x = lightmapX;
        float y = lightmapY;
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240.0F, y);
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer buffer = tessellator.getWorldRenderer();
        buffer.begin(7, DefaultVertexFormats.ITEM);
        renderer.renderQuads(buffer, quads, -1, stack);
        tessellator.draw();
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, x, y);
    }

    private static void itemQuads(List<BakedQuad> from, List<BakedQuad> to) {
        synchronized (ITEM_QUADS) {
            for (BakedQuad quad : from) {
                BakedQuad emissive = ITEM_QUADS.get(quad);
                if (emissive == null) {
                    TextureAtlasSprite sprite = ConnectedTextures.sprite(quad);
                    TextureAtlasSprite em = sprite(sprite);
                    emissive = em == null ? quad : ConnectedTextures.retextured(quad, sprite, em);
                    ITEM_QUADS.put(quad, emissive);
                }
                if (emissive != quad) {
                    to.add(emissive);
                }
            }
        }
    }
}
