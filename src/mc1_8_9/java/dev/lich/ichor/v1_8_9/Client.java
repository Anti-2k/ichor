package dev.lich.ichor.v1_8_9;

import dev.lich.api.entrypoint.ClientEntrypoint;
import dev.lich.ichor.options.Options;
import dev.lich.ichor.v1_8_9.pack.Animations;
import dev.lich.ichor.v1_8_9.pack.Cem;
import dev.lich.ichor.v1_8_9.pack.Emissive;
import dev.lich.ichor.v1_8_9.pack.Guis;
import dev.lich.ichor.v1_8_9.pack.Layers;
import dev.lich.ichor.v1_8_9.pack.Loading;
import dev.lich.ichor.v1_8_9.pack.Natural;
import dev.lich.ichor.v1_8_9.pack.Panorama;
import dev.lich.ichor.v1_8_9.pack.RandomMobs;
import dev.lich.ichor.v1_8_9.pack.Colors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.IReloadableResourceManager;

/** Minecraft 1.8.9's start of the game patches: reads what they need from the resources, now and on every reload. */
public final class Client implements ClientEntrypoint {
    @Override
    public void onClientReady() {
        Minecraft mc = Minecraft.getMinecraft();
        MergedOptions.adopt(mc);
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(Clouds::reload);
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(ShaderPacks::reload);
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(Sky::reload);
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(BetterGrass::reload);
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(Colors::reload);
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(Animations::reload);
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(RandomMobs::reload);
        Options.RANDOM_ENTITIES.onChange(() -> RandomMobs.reload(mc.getResourceManager()));
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(Natural::reload);
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(Panorama::reload);
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(Loading::reload);
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(Guis::reload);
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(Layers::reload);
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(Emissive::reload);
        // The block atlas is stitched again with or without the emissive sprites.
        Options.EMISSIVE_TEXTURES.onChange(mc::scheduleResourcesRefresh);
        Options.CUSTOM_ITEMS.onChange(mc::scheduleResourcesRefresh);
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(Cem::reload);
        Options.CUSTOM_ENTITY_MODELS.onChange(() -> Cem.reload(mc.getResourceManager()));
        Options.CUSTOM_GUIS.onChange(() -> Guis.reload(mc.getResourceManager()));
        Options.NATURAL_TEXTURES.onChange(() -> {
            Natural.reload(mc.getResourceManager());
            mc.renderGlobal.loadRenderers();
        });
        Zoom.register();
        // Fullscreen now: out of it and in again, the other way.
        Options.BORDERLESS_FULLSCREEN.onChange(() -> {
            if (mc.isFullScreen()) {
                mc.toggleFullscreen();
                mc.toggleFullscreen();
            }
        });
        // The fonts read their texture again: the pack's HD one, or the game's.
        Options.CUSTOM_FONTS.onChange(() -> {
            mc.fontRendererObj.onResourceManagerReload(mc.getResourceManager());
            mc.standardGalacticFontRenderer.onResourceManagerReload(mc.getResourceManager());
        });
        // Settings that change how blocks look: every section built anew (the leaves' graphics level is set then too).
        Options.TREES.onChange(() -> mc.renderGlobal.loadRenderers());
        Options.LEAVES_CULLING.onChange(() -> mc.renderGlobal.loadRenderers());
        Options.BETTER_GRASS.onChange(() -> mc.renderGlobal.loadRenderers());
        Options.CONNECTED_TEXTURES.onChange(() -> mc.renderGlobal.loadRenderers());
        Options.BETTER_SNOW.onChange(() -> mc.renderGlobal.loadRenderers());
        Options.SMOOTH_BIOMES.onChange(() -> mc.renderGlobal.loadRenderers());
        Options.CUSTOM_COLORS.onChange(() -> {
            Colors.reload(mc.getResourceManager());
            mc.renderGlobal.loadRenderers();
        });
        Options.CHUNK_MESHER.onChange(() -> mc.renderGlobal.loadRenderers());
        Options.FAST_CHESTS.onChange(() -> mc.renderGlobal.loadRenderers());
        // The game finds the sections to draw again only when the camera moves or this is set.
        Options.OCCLUSION_CULLING.onChange(() -> mc.renderGlobal.setDisplayListEntitiesDirty());
        Swamp.applyWater();
        Options.SWAMP_COLORS.onChange(() -> {
            Swamp.applyWater();
            mc.renderGlobal.loadRenderers();
        });
    }
}
