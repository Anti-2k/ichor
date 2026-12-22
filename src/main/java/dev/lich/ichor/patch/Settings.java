package dev.lich.ichor.patch;

import dev.lich.ichor.options.BoolOption;
import dev.lich.ichor.options.Options;
import dev.lich.ichor.pack.CustomColors;

/**
 * The game's settings as the mod's options change them, for the Mixins of both versions to call: a Mixin holds no
 * logic of its own beyond the call (an enum switch in one would add a synthetic class to its package, which Mixin
 * refuses to load).
 */
public final class Settings {
    private Settings() {
    }

    /**
     * 1.8.9's {@code shouldRenderClouds}: 0 off, 1 fast, 2 fancy. The game's own Clouds option is merged into the mod's
     * ({@code v1_8_9.MergedOptions} keeps it on), so {@code game} is 0 only below 4 chunks of render distance, where the game
     * draws none. Default is Fast or Fancy by the Graphics setting ({@code fancy}), or a resource pack's {@code clouds=}
     * in its color.properties (as in OptiFine).
     */
    public static int clouds(int game, boolean fancy) {
        if (game == 0) {
            return 0;
        }
        return switch (Options.CLOUDS.get()) {
            case OFF -> 0;
            case FAST -> 1;
            case FANCY -> 2;
            case DEFAULT -> CustomColors.get().clouds >= 0 ? CustomColors.get().clouds : fancy ? 2 : 1;
        };
    }

    /**
     * 1.7.10's {@code shouldRenderClouds}; {@code game} is false only below 4 chunks of render distance (the game's own
     * Clouds option is merged into the mod's, {@code v1_7_10.MergedOptions} keeps it on).
     */
    public static boolean cloudsOn(boolean game) {
        return game && switch (Options.CLOUDS.get()) {
            case OFF -> false;
            case FAST, FANCY -> true;
            case DEFAULT -> CustomColors.get().clouds != 0;
        };
    }

    /** Whether 1.7.10 draws fancy clouds, which it decides by the Graphics setting (or a pack's {@code clouds=}). */
    public static boolean fancyClouds(boolean game) {
        return switch (Options.CLOUDS.get()) {
            case FAST -> false;
            case FANCY -> true;
            case DEFAULT -> CustomColors.get().clouds > 0 ? CustomColors.get().clouds == 2 : game;
            case OFF -> game;
        };
    }

    public static float cloudHeight(float game) {
        return game + Options.CLOUD_HEIGHT.get();
    }

    // Chunk building

    /** 1.8.9's chunk builder threads (it starts 2), read once when the game starts. */
    public static int builderThreads(int game) {
        int threads = Options.CHUNK_THREADS.get();
        return threads == 0 ? game : threads;
    }

    /** 1.8.9's vertex buffers for its builders (it has 5 for 2 threads, 3 more than threads). */
    public static int builderBuffers(int game) {
        return Options.CHUNK_THREADS.get() == 0 ? game : Options.CHUNK_THREADS.get() + 3;
    }

    /** Whether 1.8.9 culls the sections the camera can't see into ({@code Minecraft.renderChunksMany}, always on). */
    public static boolean occlusionCulling(boolean game) {
        return game && Options.OCCLUSION_CULLING.on();
    }

    // Sky

    /** Whether a sky display list or buffer is drawn: the sky's (two lists) only with Sky on; the stars' always. */
    public static boolean drawSkyPart(boolean sky) {
        return !sky || Options.SKY.on();
    }

    /** The sunrise and sunset colours, which the game draws as a fan only when not null. */
    public static float[] sunriseColours(float[] game) {
        return Options.SKY.on() ? game : null;
    }

    public static boolean sunMoon() {
        return Options.SUN_MOON.on();
    }

    public static float starBrightness(float game) {
        return Options.STARS.on() ? game : 0;
    }

    // Fog

    /** Set while {@code setupFog} is in its distance fog branch, which the fog settings change. */
    private static boolean distanceFog;

    /** The game's 0.75 for the distance fog's start, as the Fog Start setting has it; marks the call as distance fog. */
    public static float fogStart(float game) {
        distanceFog = true;
        return Options.FOG_START.get() / 100f;
    }

    /** The fog {@link #replaceFog} decided on. */
    private static float fogStart;
    private static float fogEnd;
    /** Where the terrain's distance fog ends, as last set ({@link FogOcclusion}); infinite for none. */
    private static volatile float terrainFogEnd = Float.POSITIVE_INFINITY;

    /**
     * At the end of {@code setupFog}, in {@code dimension}, with the game's far plane distance, and whether the game set
     * the near fog of a dimension that shows fog everywhere ({@code doesXZShowFog}: the Nether's): whether the version's
     * patch should set the fog to {@link #fogStart()} and {@link #fogEnd()} instead, as the dimension's fog distance
     * setting says. Only for the terrain's distance fog (not the sky's, water's, lava's or blindness'). Resets the mark.
     */
    public static boolean replaceFog(int dimension, float farPlane, boolean nearFog) {
        boolean distance = distanceFog;
        distanceFog = false;
        if (!distance) {
            return false;
        }
        int setting = Options.fog(dimension).get();
        if (setting == Options.FOG_DEFAULT) {
            terrainFogEnd = nearFog ? Math.min(farPlane, 192f) * 0.5f : farPlane;
            return false;
        }
        if (setting == Options.FOG_OFF) {
            fogStart = fogEnd = NO_FOG;
            terrainFogEnd = Float.POSITIVE_INFINITY;
            return true;
        }
        fogEnd = setting * 16f;
        fogStart = fogEnd * Options.FOG_START.get() / 100f;
        terrainFogEnd = fogEnd;
        return true;
    }

    public static float fogStart() {
        return fogStart;
    }

    public static float fogEnd() {
        return fogEnd;
    }

    /** Where the terrain's distance fog ended last time it was set; infinite for none (or none set yet). */
    public static float terrainFogEnd() {
        return terrainFogEnd;
    }

    /** Fog start and end that put the fog far beyond anything drawn. */
    public static final float NO_FOG = 1.0e6f;

    // Weather, HUD

    public static boolean rainSnow() {
        return Options.RAIN.get() != Options.Quality.OFF;
    }

    /** The Graphics setting as {@code renderRainSnow} sees it. */
    public static boolean fancyRain(boolean game) {
        return switch (Options.RAIN.get()) {
            case FAST -> false;
            case FANCY -> true;
            case DEFAULT, OFF -> game;
        };
    }

    /** The graphics level the game gives leaves when it loads its renderers. */
    public static boolean fancyLeaves(boolean game) {
        return Options.TREES.get().fancy(game);
    }

    /** The player's field of view multiplier (sprinting, flying, speed, bows), 1 with Dynamic FOV off. */
    public static float fovModifier(float game) {
        return Options.DYNAMIC_FOV.on() ? game : 1.0f;
    }

    /**
     * Whether the camera bobs as you walk ({@code setupCameraTransform}'s {@code setupViewBobbing}): not with Minimal View
     * Bobbing, which keeps only the hand's bob ({@code renderHand} calls it again for the hand's own matrix).
     */
    public static boolean cameraBobbing() {
        return !Options.MINIMAL_BOBBING.on();
    }

    /** The most chunks the Render Distance slider goes to. */
    public static final int MAX_RENDER_DISTANCE = 32;

    /**
     * The Render Distance slider's end, which the game sets in {@code GameSettings}' constructor: 16 chunks on 1.7.10, and
     * on 1.8.9 32 only with a 64-bit Java and 1 GB of heap. Now 32 on both.
     */
    public static float renderDistanceMax(float game) {
        return Math.max(game, MAX_RENDER_DISTANCE);
    }

    /**
     * 1.7.10's {@code RenderGlobal} makes display lists and occlusion queries for 34 sections across (16 chunks each way,
     * and one to spare), once: as many as {@link #MAX_RENDER_DISTANCE} needs.
     */
    public static int sectionsAcross(int game) {
        return Math.max(game, MAX_RENDER_DISTANCE * 2 + 2);
    }

    public static boolean smoothBiomes() {
        return Options.SMOOTH_BIOMES.on();
    }

    public static boolean swampColors() {
        return Options.SWAMP_COLORS.on();
    }

    /** Swamps' water colour multiplier, as the game sets it, or white with Swamp Colors off. */
    public static int swampWater() {
        return Options.SWAMP_COLORS.on() ? 0xE0FFAE : 0xFFFFFF;
    }

    /** Leaves: Smart, which leaves out the faces deep inside trees. */
    public static boolean smartLeaves() {
        return Options.TREES.get() == Options.Leaves.SMART;
    }

    /** With Leaves Smart: the layers of leaf faces kept, so the blocks past a neighbour that must be leaves too to cull. */
    public static int smartLeavesDepth() {
        return Options.LEAVES_CULLING.get();
    }

    public static boolean entityShadows(boolean game) {
        return !ShaderWorld.castsShadows() && Options.ENTITY_SHADOWS.get().on(game);
    }

    /**
     * The squared distance from the camera that {@code Entity.isInRangeToRender3d} hands to the entity's own range
     * test, as the Entity Distance setting scales its range.
     */
    public static double entityDistanceSq(double game) {
        float scale = Options.ENTITY_DISTANCE.get() / 100f;
        return game / (scale * scale);
    }

    /** A block entity's squared range ({@code getMaxRenderDistanceSquared}), scaled by Entity Distance. */
    public static double blockEntityRangeSq(double game) {
        float scale = Options.ENTITY_DISTANCE.get() / 100f;
        return game * scale * scale;
    }

    private static final ClassValue<Boolean> CULLED_BLOCK_ENTITIES = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return type.getName().startsWith("net.minecraft.") && !type.getName().endsWith(".TileEntityBeacon");
        }
    };

    /**
     * Whether a block entity of class {@code type} is drawn only when the box a block around it is in view: the game's
     * own ones, whose renderers stay within that box, except the beacon's beam. Mods' may draw anywhere.
     */
    public static boolean cullBlockEntity(Class<?> type) {
        return CULLED_BLOCK_ENTITIES.get(type);
    }

    private static final ClassValue<BoolOption> BLOCK_ENTITY_KINDS = new ClassValue<>() {
        @Override
        protected BoolOption computeValue(Class<?> type) {
            return switch (type.getName()) {
                case "net.minecraft.tileentity.TileEntityBeacon" -> Options.BEACON_BEAMS;
                case "net.minecraft.tileentity.TileEntityEnchantmentTable" -> Options.ENCHANTING_BOOK;
                case "net.minecraft.tileentity.TileEntityPiston" -> Options.PISTONS;
                default -> null;
            };
        }
    };

    /** Whether a block entity of class {@code type} is drawn at all: the beacon's beam, the enchanting book, pistons. */
    public static boolean drawBlockEntity(Class<?> type) {
        BoolOption option = BLOCK_ENTITY_KINDS.get(type);
        return option == null || option.on();
    }

    private static final ClassValue<BoolOption> ENTITY_KINDS = new ClassValue<>() {
        @Override
        protected BoolOption computeValue(Class<?> type) {
            for (Class<?> c = type; c != null; c = c.getSuperclass()) {
                switch (c.getName()) {
                    case "net.minecraft.entity.item.EntityItemFrame" -> {
                        return Options.ITEM_FRAMES;
                    }
                    case "net.minecraft.entity.item.EntityPainting" -> {
                        return Options.PAINTINGS;
                    }
                    case "net.minecraft.entity.item.EntityArmorStand" -> {
                        return Options.ARMOR_STANDS;
                    }
                    default -> {
                    }
                }
            }
            return null;
        }
    };

    /** Whether an entity of class {@code type} is drawn at all: item frames, paintings, armor stands. */
    public static boolean drawEntity(Class<?> type) {
        BoolOption option = ENTITY_KINDS.get(type);
        return option == null || option.on();
    }

    public static boolean capes() {
        return Options.SHOW_CAPES.on();
    }

    /**
     * The squared distance from the camera's entity that the game tests against a name tag's range (64 blocks, 32 for
     * a sneaking player), scaled so that the range is as Name Tag Distance sets it (64 is the game's); never in range with
     * Name Tag Distance off. Scaling the distance rather than the range reaches Forge's ranges too, which are fields of its own.
     */
    public static double nameTagDistanceSq(double game) {
        int range = Options.NAME_TAGS.get();
        if (range == 0 || ShaderWorld.shadows()) {
            return Double.POSITIVE_INFINITY;
        }
        double scale = 64.0 / range;
        return game * scale * scale;
    }

    /** Whether translucent blocks are sorted back to front (Translucent Blocks Fancy), given the Graphics setting. */
    public static boolean sortTranslucent(boolean fancy) {
        return Options.TRANSLUCENT_BLOCKS.get().fancy(fancy);
    }

    /** 1.7.10's water pass: drawn depth first, then colour (Water Fancy), given the Graphics setting. */
    public static boolean fancyWater(boolean fancy) {
        return Options.WATER.get().fancy(fancy);
    }

    /** Whether 1.8.9 builds the sections next to the camera at once, in the frame ({@code isPositionInRenderChunk}). */
    public static boolean buildNearNow(boolean game) {
        return game && !Options.ALWAYS_DEFER.on();
    }

    /** Whether 1.7.10 draws dropped items as 3D models. */
    public static boolean fancyItems(boolean game) {
        return Options.DROPPED_ITEMS.get().fancy(game);
    }

    public static boolean vignette() {
        return Options.VIGNETTE.on();
    }

    // Animations

    /** Whether the animated texture {@code name} (1.7.10 {@code water_still}, 1.8.9 {@code minecraft:blocks/water_still}) moves on. */
    public static boolean animate(String name) {
        if (name.contains("water_")) {
            return Options.ANIMATE_WATER.on();
        } else if (name.contains("lava_")) {
            return Options.ANIMATE_LAVA.on();
        } else if (name.contains("fire_layer")) {
            return Options.ANIMATE_FIRE.on();
        } else if (name.endsWith("portal")) {
            return Options.ANIMATE_PORTAL.on();
        }
        return Options.ANIMATE_OTHER.on();
    }

    private static final ClassValue<BoolOption> PARTICLE_KINDS = new ClassValue<>() {
        @Override
        protected BoolOption computeValue(Class<?> type) {
            return particleKind(type.getName().substring(type.getName().lastIndexOf('.') + 1));
        }
    };

    /** Whether a particle of class {@code type} (an {@code EntityFX}) is shown. */
    public static boolean particle(Class<?> type) {
        return PARTICLE_KINDS.get(type).on();
    }

    /** The most particles a layer of the game's particle renderer keeps (the game's 4000). */
    public static int particleLimit(int game) {
        return Math.min(game, Options.PARTICLE_LIMIT.get());
    }

    private static final ClassValue<Boolean> CULLED_PARTICLES = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            String name = type.getName();
            return name.startsWith("net.minecraft.") && !name.contains("Pickup") && !name.contains("MobAppearance");
        }
    };

    /**
     * Whether a particle of class {@code type} is drawn only when it's in view: the game's own, which draw a quad of
     * at most a few blocks around their position, but for the item flying to whoever picked it up (it draws the
     * item between the two) and 1.8.9's elder guardian face (drawn in front of the camera). Mods' particles may draw
     * anything anywhere.
     */
    public static boolean cullParticle(Class<?> type) {
        return CULLED_PARTICLES.get(type);
    }

    /**
     * How far from its position the game's particles draw, at most, in blocks: the culling's margin. The largest are
     * the huge explosion's puffs, quads up to 2 blocks from their centre each way, so a corner reaches ~2.8.
     */
    public static final double PARTICLE_REACH = 3.0;

    /** The setting of a particle class, by the game's class names (the same on both versions). */
    private static BoolOption particleKind(String name) {
        if (name.contains("Explode")) {
            return Options.PARTICLES_EXPLOSION;
        } else if (name.contains("Smoke") || name.equals("EntityCloudFX")) {
            return Options.PARTICLES_SMOKE;
        } else if (name.contains("Flame") || name.equals("EntityLavaFX")) {
            return Options.PARTICLES_FLAME;
        } else if (name.contains("Reddust")) {
            return Options.PARTICLES_REDSTONE;
        } else if (name.contains("Splash") || name.contains("Bubble") || name.contains("Drop") || name.contains("Rain")
                || name.contains("FishWake")) {
            return Options.PARTICLES_WATER;
        } else if (name.contains("Spell")) {
            return Options.PARTICLES_POTION;
        } else if (name.contains("Portal") || name.contains("Enchantment")) {
            return Options.PARTICLES_PORTAL;
        } else if (name.contains("Suspend") || name.contains("Aura")) {
            return Options.PARTICLES_VOID;
        } else if (name.contains("Digging") || name.contains("BlockDust") || name.contains("Breaking")) {
            return Options.PARTICLES_BLOCK;
        } else if (name.contains("Crit")) {
            return Options.PARTICLES_CRIT;
        } else if (name.contains("Firework")) {
            return Options.PARTICLES_FIREWORK;
        }
        return Options.PARTICLES_OTHER;
    }
}
