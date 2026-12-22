package dev.lich.ichor.v1_7_10.pack;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.pack.CustomColors;
import dev.lich.ichor.pack.PackFiles;
import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.v1_7_10.Packs;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.particle.EntityAuraFX;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.particle.EntityRainFX;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.init.Blocks;
import net.minecraft.potion.Potion;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Vec3;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;

import java.io.IOException;
import java.io.InputStream;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Random;

/**
 * 1.7.10's custom colours ({@link CustomColors}), as OptiFine on 1.7.10 applies them: block colours in the game's block
 * renderers ({@code RenderBlocksMixin}) and the mod's mesher, water, the sky and fog ({@code RenderGlobalMixin},
 * {@code EntityRendererMixin}), the lightmap, particles and the text colour codes.
 */
public final class Colors {
    private static final Random RANDOM = new Random();
    /** The game's own text colours, per font, from before the packs changed them. */
    private static final Map<FontRenderer, int[]> FONT_COLORS = new IdentityHashMap<>();
    private static final float[] RGB = new float[3];

    private Colors() {
    }

    /** Reads the packs' custom colours; on every resource reload and when the setting changes. */
    public static void reload(IResourceManager resources) {
        CustomColors.load(new CustomColors.Host() {
            @Override
            public boolean rules189() {
                return false;
            }

            @Override
            public InputStream open(String path) throws IOException {
                try {
                    return resources.getResource(new ResourceLocation(path)).getInputStream();
                } catch (IOException | RuntimeException e) {
                    return null;
                }
            }

            @Override
            public PackFiles files() {
                return Packs.files();
            }

            @Override
            public dev.lich.ichor.pack.Ctm.MatchBlock[] parseBlocks(String value) {
                return null;
            }

            @Override
            public int blockId(String name) {
                Block block = Block.getBlockFromName(name);
                return block == null ? -1 : Block.getIdFromBlock(block);
            }
        }, Options.CUSTOM_COLORS.on());
        fonts();
    }

    /** The text colour codes of the game's fonts as the packs set them. */
    private static void fonts() {
        Minecraft mc = Minecraft.getMinecraft();
        int[] codes = CustomColors.get().on ? CustomColors.get().textCodes : null;
        for (FontRenderer font : new FontRenderer[]{mc.fontRenderer, mc.standardGalacticFontRenderer}) {
            if (font == null) {
                continue;
            }
            int[] original = FONT_COLORS.computeIfAbsent(font, f -> f.colorCode.clone());
            for (int i = 0; i < 32; i++) {
                font.colorCode[i] = codes != null && codes[i] >= 0 ? codes[i] : original[i];
            }
        }
        dev.lich.ichor.patch.SignText.fontsChanged();
    }

    // Block colours

    /** A block's colour, in place of {@code block.colorMultiplier} for the chunks' blocks. */
    public static int block(Block block, IBlockAccess world, int x, int y, int z) {
        CustomColors colors = CustomColors.get();
        if (colors.defaultBlockColors()) {
            return block.colorMultiplier(world, x, y, z);
        }
        boolean smoothBiomes = Settings.smoothBiomes();
        CustomColors.Colormap palette = colors.palette(Block.getIdFromBlock(block), world.getBlockMetadata(x, y, z));
        if (palette != null) {
            return smoothBiomes ? smooth(colors, palette, palette, 0, 0, block, world, x, y, z) : lookup(palette, world, x, y, z);
        }
        CustomColors.Colormap map;
        CustomColors.Colormap swamp;
        int type;
        int meta = 0;
        boolean swampColors = Settings.swampColors();
        if (block == Blocks.grass || block == Blocks.tallgrass) {
            type = 1;
            map = colors.grass;
            swamp = swampColors ? colors.swampGrass : map;
        } else if (block == Blocks.leaves) {
            type = 2;
            meta = world.getBlockMetadata(x, y, z);
            if ((meta & 3) == 1) {
                map = colors.pine;
                swamp = null;
            } else if ((meta & 3) == 2) {
                map = colors.birch;
                swamp = null;
            } else {
                map = colors.foliage;
                swamp = swampColors ? colors.swampFoliage : map;
            }
        } else if (block == Blocks.vine) {
            type = 2;
            map = colors.foliage;
            swamp = swampColors ? colors.swampFoliage : map;
        } else {
            return block.colorMultiplier(world, x, y, z);
        }
        if (smoothBiomes) {
            return smooth(colors, map, swamp, type, meta, block, world, x, y, z);
        }
        if (swamp != map && world.getBiomeGenForCoords(x, z) == BiomeGenBase.swampland) {
            map = swamp;
        }
        return map != null ? lookup(map, world, x, y, z) : block.colorMultiplier(world, x, y, z);
    }

    /** The 3x3 average, each column with its own map (swamps') and the game's colour where there's no map. */
    private static int smooth(CustomColors colors, CustomColors.Colormap map, CustomColors.Colormap swamp, int type, int meta,
                              Block block, IBlockAccess world, int x, int y, int z) {
        int r = 0;
        int g = 0;
        int b = 0;
        for (int i = x - 1; i <= x + 1; i++) {
            for (int k = z - 1; k <= z + 1; k++) {
                BiomeGenBase biome = world.getBiomeGenForCoords(i, k);
                CustomColors.Colormap m = swamp != map && biome == BiomeGenBase.swampland ? swamp : map;
                int color;
                if (m != null) {
                    color = m.lookup1710(biome.getFloatTemperature(i, y, k), biome.rainfall);
                } else if (type == 1) {
                    // The sample's biome is asked for the colour at the block in the middle.
                    color = biome.getBiomeGrassColor(x, y, z);
                } else if (type == 2) {
                    color = (meta & 3) == 1 ? 0x619961 : (meta & 3) == 2 ? 0x80A755 : biome.getBiomeFoliageColor(x, y, z);
                } else {
                    color = block.colorMultiplier(world, i, y, k);
                }
                r += color >> 16 & 255;
                g += color >> 8 & 255;
                b += color & 255;
            }
        }
        return CustomColors.average(r, g, b, 9);
    }

    /** The map's colour for the climate at x, y, z. */
    private static int lookup(CustomColors.Colormap map, IBlockAccess world, int x, int y, int z) {
        BiomeGenBase biome = world.getBiomeGenForCoords(x, z);
        return map.lookup1710(biome.getFloatTemperature(x, y, z), biome.rainfall);
    }

    /** The average over (2n+1)^2 columns around x, z. */
    private static int smoothLookup(CustomColors.Colormap map, IBlockAccess world, double x, double y, double z, int n) {
        int bx = MathHelper.floor_double(x);
        int by = MathHelper.floor_double(y);
        int bz = MathHelper.floor_double(z);
        int r = 0;
        int g = 0;
        int b = 0;
        for (int i = bx - n; i <= bx + n; i++) {
            for (int k = bz - n; k <= bz + n; k++) {
                int color = lookup(map, world, i, by, k);
                r += color >> 16 & 255;
                g += color >> 8 & 255;
                b += color & 255;
            }
        }
        int count = (2 * n + 1) * (2 * n + 1);
        return CustomColors.average(r, g, b, count);
    }

    /** Water's colour from water.png, smoothed over 3x3 with Smooth Biomes. */
    public static int fluid(Block block, IBlockAccess world, int x, int y, int z) {
        CustomColors.Colormap water = CustomColors.get().water;
        if (water == null || block.getMaterial() != Material.water) {
            return block.colorMultiplier(world, x, y, z);
        }
        return Settings.smoothBiomes() ? smoothLookup(water, world, x, y, z, 1) : lookup(water, world, x, y, z);
    }

    /** The water surface in a cauldron: the game draws it in the cauldron's colour (white), a pack in the water's. */
    public static void cauldronWater(IBlockAccess world, int x, int y, int z) {
        if (CustomColors.get().water != null) {
            int color = fluid(Blocks.water, world, x, y, z);
            Tessellator.instance.setColorOpaque_F((color >> 16 & 255) / 255.0f, (color >> 8 & 255) / 255.0f, (color & 255) / 255.0f);
        }
    }

    /** Pumpkin and melon stems from stem.png, by their growth. */
    public static int stem(int game, IBlockAccess world, int x, int y, int z) {
        CustomColors.Colormap stem = CustomColors.get().stem;
        return stem == null ? game : stem.get(world.getBlockMetadata(x, y, z));
    }

    public static int lilypad(int game) {
        int lilypad = CustomColors.get().lilypad;
        return lilypad >= 0 ? lilypad : game;
    }

    /** Redstone wire from redstone.png by its power, where the game sets its colour (not the white of the overlays). */
    public static void redstoneWire(Tessellator tessellator, float r, float g, float b, IBlockAccess world, int x, int y, int z) {
        CustomColors.Colormap redstone = CustomColors.get().redstone;
        if (redstone != null && !(r == 1.0f && g == 1.0f && b == 1.0f)) {
            int color = redstone.get(world.getBlockMetadata(x, y, z));
            tessellator.setColorOpaque_F((color >> 16 & 255) / 255.0f, (color >> 8 & 255) / 255.0f, (color & 255) / 255.0f);
        } else {
            tessellator.setColorOpaque_F(r, g, b);
        }
    }

    // Sky, fog, lightmap

    /** The sky's colour ({@code renderSky}), from sky0.png in the overworld. */
    public static Vec3 sky(Vec3 game, World world) {
        CustomColors colors = CustomColors.get();
        EntityLivingBase view = Minecraft.getMinecraft().renderViewEntity;
        if (colors.sky == null || view == null || world.provider.dimensionId != 0) {
            return game;
        }
        int color = smoothLookup(colors.sky, world, view.posX, view.posY + 1.0, view.posZ, 5);
        RGB[0] = (float) game.xCoord;
        RGB[1] = (float) game.yCoord;
        RGB[2] = (float) game.zCoord;
        CustomColors.skyColor(color, RGB);
        return Vec3.createVectorHelper(RGB[0], RGB[1], RGB[2]);
    }

    /** The sky colour the fog blends towards: the custom sky's in the overworld, sky.end in the End. */
    public static Vec3 fogSky(Vec3 game, World world) {
        int dimension = world.provider.dimensionId;
        if (dimension == 1) {
            float[] end = CustomColors.get().skyEnd;
            return end == null ? game : Vec3.createVectorHelper(end[0], end[1], end[2]);
        }
        return sky(game, world);
    }

    /** The fog's colour before the game's changes to it: fog0.png, fog.nether, fog.end. */
    public static Vec3 fog(Vec3 game, World world) {
        CustomColors colors = CustomColors.get();
        int dimension = world.provider.dimensionId;
        float[] fixed = dimension == -1 ? colors.fogNether : dimension == 1 ? colors.fogEnd : null;
        if (fixed != null) {
            return Vec3.createVectorHelper(fixed[0], fixed[1], fixed[2]);
        }
        EntityLivingBase view = Minecraft.getMinecraft().renderViewEntity;
        if (dimension != 0 || colors.fog == null || view == null) {
            return game;
        }
        int color = smoothLookup(colors.fog, world, view.posX, view.posY + 1.0, view.posZ, 5);
        RGB[0] = (float) game.xCoord;
        RGB[1] = (float) game.yCoord;
        RGB[2] = (float) game.zCoord;
        CustomColors.fogColor(color, RGB);
        return Vec3.createVectorHelper(RGB[0], RGB[1], RGB[2]);
    }

    /**
     * The fog colour with the camera in water, from underwater.png, or null for the game's; where {@code updateFogColor}
     * has just set the game's (not in the clouds).
     */
    public static float[] underwater(World world, float partialTicks, boolean cloudFog) {
        CustomColors.Colormap map = CustomColors.get().underwater;
        EntityLivingBase view = Minecraft.getMinecraft().renderViewEntity;
        if (map == null || view == null || cloudFog
                || ActiveRenderInfo.getBlockAtEntityViewpoint(world, view, partialTicks).getMaterial() != Material.water) {
            return null;
        }
        int color = smoothLookup(map, world, view.posX, view.posY + 1.0, view.posZ, 5);
        return new float[]{(color >> 16 & 255) / 255.0f, (color >> 8 & 255) / 255.0f, (color & 255) / 255.0f};
    }

    /** The lightmap from the pack's lightmap image of this dimension into {@code out}, or false for the game's. */
    public static boolean lightmap(World world, float torchFlicker, int[] out) {
        if (world == null) {
            return false;
        }
        CustomColors.Lightmaps maps = CustomColors.get().lightmaps.get(world.provider.dimensionId);
        if (maps == null) {
            return false;
        }
        Minecraft mc = Minecraft.getMinecraft();
        boolean nightVision = mc.thePlayer != null && mc.thePlayer.isPotionActive(Potion.nightVision);
        return maps.normal().compute(world.getSunBrightness(1.0f), world.lastLightningBolt > 0, torchFlicker,
                mc.gameSettings.gammaSetting, nightVision, out);
    }

    // Particles

    /** {@code RenderGlobal.doSpawnParticle}'s particle coloured by its name. */
    public static void particle(String name, EntityFX particle, double x, double y, double z) {
        if (particle == null) {
            return;
        }
        CustomColors colors = CustomColors.get();
        switch (name) {
            case "bubble", "splash" -> water(colors, particle, x, y, z);
            case "portal" -> {
                if (colors.particlePortal >= 0) {
                    color(particle, colors.particlePortal);
                }
            }
            case "townaura" -> {
                if (colors.mycelium != null && particle instanceof EntityAuraFX) {
                    color(particle, colors.mycelium.random(RANDOM));
                }
            }
            case "reddust" -> {
                if (colors.redstone != null) {
                    // The wire the particle comes from.
                    World world = Minecraft.getMinecraft().theWorld;
                    int meta = world == null ? 15 : world.getBlockMetadata(MathHelper.floor_double(x), MathHelper.floor_double(y),
                            MathHelper.floor_double(z));
                    color(particle, colors.redstone.get(meta));
                }
            }
            default -> {
            }
        }
    }

    /** {@code addRainParticles}' particles: a rain drop ({@code EntityRainFX}) in the water's colour, smoke as it is. */
    public static EntityFX rain(EntityFX particle) {
        if (particle instanceof EntityRainFX) {
            water(CustomColors.get(), particle, particle.posX, particle.posY, particle.posZ);
        }
        return particle;
    }

    private static void water(CustomColors colors, EntityFX particle, double x, double y, double z) {
        World world = Minecraft.getMinecraft().theWorld;
        if (colors.water == null || world == null) {
            return;
        }
        int color = fluid(Blocks.water, world, (int) x, (int) y, (int) z);
        float r = (color >> 16 & 255) / 255.0f;
        float g = (color >> 8 & 255) / 255.0f;
        float b = (color & 255) / 255.0f;
        if (colors.particleWater >= 0) {
            r *= (colors.particleWater >> 16 & 255) / 255.0f;
            g *= (colors.particleWater >> 8 & 255) / 255.0f;
            b *= (colors.particleWater & 255) / 255.0f;
        }
        particle.setRBGColorF(r, g, b);
    }

    private static void color(EntityFX particle, int color) {
        particle.setRBGColorF((color >> 16 & 255) / 255.0f, (color >> 8 & 255) / 255.0f, (color & 255) / 255.0f);
    }
}
