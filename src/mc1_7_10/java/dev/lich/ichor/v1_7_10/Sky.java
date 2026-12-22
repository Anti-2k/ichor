package dev.lich.ichor.v1_7_10;

import dev.lich.ichor.patch.CustomSky;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** Minecraft 1.7.10's custom skies ({@link CustomSky}): resources, and state as the game sets it. */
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
                GL11.glEnable(GL11.GL_BLEND);
                OpenGlHelper.glBlendFunc(source, destination, 1, 0);
            } else {
                GL11.glDisable(GL11.GL_BLEND);
            }
        }

        @Override
        public void alphaTest(boolean on) {
            if (on) {
                GL11.glEnable(GL11.GL_ALPHA_TEST);
            } else {
                GL11.glDisable(GL11.GL_ALPHA_TEST);
            }
        }

        @Override
        public void color(float r, float g, float b, float a) {
            GL11.glColor4f(r, g, b, a);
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
        int dimension = world.provider.dimensionId;
        if (CustomSky.has(dimension)) {
            CustomSky.render(dimension, world.getWorldTime(), partialTicks, world.getCelestialAngle(partialTicks),
                    world.getRainStrength(partialTicks), world.getWeightedThunderStrength(partialTicks),
                    Minecraft.getMinecraft().renderViewEntity.posY, GL);
        }
    }
}
