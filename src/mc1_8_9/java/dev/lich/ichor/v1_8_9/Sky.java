package dev.lich.ichor.v1_8_9;

import dev.lich.ichor.patch.CustomSky;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** Minecraft 1.8.9's custom skies ({@link CustomSky}): resources, and state through {@code GlStateManager}. */
public final class Sky {
    private static final Map<String, ResourceLocation> TEXTURES = new HashMap<>();
    private static final CustomSky.Gl GL = new CustomSky.Gl() {
        @Override
        public void bindTexture(String path) {
            Minecraft.getMinecraft().getTextureManager().bindTexture(TEXTURES.computeIfAbsent(path, ResourceLocation::new));
        }

        @Override
        public void blend(boolean on, int source, int destination) {
            if (on) {
                GlStateManager.enableBlend();
                GlStateManager.tryBlendFuncSeparate(source, destination, 1, 0);
            } else {
                GlStateManager.disableBlend();
            }
        }

        @Override
        public void alphaTest(boolean on) {
            if (on) {
                GlStateManager.enableAlpha();
            } else {
                GlStateManager.disableAlpha();
            }
        }

        @Override
        public void color(float r, float g, float b, float a) {
            GlStateManager.color(r, g, b, a);
        }
    };

    private Sky() {
    }

    static void reload(IResourceManager resources) {
        CustomSky.reload(path -> {
            try {
                return resources.getResource(new ResourceLocation(path)).getInputStream();
            } catch (IOException e) {
                return null;
            }
        });
    }

    /** In {@code renderSky}, where the game turns to the sun's angle. */
    public static void custom(WorldClient world, float partialTicks) {
        int dimension = world.provider.getDimensionId();
        if (CustomSky.has(dimension)) {
            CustomSky.render(dimension, world.getWorldTime(), partialTicks, world.getCelestialAngle(partialTicks),
                    world.getRainStrength(partialTicks), world.getThunderStrength(partialTicks),
                    Minecraft.getMinecraft().getRenderViewEntity().posY, GL);
        }
    }
}
