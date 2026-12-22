package dev.lich.ichor.v1_8_9.pack;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.pack.CustomColors;
import dev.lich.ichor.pack.PackFiles;
import dev.lich.ichor.patch.Settings;
import dev.lich.ichor.v1_8_9.Packs;
import net.minecraft.block.Block;
import net.minecraft.block.BlockRedstoneWire;
import net.minecraft.block.BlockStem;
import net.minecraft.block.material.MapColor;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.item.EntityXPOrb;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.EnumDyeColor;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.Potion;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Vec3;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 1.8.9's custom colours ({@link CustomColors}), as OptiFine on 1.8.9 applies them. Block colours go into the quads of
 * a block's model (wrapped where {@code BlockRendererDispatcherMixin} looks it up, as for connected textures): a quad
 * OptiFine colours gets the colour in its vertices and loses its tint index, so the game's renderer, Forge's and the
 * mod's mesher all multiply it with the light as they would the tint. Then water, the sky and fog, the lightmap,
 * particles, text, potions, spawn eggs, sheep, collars, XP orbs, durability bars and map colours, each where its patch
 * asks.
 */
public final class Colors {
    private static final Random RANDOM = new Random();
    private static final Map<FontRenderer, int[]> FONT_COLORS = new IdentityHashMap<>();
    /** The map colours the game had, by index, saved the first time a pack changed one. */
    private static final Map<Integer, Integer> MAP_COLORS = new java.util.HashMap<>();
    private static final float[] RGB = new float[3];
    private static final CustomColors.Fader SKY_FADER = new CustomColors.Fader();
    private static final CustomColors.Fader FOG_FADER = new CustomColors.Fader();
    private static final CustomColors.Fader UNDERWATER_FADER = new CustomColors.Fader();
    private static final CustomColors.Fader UNDERLAVA_FADER = new CustomColors.Fader();
    private static final int[][] LIGHTMAP_SCRATCH = new int[2][256];

    /** Colorizers of grass and leaves. */
    private static final int GRASS = 0;
    private static final int FOLIAGE = 1;
    private static final int PINE = 2;
    private static final int BIRCH = 3;

    private Colors() {
    }

    /** Reads the packs' custom colours; on every resource reload and when the setting changes. */
    public static void reload(IResourceManager resources) {
        CustomColors.load(new CustomColors.Host() {
            @Override
            public boolean rules189() {
                return true;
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
                return ConnectedTextures.blocks(value);
            }

            @Override
            public int blockId(String name) {
                Block block = Block.getBlockFromName(name);
                return block == null ? -1 : Block.getIdFromBlock(block);
            }
        }, Options.CUSTOM_COLORS.on());
        CustomColors colors = CustomColors.get();
        fonts(colors);
        maps(colors);
        // The game keeps a potion's colour per damage value once it has worked it out.
        net.minecraft.potion.PotionHelper.DATAVALUE_COLORS.clear();
    }

    private static void fonts(CustomColors colors) {
        Minecraft mc = Minecraft.getMinecraft();
        int[] codes = colors.on ? colors.textCodes : null;
        for (FontRenderer font : new FontRenderer[]{mc.fontRendererObj, mc.standardGalacticFontRenderer}) {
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

    /** {@code map.<name>}: the game's map colours (which banners use too) as the pack sets them. */
    private static void maps(CustomColors colors) {
        MAP_COLORS.forEach((index, color) -> MapColor.mapColorArray[index].colorValue = color);
        if (!colors.on) {
            return;
        }
        colors.mapColors.forEach((index, color) -> {
            MapColor map = MapColor.mapColorArray[index];
            if (map != null) {
                MAP_COLORS.putIfAbsent(index, map.colorValue);
                map.colorValue = color;
            }
        });
    }

    // Block colours

    /**
     * The model {@code renderBlock} draws for this block, with the quads OptiFine colours recoloured: the same model if
     * no colour of the packs applies to it.
     */
    public static IBakedModel model(IBakedModel model, IBlockState state, BlockPos pos, IBlockAccess world) {
        CustomColors colors = CustomColors.get();
        Block block = state.getBlock();
        if (colors.defaultGrassFoliage() && !colors.hasBlockMaps() && colors.lilypad < 0 && colors.redstone == null
                && colors.stem == null && colors.pumpkinStem == null && colors.melonStem == null) {
            return model;
        }
        int tinted = multiplier(colors, true, state, block, world, pos);
        int untinted = multiplier(colors, false, state, block, world, pos);
        if (tinted == -1 && untinted == -1) {
            return model;
        }
        return new Tinted(model, tinted, untinted);
    }

    /** The colour for a quad with or without a tint index; -1 for none of the packs'. */
    private static int multiplier(CustomColors colors, boolean tint, IBlockState state, Block block, IBlockAccess world, BlockPos pos) {
        if (colors.hasBlockMaps()) {
            IBlockState source = state;
            BlockPos at = pos;
            if (!tint) {
                if (block == Blocks.grass) {
                    source = Blocks.dirt.getDefaultState();
                }
                if (block == Blocks.redstone_wire) {
                    return -1;
                }
            }
            if (block == Blocks.double_plant && block.getMetaFromState(state) >= 8) {
                at = pos.down();
                source = world.getBlockState(at);
            }
            Block sourceBlock = source.getBlock();
            CustomColors.Colormap map = colors.blockMap(Block.getIdFromBlock(sourceBlock), sourceBlock.getMetaFromState(source));
            if (map != null) {
                return Settings.smoothBiomes() && !map.constant() ? smooth(map, -1, world, at) : color(map, world, at);
            }
        }
        if (!tint) {
            return -1;
        }
        if (block == Blocks.waterlily) {
            return colors.lilypad;
        }
        if (block == Blocks.redstone_wire) {
            return colors.redstone == null ? -1 : colors.redstone.get(state.getValue(BlockRedstoneWire.POWER));
        }
        if (block instanceof BlockStem) {
            CustomColors.Colormap stem = block == Blocks.pumpkin_stem && colors.pumpkinStem != null ? colors.pumpkinStem
                    : block == Blocks.melon_stem && colors.melonStem != null ? colors.melonStem : colors.stem;
            return stem == null ? -1 : stem.get(block.getMetaFromState(state));
        }
        if (colors.defaultGrassFoliage()) {
            return -1;
        }
        int colorizer;
        if (block == Blocks.grass || block == Blocks.tallgrass || block == Blocks.double_plant) {
            colorizer = GRASS;
        } else if (block == Blocks.leaves) {
            int variant = block.getMetaFromState(state) & 3;
            colorizer = variant == 1 ? PINE : variant == 2 ? BIRCH : FOLIAGE;
        } else if (block == Blocks.leaves2 || block == Blocks.vine) {
            colorizer = FOLIAGE;
        } else {
            return -1;
        }
        boolean constant = colorizer == PINE && colors.pine == null || colorizer == BIRCH && colors.birch == null;
        return Settings.smoothBiomes() && !constant ? smooth(null, colorizer, world, pos) : colorize(colors, colorizer, world, pos);
    }

    /** The colorizers for grass and leaves at one position. */
    private static int colorize(CustomColors colors, int colorizer, IBlockAccess world, BlockPos pos) {
        switch (colorizer) {
            case PINE:
                return colors.pine != null ? color(colors.pine, world, pos) : 0x619961;
            case BIRCH:
                return colors.birch != null ? color(colors.birch, world, pos) : 0x80A755;
            default:
                break;
        }
        BiomeGenBase biome = biome(world, pos);
        if (colorizer == GRASS) {
            return colors.swampGrass != null && biome == BiomeGenBase.swampland ? color(colors.swampGrass, biome, pos)
                    : biome.getGrassColorAtPos(pos);
        }
        return colors.swampFoliage != null && biome == BiomeGenBase.swampland ? color(colors.swampFoliage, biome, pos)
                : biome.getFoliageColorAtPos(pos);
    }

    /** The average over the 3x3 columns around pos (same height) of a colour map, or of a colorizer if map is null. */
    private static int smooth(CustomColors.Colormap map, int colorizer, IBlockAccess world, BlockPos pos) {
        CustomColors colors = CustomColors.get();
        int r = 0;
        int g = 0;
        int b = 0;
        for (int i = -1; i <= 1; i++) {
            for (int k = -1; k <= 1; k++) {
                BlockPos at = pos.add(i, 0, k);
                int color = map != null ? color(map, world, at) : colorize(colors, colorizer, world, at);
                r += color >> 16 & 255;
                g += color >> 8 & 255;
                b += color & 255;
            }
        }
        return CustomColors.average(r, g, b, 9);
    }

    /** The biome a colour map is looked up for: swamps count as plains with Swamp Colors off. */
    private static BiomeGenBase biome(IBlockAccess world, BlockPos pos) {
        BiomeGenBase biome = world.getBiomeGenForCoords(pos);
        return biome == BiomeGenBase.swampland && !Settings.swampColors() ? BiomeGenBase.plains : biome;
    }

    private static int color(CustomColors.Colormap map, IBlockAccess world, BlockPos pos) {
        return color(map, biome(world, pos), pos);
    }

    private static int color(CustomColors.Colormap map, BiomeGenBase biome, BlockPos pos) {
        return switch (map.format) {
            case CustomColors.VANILLA -> map.vanilla(biome.getFloatTemperature(pos), biome.getFloatRainfall());
            case CustomColors.GRID -> map.grid(biome.biomeID, pos.getX(), pos.getY(), pos.getZ());
            default -> map.color;
        };
    }

    /** For the sky and fog: the average over 7x7 columns around the camera. */
    private static int smoothAround(CustomColors.Colormap map, World world, double x, double y, double z) {
        if (map.constant()) {
            return map.color;
        }
        int bx = MathHelper.floor_double(x);
        int by = MathHelper.floor_double(y);
        int bz = MathHelper.floor_double(z);
        int r = 0;
        int g = 0;
        int b = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = bx - 3; i <= bx + 3; i++) {
            for (int k = bz - 3; k <= bz + 3; k++) {
                pos.set(i, by, k);
                int color = color(map, world, pos);
                r += color >> 16 & 255;
                g += color >> 8 & 255;
                b += color & 255;
            }
        }
        return CustomColors.average(r, g, b, 49);
    }

    /** A liquid's colour, in place of the liquid's {@code colorMultiplier} (water.png applies with the setting off too). */
    public static int fluid(int game, IBlockAccess world, IBlockState state, BlockPos pos) {
        CustomColors colors = CustomColors.get();
        Block block = state.getBlock();
        CustomColors.Colormap map = colors.blockMap(Block.getIdFromBlock(block), block.getMetaFromState(state));
        if (map == null) {
            // Without water.png, the biomes' own water colours, which the game averages over 3x3.
            if (block.getMaterial() != Material.water || colors.water == null) {
                return game;
            }
            map = colors.water;
        }
        return Settings.smoothBiomes() && !map.constant() ? smooth(map, -1, world, pos) : color(map, world, pos);
    }

    /** A model whose quads are recoloured: those with a tint index by one colour, those without by the other. */
    private record Tinted(IBakedModel model, int tinted, int untinted) implements IBakedModel {
        @Override
        public List<BakedQuad> getFaceQuads(EnumFacing facing) {
            return recolor(model.getFaceQuads(facing));
        }

        @Override
        public List<BakedQuad> getGeneralQuads() {
            return recolor(model.getGeneralQuads());
        }

        private List<BakedQuad> recolor(List<BakedQuad> quads) {
            if (quads.isEmpty()) {
                return quads;
            }
            List<BakedQuad> result = new ArrayList<>(quads.size());
            for (BakedQuad quad : quads) {
                int color = quad.hasTintIndex() ? tinted : untinted;
                result.add(color == -1 ? quad : recolor(quad, color));
            }
            return result;
        }

        /** The quad with each vertex's colour (RGBA bytes, the shade the model baked in) times the colour, untinted. */
        private static BakedQuad recolor(BakedQuad quad, int color) {
            int[] data = quad.getVertexData().clone();
            int stride = data.length / 4;
            float r = (color >> 16 & 255) / 255.0f;
            float g = (color >> 8 & 255) / 255.0f;
            float b = (color & 255) / 255.0f;
            for (int v = 0; v < 4; v++) {
                int i = v * stride + 3;
                int c = data[i];
                data[i] = c & 0xFF000000 | (int) ((c >> 16 & 255) * b) << 16 | (int) ((c >> 8 & 255) * g) << 8 | (int) ((c & 255) * r);
            }
            return new BakedQuad(data, -1, quad.getFace());
        }

        @Override
        public boolean isAmbientOcclusion() {
            return model.isAmbientOcclusion();
        }

        @Override
        public boolean isGui3d() {
            return model.isGui3d();
        }

        @Override
        public boolean isBuiltInRenderer() {
            return model.isBuiltInRenderer();
        }

        @Override
        public TextureAtlasSprite getParticleTexture() {
            return model.getParticleTexture();
        }

        @Override
        public ItemCameraTransforms getItemCameraTransforms() {
            return model.getItemCameraTransforms();
        }
    }

    // Sky, fog, lightmap

    /** The sky's colour ({@code renderSky}), from sky0.png in the overworld, faded. */
    public static Vec3 sky(Vec3 game, World world, Entity view) {
        CustomColors.Colormap map = CustomColors.get().sky;
        if (map == null || view == null || world.provider.getDimensionId() != 0) {
            return game;
        }
        int color = smoothAround(map, world, view.posX, view.posY + 1.0, view.posZ);
        RGB[0] = (float) game.xCoord;
        RGB[1] = (float) game.yCoord;
        RGB[2] = (float) game.zCoord;
        CustomColors.skyColor(color, RGB);
        SKY_FADER.fade(RGB);
        return new Vec3(RGB[0], RGB[1], RGB[2]);
    }

    /** The sky colour the fog blends towards: the custom sky's in the overworld, sky.end in the End. */
    public static Vec3 fogSky(Vec3 game, World world, Entity view) {
        if (world.provider.getDimensionId() == 1) {
            float[] end = CustomColors.get().skyEnd;
            return end == null ? game : new Vec3(end[0], end[1], end[2]);
        }
        return sky(game, world, view);
    }

    /** The End's sky box colour (the game's 40, 40, 40), sky.end if the pack sets it. */
    public static WorldRenderer endSky(WorldRenderer buffer, int r, int g, int b, int a) {
        float[] end = CustomColors.get().on ? CustomColors.get().skyEnd : null;
        if (end == null) {
            return buffer.color(r, g, b, a);
        }
        return buffer.color((int) (end[0] * 255), (int) (end[1] * 255), (int) (end[2] * 255), a);
    }

    /** The fog's colour before the game's changes to it: fog0.png (faded), fog.nether, fog.end. */
    public static Vec3 fog(Vec3 game, World world, Entity view) {
        CustomColors colors = CustomColors.get();
        int dimension = world.provider.getDimensionId();
        float[] fixed = dimension == -1 ? colors.fogNether : dimension == 1 ? colors.fogEnd : null;
        if (fixed != null) {
            return new Vec3(fixed[0], fixed[1], fixed[2]);
        }
        if (dimension != 0 || colors.fog == null || view == null) {
            return game;
        }
        int color = smoothAround(colors.fog, world, view.posX, view.posY + 1.0, view.posZ);
        RGB[0] = (float) game.xCoord;
        RGB[1] = (float) game.yCoord;
        RGB[2] = (float) game.zCoord;
        CustomColors.fogColor(color, RGB);
        FOG_FADER.fade(RGB);
        return new Vec3(RGB[0], RGB[1], RGB[2]);
    }

    /**
     * The fog colour with the camera in water (underwater.png) or lava (underlava.png), faded, or null for the
     * game's; where {@code updateFogColor} has just set the game's (not in the clouds).
     */
    public static float[] underwater(World world, Entity view, float partialTicks, boolean cloudFog) {
        CustomColors colors = CustomColors.get();
        if (view == null || cloudFog || colors.underwater == null && colors.underlava == null) {
            return null;
        }
        Material material = ActiveRenderInfo.getBlockAtEntityViewpoint(world, view, partialTicks).getMaterial();
        CustomColors.Colormap map = material == Material.water ? colors.underwater : material == Material.lava ? colors.underlava : null;
        if (map == null) {
            return null;
        }
        int color = smoothAround(map, world, view.posX, view.posY + 1.0, view.posZ);
        float[] rgb = {(color >> 16 & 255) / 255.0f, (color >> 8 & 255) / 255.0f, (color & 255) / 255.0f};
        (material == Material.water ? UNDERWATER_FADER : UNDERLAVA_FADER).fade(rgb);
        return rgb;
    }

    /** The lightmap from the pack's lightmaps of this dimension into {@code out}, or false for the game's. */
    public static boolean lightmap(World world, float torchFlicker, float partialTicks, int[] out) {
        if (world == null) {
            return false;
        }
        CustomColors.Lightmaps maps = CustomColors.get().lightmaps.get(world.provider.getDimensionId());
        if (maps == null) {
            return false;
        }
        Minecraft mc = Minecraft.getMinecraft();
        boolean nightVision = mc.thePlayer != null && mc.thePlayer.isPotionActive(Potion.nightVision);
        return maps.compute(world.provider.getDimensionId(), world.getSunBrightness(1.0f), world.getLastLightningBolt() > 0,
                torchFlicker, mc.gameSettings.gammaSetting, nightVision, world.getRainStrength(partialTicks),
                world.getThunderStrength(partialTicks), out, LIGHTMAP_SCRATCH);
    }

    // Particles

    /** {@code RenderGlobal.spawnEntityFX}'s particle coloured by its type. */
    public static void particle(int type, EntityFX particle, double x, double y, double z) {
        if (particle == null) {
            return;
        }
        CustomColors colors = CustomColors.get();
        World world = Minecraft.getMinecraft().theWorld;
        if (type == EnumParticleTypes.WATER_BUBBLE.getParticleID() || type == EnumParticleTypes.WATER_SPLASH.getParticleID()
                || type == EnumParticleTypes.WATER_DROP.getParticleID()) {
            if (world == null || colors.water == null && !colors.hasBlockMaps() && colors.particleWater < 0) {
                return;
            }
            BlockPos pos = new BlockPos(x, y, z);
            int color = fluid(Blocks.water.colorMultiplier(world, pos), world, Blocks.water.getDefaultState(), pos);
            float r = (color >> 16 & 255) / 255.0f;
            float g = (color >> 8 & 255) / 255.0f;
            float b = (color & 255) / 255.0f;
            if (colors.particleWater >= 0) {
                r *= (colors.particleWater >> 16 & 255) / 255.0f;
                g *= (colors.particleWater >> 8 & 255) / 255.0f;
                b *= (colors.particleWater & 255) / 255.0f;
            }
            particle.setRBGColorF(r, g, b);
        } else if (type == EnumParticleTypes.PORTAL.getParticleID()) {
            if (colors.particlePortal >= 0) {
                color(particle, colors.particlePortal);
            }
        } else if (type == EnumParticleTypes.TOWN_AURA.getParticleID()) {
            if (colors.mycelium != null) {
                color(particle, colors.mycelium.random(RANDOM));
            }
        } else if (type == EnumParticleTypes.REDSTONE.getParticleID()) {
            if (colors.redstone != null && world != null) {
                IBlockState state = world.getBlockState(new BlockPos(x, y, z));
                int power = state.getBlock() == Blocks.redstone_wire ? state.getValue(BlockRedstoneWire.POWER) : 15;
                color(particle, colors.redstone.get(power));
            }
        }
    }

    private static void color(EntityFX particle, int color) {
        particle.setRBGColorF((color >> 16 & 255) / 255.0f, (color >> 8 & 255) / 255.0f, (color & 255) / 255.0f);
    }

    // Text, items, entities

    /** The colour of the XP level number above the hotbar. */
    public static int xpBar(int game) {
        CustomColors colors = CustomColors.get();
        return colors.on && colors.xpBar >= 0 ? colors.xpBar : game;
    }

    /** The colour of signs' text. */
    public static int signText(int game) {
        CustomColors colors = CustomColors.get();
        return colors.on && colors.sign >= 0 ? colors.sign : game;
    }

    /** A potion's liquid colour, {@code potion.<name>} (the effect's unlocalised name, as {@code potion.moveSpeed}). */
    public static int potion(Potion potion, int game) {
        CustomColors colors = CustomColors.get();
        if (!colors.on || colors.potions.isEmpty()) {
            return game;
        }
        String name = potion.getName();
        Integer color = colors.potions.get(name.startsWith("potion.") ? name.substring("potion.".length()) : name);
        return color != null ? color : game;
    }

    /** The colour of a bottle of water (a potion without effects), {@code potion.water}. */
    public static int waterBottle(int game) {
        CustomColors colors = CustomColors.get();
        Integer color = colors.on ? colors.potions.get("water") : null;
        return color != null ? color : game;
    }

    /** An item's tint: spawn eggs' shell (tint 0) and spots from {@code egg.shell.<Entity>}, {@code egg.spots.<Entity>}. */
    public static int itemColor(ItemStack stack, int tint, int game) {
        CustomColors colors = CustomColors.get();
        if (!colors.on || stack.getItem() != Items.spawn_egg || colors.eggShells.isEmpty() && colors.eggSpots.isEmpty()) {
            return game;
        }
        String entity = EntityList.getStringFromID(stack.getMetadata());
        Integer color = entity == null ? null : (tint == 0 ? colors.eggShells : colors.eggSpots).get(entity);
        return color != null ? color : game;
    }

    /** A sheep's wool colour by dye, {@code sheep.<dye>}. */
    public static float[] sheep(EnumDyeColor dye, float[] game) {
        return dyed(CustomColors.get().sheep, dye, game);
    }

    /** A wolf's collar colour by dye, {@code collar.<dye>}. */
    public static float[] collar(EnumDyeColor dye, float[] game) {
        return dyed(CustomColors.get().collars, dye, game);
    }

    private static float[] dyed(Map<String, Integer> colors, EnumDyeColor dye, float[] game) {
        if (!CustomColors.get().on || colors.isEmpty()) {
            return game;
        }
        Integer color = colors.get(dye.getName());
        return color == null ? game : new float[]{(color >> 16 & 255) / 255.0f, (color >> 8 & 255) / 255.0f, (color & 255) / 255.0f};
    }

    /** An XP orb's vertex colour: from xporb.png and at the speed {@code xporb.time} says. */
    public static WorldRenderer xpOrb(WorldRenderer buffer, int r, int g, int b, int a, EntityXPOrb orb, float partialTicks) {
        CustomColors colors = CustomColors.get();
        if (!colors.on || colors.xpOrb == null && colors.xpOrbTime <= 0) {
            return buffer.color(r, g, b, a);
        }
        float f = (orb.xpColor + partialTicks) / 2.0f;
        if (colors.xpOrbTime > 0) {
            f *= 628.0f / colors.xpOrbTime;
        }
        if (colors.xpOrb == null) {
            return buffer.color((int) ((MathHelper.sin(f) + 1.0f) * 0.5f * 255.0f), 255,
                    (int) ((MathHelper.sin(f + 4.1887903f) + 1.0f) * 0.1f * 255.0f), a);
        }
        int i = (int) Math.round((double) ((MathHelper.sin(f) + 1.0f) * (float) (colors.xpOrb.length() - 1)) / 2.0);
        int color = colors.xpOrb.get(i);
        return buffer.color(color >> 16 & 255, color >> 8 & 255, color & 255, a);
    }

    /** The durability bar's colour from durability.png; {@code health} is the game's green, 0 to 255. */
    public static int durability(int health) {
        CustomColors colors = CustomColors.get();
        if (!colors.on || colors.durability == null) {
            return -1;
        }
        return colors.durability.get(health * colors.durability.length() / 255);
    }
}
