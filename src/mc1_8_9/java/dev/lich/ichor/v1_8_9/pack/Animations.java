package dev.lich.ichor.v1_8_9.pack;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.pack.CustomAnimations;
import dev.lich.ichor.pack.PackFiles;
import dev.lich.ichor.v1_8_9.Packs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;

import java.io.InputStream;

/**
 * Resource packs' custom animations ({@link CustomAnimations}): read on every resource reload, advanced after the
 * game's texture tick ({@code TextureManagerMixin}) while Other Animations is on, copied in with the game's
 * {@code TextureUtil}, so it works on OpenGL too.
 */
public final class Animations {
    private static final Host HOST = new Host();

    private Animations() {
    }

    private static final class Host implements CustomAnimations.Host {
        IResourceManager resources;
        PackFiles files;

        @Override
        public InputStream open(String path) {
            try {
                return resources.getResource(new ResourceLocation(path)).getInputStream();
            } catch (Exception e) {
                return null;
            }
        }

        @Override
        public boolean has(String path) {
            try {
                resources.getResource(new ResourceLocation(path)).getInputStream().close();
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @Override
        public PackFiles files() {
            if (files == null) {
                files = Packs.files();
            }
            return files;
        }

        @Override
        public Object texture(String path) {
            TextureManager textures = Minecraft.getMinecraft().getTextureManager();
            ResourceLocation location = new ResourceLocation(path);
            ITextureObject texture = textures.getTexture(location);
            if (texture == null) {
                texture = new SimpleTexture(location);
                if (!textures.loadTexture(location, texture)) {
                    return null;
                }
            }
            return texture;
        }

        @Override
        public void upload(Object texture, int[] argb, int x, int y, int width, int height) {
            GlStateManager.bindTexture(((ITextureObject) texture).getGlTextureId());
            TextureUtil.uploadTextureMipmap(new int[][]{argb}, width, height, x, y, false, false);
        }
    }

    /** Reads the packs' animations and advances them once, as OptiFine does after a reload. */
    public static void reload(IResourceManager resources) {
        HOST.resources = resources;
        HOST.files = null;
        CustomAnimations.load(HOST);
        HOST.files = null;
        tick();
    }

    /** After the game's texture tick. */
    public static void tick() {
        if (Options.ANIMATE_OTHER.on() && HOST.resources != null) {
            CustomAnimations.tick(HOST);
        }
    }
}
