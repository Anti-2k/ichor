package dev.lich.ichor.options;

import net.minecraft.launchwrapper.Launch;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;

/**
 * Every setting of the mod, the tabs of its video settings screen ({@link #TABS}), and
 * {@code config/ichor.properties} in the game directory, where they're saved. Loaded once on first use; saved when
 * the screen closes after a change.
 */
public final class Options {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final List<Option> ALL = new ArrayList<>();
    private static boolean dirty;
    /** The shader pack's file in {@code shaderpacks}, or "" for none: chosen on a screen of its own ({@link ShaderScreen}). */
    private static String shaderPack = "";
    private static final String SHADER_PACK = "shaderPack";

    /** "Default" values follow the game's own setting (graphics Fast/Fancy, the clouds option). */
    public enum Quality implements ChoiceOption.Choice {
        DEFAULT("Default"), FAST("Fast"), FANCY("Fancy"), OFF("OFF");

        private final String text;

        Quality(String text) {
            this.text = text;
        }

        @Override
        public String text() {
            return text;
        }
    }

    /** Fast or Fancy, or the Graphics setting (Default). */
    public enum Graphics implements ChoiceOption.Choice {
        DEFAULT("Default"), FAST("Fast"), FANCY("Fancy");

        private final String text;

        Graphics(String text) {
            this.text = text;
        }

        @Override
        public String text() {
            return text;
        }

        /** Whether this means fancy, given the game's own choice. */
        public boolean fancy(boolean game) {
            return this == DEFAULT ? game : this == FANCY;
        }
    }

    /** On or off, or the game's own setting (Default). */
    public enum Switch implements ChoiceOption.Choice {
        DEFAULT("Default"), ON("ON"), OFF("OFF");

        private final String text;

        Switch(String text) {
            this.text = text;
        }

        @Override
        public String text() {
            return text;
        }

        public boolean on(boolean game) {
            return this == DEFAULT ? game : this == ON;
        }
    }

    /** Off, or Fast or Fancy. */
    public enum Level implements ChoiceOption.Choice {
        OFF("OFF"), FAST("Fast"), FANCY("Fancy");

        private final String text;

        Level(String text) {
            this.text = text;
        }

        @Override
        public String text() {
            return text;
        }
    }

    /** Leaves: the Graphics setting (Default), Fast, Fancy, or Smart (Fancy without the faces deep inside a tree). */
    public enum Leaves implements ChoiceOption.Choice {
        DEFAULT("Default"), FAST("Fast"), FANCY("Fancy"), SMART("Smart");

        private final String text;

        Leaves(String text) {
            this.text = text;
        }

        @Override
        public String text() {
            return text;
        }

        /** Whether leaves are see-through, given the game's own choice. */
        public boolean fancy(boolean game) {
            return this == DEFAULT ? game : this != FAST;
        }
    }

    /** Who meshes chunks' blocks: the game's block renderers, or the mod's own for the blocks it knows. */
    public enum Mesher implements ChoiceOption.Choice {
        GAME("Game"), ICHOR("Ichor");

        private final String text;

        Mesher(String text) {
            this.text = text;
        }

        @Override
        public String text() {
            return text;
        }
    }

    // Sky, weather, leaves, entities, camera

    public static final ChoiceOption<Quality> CLOUDS = add(new ChoiceOption<>("clouds", "Clouds", Quality.DEFAULT,
            "Fast clouds are flat, Fancy clouds are 3D. Default follows Graphics, or the resource pack if it sets a"
                    + " cloud type. Clouds are hidden below 4 chunks of render distance."));
    public static final IntOption CLOUD_HEIGHT = add(new IntOption("cloudHeight", "Cloud Height", -64, 192, 4, 0,
            value -> value == 0 ? "Default" : (value > 0 ? "+" : "") + value,
            "Raises or lowers the clouds, in blocks."));
    public static final IntOption CLOUD_DISTANCE = add(new IntOption("cloudDistance", "Cloud Distance", 50, 400, 25, 100,
            value -> value + "%",
            "How far away fancy clouds are drawn. 100% is about the same as vanilla."));

    public static final BoolOption SKY = add(new BoolOption("sky", "Sky", true,
            "The sky gradient, sunrise and sunset. When off, the sky is a flat color."));
    public static final BoolOption SUN_MOON = add(new BoolOption("sunMoon", "Sun & Moon", true,
            "Shows the sun and the moon."));
    public static final BoolOption STARS = add(new BoolOption("stars", "Stars", true, "Shows stars at night."));
    /** The fog distance settings' values: the game's own fog (0), so many chunks (1 to 32), or none. */
    public static final int FOG_DEFAULT = 0;
    public static final int FOG_OFF = 33;

    public static final IntOption FOG_OVERWORLD = add(fog("fogOverworld", "Overworld Fog", "the Overworld and modded dimensions"));
    public static final IntOption FOG_NETHER = add(fog("fogNether", "Nether Fog", "the Nether"));
    public static final IntOption FOG_END = add(fog("fogEnd", "End Fog", "the End"));
    public static final IntOption FOG_START = add(new IntOption("fogStart", "Fog Start", 10, 100, 5, 75,
            value -> value + "%",
            "Where fog begins, as a percentage of the distance where it ends. Vanilla is 75%. Higher values keep more of"
                    + " the view clear."));
    public static final ChoiceOption<Quality> RAIN = add(new ChoiceOption<>("rainSnow", "Rain & Snow", Quality.DEFAULT,
            "Fancy draws rain and snow further away than Fast. Default follows Graphics."));
    public static final BoolOption VIGNETTE = add(new BoolOption("vignette", "Vignette", true,
            "Darkens the edges of the screen. Only shows when Graphics is Fancy."));

    public static final ChoiceOption<Leaves> TREES = add(new ChoiceOption<>("trees", "Leaves", Leaves.DEFAULT,
            "Fast: solid leaves. Fancy: see-through leaves. Smart: looks like Fancy but skips leaves hidden inside"
                    + " trees, which is faster in forests. Default follows Graphics."));
    public static final ChoiceOption<Switch> ENTITY_SHADOWS = add(new ChoiceOption<>("entityShadows", "Entity Shadows", Switch.DEFAULT,
            "The round shadows under mobs, players and items. Default is the same as vanilla."));
    public static final ChoiceOption<Graphics> DROPPED_ITEMS = add(new ChoiceOption<>("droppedItems", "Dropped Items", Graphics.DEFAULT,
            "Fast: flat items that always face you. Fancy: 3D items. Default follows Graphics."));

    public static final IntOption ENTITY_DISTANCE = add(new IntOption("entityDistance", "Entity Distance", 25, 500, 25, 100,
            value -> value + "%",
            "How far away mobs, players, items, chests, signs and similar are drawn. 100% is the same as vanilla. Lower"
                    + " it if places with many of them are slow."));

    public static final IntOption LEAVES_CULLING = add(new IntOption("leavesCulling", "Smart Leaves Depth", 1, 4, 1, 2,
            value -> value == 1 ? "1 (hollow)" : Integer.toString(value),
            "How many layers of leaves are drawn when Leaves is set to Smart. 1 is the fastest, but trees look hollow. 2"
                    + " looks almost the same as Fancy."));

    public static final BoolOption BEACON_BEAMS = add(new BoolOption("beaconBeams", "Beacon Beams", true,
            "Shows the beams above beacons."));
    public static final BoolOption ENCHANTING_BOOK = add(new BoolOption("enchantingBook", "Enchanting Table Book", true,
            "Shows the floating book on enchanting tables."));
    public static final BoolOption PISTONS = add(new BoolOption("pistonAnimation", "Piston Animation", true,
            "Shows blocks while a piston is moving them. When off, they are invisible until they stop."));
    public static final BoolOption ITEM_FRAMES = add(new BoolOption("itemFrames", "Item Frames", true,
            "Shows item frames and the items in them."));
    public static final BoolOption ARMOR_STANDS = add(new BoolOption("armorStands", "Armor Stands", true,
            "Shows armor stands and the armor on them."));
    public static final BoolOption PAINTINGS = add(new BoolOption("paintings", "Paintings", true, "Shows paintings."));
    public static final BoolOption SHOW_CAPES = add(new BoolOption("showCapes", "Capes", true, "Shows player capes."));
    public static final IntOption NAME_TAGS = add(new IntOption("nameTags", "Name Tag Distance", 0, 128, 8, 64,
            value -> value == 0 ? "OFF" : value + " blocks",
            "How far away name tags are visible. Sneaking players' tags disappear 32 blocks sooner. OFF hides all name"
                    + " tags. Vanilla is 64 blocks."));

    public static final IntOption SIGN_TEXT = add(new IntOption("signText", "Sign Text Distance", 0, 64, 8, 64,
            value -> value == 0 ? "OFF" : value + " blocks",
            "How far away the text on signs is drawn. OFF leaves signs blank. Vanilla is 64 blocks."));

    public static final BoolOption DYNAMIC_FOV = add(new BoolOption("dynamicFov", "Dynamic FOV", true,
            "Changes the field of view when you sprint, fly, draw a bow or have a speed effect."));
    public static final BoolOption MINIMAL_BOBBING = add(new BoolOption("minimalViewBobbing", "Minimal View Bobbing", false,
            "Only your hand sways when you walk, the camera stays still. View Bobbing must be on."));

    public static final ChoiceOption<Level> DYNAMIC_LIGHTS = add(new ChoiceOption<>("dynamicLights", "Dynamic Lights", Level.OFF,
            "Held torches, dropped glowing items and burning mobs light up the area around them. Fancy updates the light"
                    + " more often than Fast, which is smoother but slower."));

    // Animations and particles

    public static final BoolOption ANIMATE_WATER = add(new BoolOption("animateWater", "Water Animation", true,
            "Animates water."));
    public static final BoolOption ANIMATE_LAVA = add(new BoolOption("animateLava", "Lava Animation", true,
            "Animates lava."));
    public static final BoolOption ANIMATE_FIRE = add(new BoolOption("animateFire", "Fire Animation", true,
            "Animates fire."));
    public static final BoolOption ANIMATE_PORTAL = add(new BoolOption("animatePortal", "Portal Animation", true,
            "Animates nether portals."));
    public static final BoolOption ANIMATE_OTHER = add(new BoolOption("animateOther", "Other Animations", true,
            "Animates everything else, such as clocks, compasses, sea lanterns and textures from resource packs."));
    public static final BoolOption PARTICLES_EXPLOSION = add(particles("Explosion Particles", "explosion", "Explosion clouds."));
    public static final BoolOption PARTICLES_SMOKE = add(particles("Smoke Particles", "smoke", "Smoke from torches, fire, furnaces and spawners, and the puff when a mob dies."));
    public static final BoolOption PARTICLES_FLAME = add(particles("Flame Particles", "flame", "Flames on torches and furnaces, and sparks from lava."));
    public static final BoolOption PARTICLES_REDSTONE = add(particles("Redstone Particles", "redstone", "Dust from powered redstone, and colored dust from mods and commands."));
    public static final BoolOption PARTICLES_WATER = add(particles("Water Particles", "water", "Splashes, bubbles, drips, rain drops and fishing trails."));
    public static final BoolOption PARTICLES_POTION = add(particles("Potion Particles", "potion", "Swirls from potion effects, splash potions and witches."));
    public static final BoolOption PARTICLES_PORTAL = add(particles("Portal Particles", "portal", "Particles from nether portals, endermen and enchanting tables."));
    public static final BoolOption PARTICLES_VOID = add(particles("Void Particles", "void", "Small specks near the void and under water."));
    public static final BoolOption PARTICLES_BLOCK = add(particles("Block Particles", "block", "Bits of blocks when you break, hit, land on or run over them."));
    public static final BoolOption PARTICLES_CRIT = add(particles("Critical Hit Particles", "crit", "Particles from critical hits and Sharpness."));
    public static final BoolOption PARTICLES_FIREWORK = add(particles("Firework Particles", "firework", "Firework sparks and trails."));
    public static final BoolOption PARTICLES_OTHER = add(particles("Other Particles", "other", "Everything else, such as hearts, notes, slime, snowballs and most particles from mods."));

    public static final IntOption PARTICLE_LIMIT = add(new IntOption("particleLimit", "Particle Limit", 250, 4000, 250, 4000,
            Integer::toString,
            "The most particles of one type that can exist at once. When the limit is reached, the oldest ones"
                    + " disappear. Lower it if explosions or big fights are slow. Vanilla is 4000."));

    // Blocks and resource packs

    public static final BoolOption CUSTOM_SKY = add(new BoolOption("customSky", "Custom Sky", true,
            "Uses custom skies from resource packs."));
    public static final BoolOption CUSTOM_COLORS = add(new BoolOption("customColors", "Custom Colors", true,
            "Uses custom colors from resource packs for the sky, fog, plants, light, particles and text. Custom water"
                    + " colors are always used."));

    public static final ChoiceOption<Level> CONNECTED_TEXTURES = add(new ChoiceOption<>("connectedTextures", "Connected Textures", Level.FANCY,
            "Joins the textures of neighboring blocks, such as glass, without borders between them. Resource packs can"
                    + " add more blocks. Fast skips the inner corners."));

    public static final ChoiceOption<Level> BETTER_GRASS = add(new ChoiceOption<>("betterGrass", "Better Grass", Level.OFF,
            "Puts the grass top texture on the sides of grass blocks too. Fast does this on every side, Fancy only where"
                    + " the grass continues down a slope. Also works on mycelium and podzol."));
    public static final BoolOption BETTER_SNOW = add(new BoolOption("betterSnow", "Better Snow", false,
            "Shows snow under fences, flowers, tall grass and similar blocks when there is snow next to them."));

    public static final BoolOption SMOOTH_BIOMES = add(new BoolOption("smoothBiomes", "Smooth Biomes", true,
            "Blends grass, leaf and water colors where biomes meet. When off, biome borders are sharp."));
    public static final BoolOption SWAMP_COLORS = add(new BoolOption("swampColors", "Swamp Colors", true,
            "Gives swamps their dark grass, leaves and water. When off, they use normal biome colors."));

    public static final BoolOption CUSTOM_FONTS = add(new BoolOption("customFonts", "Custom Fonts", true,
            "Uses HD fonts from resource packs."));

    public static final BoolOption RANDOM_ENTITIES = add(new BoolOption("randomEntities", "Random Entities", true,
            "Uses the extra mob textures in resource packs, so mobs of the same type can look different."));

    public static final BoolOption NATURAL_TEXTURES = add(new BoolOption("naturalTextures", "Natural Textures", false,
            "Randomly rotates and flips grass, stone, dirt, sand and similar textures, so large areas look less"
                    + " repetitive."));

    public static final BoolOption EMISSIVE_TEXTURES = add(new BoolOption("emissiveTextures", "Emissive Textures", true,
            "Makes parts of blocks, items and mobs glow in the dark if the resource pack supports it."));

    public static final BoolOption CUSTOM_GUIS = add(new BoolOption("customGuis", "Custom GUIs", true,
            "Uses custom chest, villager and other container screens from resource packs."));

    public static final BoolOption CUSTOM_ITEMS = add(new BoolOption("customItems", "Custom Items", true,
            "Uses resource pack textures that change with an item's name, damage or enchantments. Also covers armor and"
                    + " the enchantment glint."));

    public static final BoolOption CUSTOM_ENTITY_MODELS = add(new BoolOption("customEntityModels", "Custom Entity Models", true,
            "Uses custom mob, chest and sign models from resource packs."));

    public static final ChoiceOption<Graphics> TRANSLUCENT_BLOCKS = add(new ChoiceOption<>("translucentBlocks", "Translucent Blocks", Graphics.DEFAULT,
            "Fancy keeps water, ice and stained glass in the right order as you move. Fast is cheaper, but they can look"
                    + " wrong from some angles. Default follows Graphics."));
    public static final ChoiceOption<Graphics> WATER = add(new ChoiceOption<>("water", "Water", Graphics.DEFAULT,
            "Fancy shows only the nearest surface of water, ice and stained glass. Fast is cheaper, but you can see the"
                    + " surfaces behind it too. Default follows Graphics."));

    // Performance

    public static final IntOption CHUNK_THREADS = add(new IntOption("chunkThreads", "Chunk Builder Threads", 0, 8, 1,
            Math.clamp(Runtime.getRuntime().availableProcessors() / 2 - 1, 1, 4),
            value -> value == 0 ? "OFF" : Integer.toString(value),
            "More threads load chunks faster with less stutter. OFF is the same as vanilla: the main thread on 1.7.10, 2"
                    + " threads on 1.8.9. On 1.8.9, changes need a restart."));

    public static final BoolOption OCCLUSION_CULLING = add(new BoolOption("occlusionCulling", "Chunk Culling", true,
            "Skips chunks you can't see, such as caves below the ground (occlusion culling)."));

    public static final ChoiceOption<Mesher> CHUNK_MESHER = add(new ChoiceOption<>("chunkMesher", "Chunk Mesher", Mesher.ICHOR,
            "The code that turns blocks into chunk models. Ichor is faster and looks the same. Game uses Minecraft's"
                    + " own code. Has no effect on 1.8.9 with Forge."));

    public static final BoolOption MOD_BLOCK_THREADS = add(new BoolOption("modBlockThreads", "Threaded Mod Blocks", true,
            "Builds blocks from supported mods on the chunk builder threads, for less stutter in modpacks. Turn it off"
                    + " if a mod's blocks look wrong."));

    public static final BoolOption COMPACT_TERRAIN = add(new BoolOption("compactTerrain", "Compact Terrain", true,
            "Stores chunks in a smaller format, which uses less video memory and is faster to draw. Only affects newly"
                    + " built chunks."));

    public static final BoolOption FACE_CULLING = add(new BoolOption("faceCulling", "Face Culling", true,
            "Skips the sides of blocks that face away from you. Needs Compact Terrain. Only affects newly built chunks."));

    public static final BoolOption ALWAYS_DEFER = add(new BoolOption("alwaysDeferChunkUpdates", "Always Defer Chunk Updates", false,
            "Always builds changed chunks in the background. This reduces stutter, but a block you place or break can"
                    + " show up a frame or two late."));

    public static final BoolOption FOG_OCCLUSION = add(new BoolOption("fogOcclusion", "Fog Culling", true,
            "Skips chunks that are completely hidden by fog."));

    public static final BoolOption ENTITY_CULLING = add(new BoolOption("entityCulling", "Entity Culling", true,
            "Skips mobs, players and items hidden behind walls. Name tags still show through walls. Has no effect in"
                    + " third person."));

    public static final BoolOption BLOCK_ENTITY_CULLING = add(new BoolOption("blockEntityCulling", "Block Entity Culling", true,
            "Skips chests, signs, banners, heads and similar blocks hidden behind walls."));

    public static final BoolOption FAST_CHESTS = add(new BoolOption("fastChests", "Fast Chests", true,
            "Draws closed chests as part of the terrain. Helps in places with many chests. On 1.7.10 it needs Chunk"
                    + " Builder Threads."));

    public static final BoolOption FAST_SIGN_TEXT = add(new BoolOption("fastSignText", "Fast Sign Text", true,
            "Draws sign text once and reuses it. Helps in places with many signs."));

    public static final BoolOption FAST_ITEM_FRAMES = add(new BoolOption("fastItemFrames", "Fast Item Frames", true,
            "Draws item frames once and reuses them. Helps in places with many frames or maps."));

    public static final BoolOption ANIMATE_VISIBLE = add(new BoolOption("animateVisibleOnly", "Animate Only Visible Textures", true,
            "Pauses animated textures that aren't on screen."));

    public static final IntOption RENDER_AHEAD = add(new IntOption("framesInFlight", "CPU Render-Ahead", 1, 3, 1, 2,
            value -> value + (value == 1 ? " frame" : " frames"),
            "How many frames are prepared ahead of the graphics card. 1 has the lowest input lag. 2 or 3 can give more"
                    + " FPS."));

    public static final IntOption HUD_FRAME_RATE = add(new IntOption("hudFrameRate", "HUD Frame Rate", 0, 60, 5, 30,
            value -> value == 0 ? "OFF" : value + " fps",
            "How often the hotbar, health, chat and F3 are redrawn. Lower values give more FPS. The crosshair is always"
                    + " redrawn every frame. OFF redraws everything every frame."));

    public static final IntOption UNFOCUSED_FRAME_RATE = add(new IntOption("unfocusedFrameRate", "Unfocused Frame Rate", 0, 60, 1, 10,
            value -> value == 0 ? "OFF" : value + " fps",
            "Limits the frame rate while you are in another window. OFF means no limit. Nothing is drawn while the game"
                    + " is minimized."));

    public static final IntOption IDLE_FRAME_RATE = add(new IntOption("idleFrameRate", "Idle Frame Rate", 0, 60, 1, 10,
            value -> value == 0 ? "OFF" : value + " fps",
            "Limits the frame rate when you haven't touched the mouse or keyboard for a while. OFF means no limit."));

    public static final IntOption IDLE_AFTER = add(new IntOption("idleAfter", "Idle After", 1, 30, 1, 5,
            value -> value + (value == 1 ? " minute" : " minutes"),
            "How long without input before Idle Frame Rate applies."));

    // Zoom and HUD

    public static final IntOption ZOOM_FACTOR = add(new IntOption("zoomFactor", "Zoom Level", 2, 10, 1, 4,
            value -> value + "x",
            "How far the zoom key zooms in. The key is C by default and can be changed in Controls."));
    public static final BoolOption ZOOM_SMOOTH = add(new BoolOption("zoomSmooth", "Smooth Zoom", true,
            "Smooths mouse movement while zooming."));

    /** What the FPS Counter shows. */
    public enum FpsOverlay implements ChoiceOption.Choice {
        OFF("OFF"), BASIC("Basic"), EXTENDED("Extended");

        private final String text;

        FpsOverlay(String text) {
            this.text = text;
        }

        @Override
        public String text() {
            return text;
        }
    }

    /** A corner of the screen. */
    public enum Corner implements ChoiceOption.Choice {
        TOP_LEFT("Top Left"), TOP_RIGHT("Top Right"), BOTTOM_LEFT("Bottom Left"), BOTTOM_RIGHT("Bottom Right");

        private final String text;

        Corner(String text) {
            this.text = text;
        }

        @Override
        public String text() {
            return text;
        }
    }

    public static final ChoiceOption<FpsOverlay> SHOW_FPS = add(new ChoiceOption<>("fpsOverlay", "FPS Counter", FpsOverlay.OFF,
            "Shows your FPS and chunk updates without opening F3. Extended also shows the lowest FPS and average frame"
                    + " time of the last second."));
    public static final ChoiceOption<Corner> FPS_CORNER = add(new ChoiceOption<>("fpsCorner", "FPS Counter Position", Corner.TOP_LEFT,
            "The corner of the screen for the FPS counter."));
    public static final IntOption STEADY_DEBUG = add(new IntOption("steadyDebug", "F3 Update Interval", 0, 20, 1, 5,
            value -> value == 0 ? "Every frame" : String.format(java.util.Locale.ROOT, "%.2f s", value * 0.05),
            "How often the text on the F3 screen updates. A longer interval is easier to read and gives more FPS while"
                    + " F3 is open."));
    public static final BoolOption HELD_ITEM_TOOLTIPS = add(new BoolOption("heldItemTooltips", "Held Item Tooltips", true,
            "Shows an item's name above the hotbar when you switch to it."));

    // Renderer (Vulkan only)

    /** How frames are shown with VSync off. */
    public enum Uncapped implements ChoiceOption.Choice {
        IMMEDIATE("Low Latency"), MAILBOX("No Tearing");

        private final String text;

        Uncapped(String text) {
            this.text = text;
        }

        @Override
        public String text() {
            return text;
        }
    }

    /** The texture filtering between mipmap levels; Default is the game's choice. */
    public enum MipmapType implements ChoiceOption.Choice {
        DEFAULT("Default"), NEAREST("Nearest"), LINEAR("Linear");

        private final String text;

        MipmapType(String text) {
            this.text = text;
        }

        @Override
        public String text() {
            return text;
        }
    }

    public static final ChoiceOption<Uncapped> UNCAPPED = add(new ChoiceOption<>("uncappedMode", "VSync Off Mode", Uncapped.IMMEDIATE,
            "How frames are shown while VSync is off. Low Latency has the least input lag but can tear. No Tearing never"
                    + " tears, with slightly more input lag."));
    public static final IntOption ANISOTROPY = add(new IntOption("anisotropy", "Anisotropic Filtering", 0, 4, 1, 0,
            value -> value == 0 ? "OFF" : (1 << value) + "x",
            "Makes block textures sharper at flat angles, such as the ground in the distance. Needs Mipmap Levels above"
                    + " 0. On 1.8.9 it only works with the Vulkan renderer."));
    public static final ChoiceOption<MipmapType> MIPMAP_TYPE = add(new ChoiceOption<>("mipmapType", "Mipmap Type", MipmapType.DEFAULT,
            "How distant textures change detail. Linear is smooth, Nearest can show visible steps. Default is the same"
                    + " as vanilla."));

    /** Antialiasing: none, FXAA (a pass over the finished frame), or multisampling with so many samples. */
    public enum Antialiasing implements ChoiceOption.Choice {
        OFF("OFF", 1), FXAA("FXAA", 1), MSAA_2("2x MSAA", 2), MSAA_4("4x MSAA", 4), MSAA_8("8x MSAA", 8);

        private final String text;
        public final int samples;

        Antialiasing(String text, int samples) {
            this.text = text;
            this.samples = samples;
        }

        @Override
        public String text() {
            return text;
        }
    }

    public static final ChoiceOption<Antialiasing> ANTIALIASING = add(new ChoiceOption<>("antialiasing", "Antialiasing", Antialiasing.OFF,
            "Smooths jagged edges. FXAA is cheap but slightly blurry. MSAA is sharper but slower, and higher numbers"
                    + " look better. Your graphics card may not support all of them."));

    public static final BoolOption MOD_SHADERS = add(new BoolOption("modShaders", "Mod Shaders", true,
            "Lets mods such as Botania and Thermal use their own shader effects. When off, they use their simpler look."
                    + " Some mods need a restart."));

    public static final BoolOption BORDERLESS_FULLSCREEN = add(new BoolOption("borderlessFullscreen", "Borderless Fullscreen", false,
            "Uses a borderless window for fullscreen, so switching to other windows is instant."));

    // The settings screen. The game's own options stand among the mod's, by name (each version shows those it has), but
    // for those one of the mod's takes the place of (Clouds, Entity Shadows, Anisotropic Filtering: each version's
    // MergedOptions).

    public static final Page GENERAL = new Page("General")
            .group("Display", "RENDER_DISTANCE", "GAMMA", "GUI_SCALE", "USE_FULLSCREEN", BORDERLESS_FULLSCREEN, "ANAGLYPH")
            .group("Frame Rate", "FRAMERATE_LIMIT", "ENABLE_VSYNC", UNCAPPED, UNFOCUSED_FRAME_RATE, IDLE_FRAME_RATE, IDLE_AFTER)
            .group("Camera", "VIEW_BOBBING", MINIMAL_BOBBING, DYNAMIC_FOV, ZOOM_FACTOR, ZOOM_SMOOTH);

    public static final Page QUALITY = new Page("Quality")
            .group("Graphics", "GRAPHICS", ANTIALIASING, MOD_SHADERS)
            .group("Lighting", "AMBIENT_OCCLUSION", DYNAMIC_LIGHTS)
            .group("Textures", "MIPMAP_LEVELS", MIPMAP_TYPE, ANISOTROPY)
            .group("Blocks", TREES, LEAVES_CULLING, WATER, TRANSLUCENT_BLOCKS, BETTER_GRASS, BETTER_SNOW, NATURAL_TEXTURES,
                    "BLOCK_ALTERNATIVES")
            .group("Biome Colors", SMOOTH_BIOMES, SWAMP_COLORS);

    public static final Page SKY_WEATHER = new Page("Sky & Weather")
            .group("Clouds", CLOUDS, CLOUD_HEIGHT, CLOUD_DISTANCE)
            .group("Sky", SKY, SUN_MOON, STARS)
            .group("Fog", FOG_OVERWORLD, FOG_NETHER, FOG_END, FOG_START)
            .group("Weather", RAIN);

    public static final Page ENTITIES = new Page("Entities")
            .group("All Entities", ENTITY_DISTANCE, ENTITY_SHADOWS, DROPPED_ITEMS)
            .group("Players & Mobs", NAME_TAGS, SHOW_CAPES)
            .group("Decorations", ITEM_FRAMES, PAINTINGS, ARMOR_STANDS, SIGN_TEXT)
            .group("Block Effects", BEACON_BEAMS, ENCHANTING_BOOK, PISTONS);

    public static final Page ANIMATIONS = new Page("Animations")
            .group("Animated Textures", ANIMATE_WATER, ANIMATE_LAVA, ANIMATE_FIRE, ANIMATE_PORTAL, ANIMATE_OTHER, ANIMATE_VISIBLE);

    public static final Page PARTICLES = new Page("Particles")
            .group("Amount", "PARTICLES", PARTICLE_LIMIT)
            .group("Types", PARTICLES_BLOCK, PARTICLES_CRIT, PARTICLES_EXPLOSION, PARTICLES_FIREWORK, PARTICLES_FLAME,
                    PARTICLES_PORTAL, PARTICLES_POTION, PARTICLES_REDSTONE, PARTICLES_SMOKE, PARTICLES_VOID, PARTICLES_WATER,
                    PARTICLES_OTHER);

    public static final Page HUD = new Page("HUD")
            .group("Overlay", HUD_FRAME_RATE, HELD_ITEM_TOOLTIPS, VIGNETTE)
            .group("Debug Info", SHOW_FPS, FPS_CORNER, STEADY_DEBUG);

    public static final Page RESOURCE_PACKS = new Page("Resource Packs")
            .group("Blocks & Items", CONNECTED_TEXTURES, CUSTOM_ITEMS, EMISSIVE_TEXTURES)
            .group("Entities", RANDOM_ENTITIES, CUSTOM_ENTITY_MODELS)
            .group("World", CUSTOM_SKY, CUSTOM_COLORS)
            .group("Interface", CUSTOM_FONTS, CUSTOM_GUIS);

    public static final Page PERFORMANCE = new Page("Performance")
            .group("Chunk Building", CHUNK_THREADS, CHUNK_MESHER, MOD_BLOCK_THREADS, ALWAYS_DEFER)
            .group("Culling", OCCLUSION_CULLING, FOG_OCCLUSION, FACE_CULLING, ENTITY_CULLING, BLOCK_ENTITY_CULLING, "ADVANCED_OPENGL")
            .group("Drawing", COMPACT_TERRAIN, "USE_VBO", FAST_CHESTS, FAST_SIGN_TEXT, FAST_ITEM_FRAMES, RENDER_AHEAD);

    /** The tabs of the settings screen, in order. */
    public static final List<Page> TABS = List.of(GENERAL, QUALITY, SKY_WEATHER, ENTITIES, ANIMATIONS, PARTICLES, HUD,
            RESOURCE_PACKS, PERFORMANCE);

    /** Options that do nothing on 1.7.10, and on 1.8.9: that version's screen leaves them out. */
    public static final Set<Option> NOT_ON_1_7_10 = Set.of(ARMOR_STANDS, EMISSIVE_TEXTURES, CUSTOM_ENTITY_MODELS);
    public static final Set<Option> NOT_ON_1_8_9 = Set.of(WATER, DROPPED_ITEMS, MOD_BLOCK_THREADS);

    /** Tooltips of the game's options on the mod's pages, by {@code GameSettings.Options} name. */
    private static final Map<String, String> VANILLA_TOOLTIPS = Map.ofEntries(
            Map.entry("GRAPHICS", "Fancy has see-through leaves, better water and more. Fast gives more FPS. Settings"
                    + " set to Default follow this one."),
            Map.entry("RENDER_DISTANCE", "How far you can see, in chunks. Higher values lower your FPS and use more"
                    + " memory."),
            Map.entry("AMBIENT_OCCLUSION", "Smooth lighting on blocks, with soft shadows in corners."),
            Map.entry("FRAMERATE_LIMIT", "The highest frame rate the game can reach."),
            Map.entry("ENABLE_VSYNC", "Matches the frame rate to your monitor, which prevents screen tearing but adds"
                    + " some input lag."),
            Map.entry("VIEW_BOBBING", "The camera and your hand sway when you walk."),
            Map.entry("GUI_SCALE", "The size of menus and the HUD."),
            Map.entry("GAMMA", "How bright dark areas are. The middle of the slider is Bright, the game's highest. +1200%"
                    + " is fullbright: nothing is dark."),
            Map.entry("USE_FULLSCREEN", "Plays the game in fullscreen. You can also press F11."),
            Map.entry("PARTICLES", "How many particles are shown overall. The types below can be turned off one by one."),
            Map.entry("MIPMAP_LEVELS", "Uses smaller textures for distant blocks, so they don't flicker. Higher values"
                    + " look smoother."),
            Map.entry("ADVANCED_OPENGL", "Asks the graphics card which chunks are hidden and skips them. Can be slower"
                    + " on some graphics cards."),
            Map.entry("ANAGLYPH", "3D effect for red and cyan glasses."),
            Map.entry("USE_VBO", "Stores chunks on the graphics card, which is usually faster."),
            Map.entry("BLOCK_ALTERNATIVES", "Uses random variations of blocks such as grass and stone, so large areas"
                    + " look less repetitive."));

    /** What the game's options cost, by name, as {@link Setting#impact()} and {@link Setting#flags()} say. */
    private static final Map<String, Setting.Impact> VANILLA_IMPACTS = Map.of(
            "RENDER_DISTANCE", Setting.Impact.HIGH, "GRAPHICS", Setting.Impact.HIGH, "AMBIENT_OCCLUSION", Setting.Impact.LOW,
            "PARTICLES", Setting.Impact.MEDIUM, "MIPMAP_LEVELS", Setting.Impact.LOW,
            "ADVANCED_OPENGL", Setting.Impact.VARIES, "ANAGLYPH", Setting.Impact.HIGH);
    private static final Map<String, Setting.Flag> VANILLA_FLAGS = Map.of(
            "GRAPHICS", Setting.Flag.REBUILDS_CHUNKS, "AMBIENT_OCCLUSION", Setting.Flag.REBUILDS_CHUNKS,
            "ADVANCED_OPENGL", Setting.Flag.REBUILDS_CHUNKS, "USE_VBO", Setting.Flag.REBUILDS_CHUNKS,
            "BLOCK_ALTERNATIVES", Setting.Flag.REBUILDS_CHUNKS, "MIPMAP_LEVELS", Setting.Flag.RELOADS_RESOURCES,
            "ANAGLYPH", Setting.Flag.RELOADS_RESOURCES);

    static {
        describe(Setting.Impact.LOW, CLOUDS, CLOUD_DISTANCE, SKY, SUN_MOON, STARS, FOG_OVERWORLD, FOG_NETHER, FOG_END, RAIN, VIGNETTE, ENTITY_SHADOWS,
                DROPPED_ITEMS, ANIMATE_WATER, ANIMATE_LAVA, ANIMATE_FIRE, ANIMATE_PORTAL, ANIMATE_OTHER, PARTICLES_EXPLOSION,
                PARTICLES_SMOKE, PARTICLES_FLAME, PARTICLES_REDSTONE, PARTICLES_WATER, PARTICLES_POTION, PARTICLES_PORTAL,
                PARTICLES_VOID, PARTICLES_BLOCK, PARTICLES_CRIT, PARTICLES_FIREWORK, PARTICLES_OTHER, CUSTOM_SKY, CUSTOM_FONTS,
                RANDOM_ENTITIES, CUSTOM_ENTITY_MODELS, ANISOTROPY, BEACON_BEAMS, ENCHANTING_BOOK, PISTONS, ITEM_FRAMES,
                ARMOR_STANDS, PAINTINGS, SHOW_CAPES, NAME_TAGS, SIGN_TEXT, SHOW_FPS, FPS_CORNER, STEADY_DEBUG, HELD_ITEM_TOOLTIPS,
                MINIMAL_BOBBING, BORDERLESS_FULLSCREEN);
        describe(Setting.Impact.LOW, Setting.Flag.REBUILDS_CHUNKS, CUSTOM_COLORS, CONNECTED_TEXTURES, BETTER_GRASS,
                BETTER_SNOW, SMOOTH_BIOMES, SWAMP_COLORS, NATURAL_TEXTURES);
        describe(Setting.Impact.LOW, Setting.Flag.RELOADS_RESOURCES, CUSTOM_ITEMS);
        describe(Setting.Impact.MEDIUM, ENTITY_DISTANCE, DYNAMIC_LIGHTS, PARTICLE_LIMIT);
        describe(Setting.Impact.MEDIUM, Setting.Flag.REBUILDS_CHUNKS, TREES, LEAVES_CULLING, CHUNK_MESHER, MOD_BLOCK_THREADS, FAST_CHESTS);
        describe(Setting.Impact.MEDIUM, WATER, TRANSLUCENT_BLOCKS, ALWAYS_DEFER, FOG_OCCLUSION, ENTITY_CULLING, BLOCK_ENTITY_CULLING,
                FAST_SIGN_TEXT, FAST_ITEM_FRAMES);
        describe(Setting.Impact.LOW, Setting.Flag.VULKAN, ANIMATE_VISIBLE, RENDER_AHEAD);
        describe(Setting.Impact.MEDIUM, Setting.Flag.VULKAN, HUD_FRAME_RATE);
        describe(Setting.Impact.LOW, UNFOCUSED_FRAME_RATE, IDLE_FRAME_RATE, IDLE_AFTER);
        describe(Setting.Impact.HIGH, Setting.Flag.VULKAN, ANTIALIASING);
        describe(Setting.Impact.MEDIUM, Setting.Flag.RELOADS_RESOURCES, EMISSIVE_TEXTURES);
        describe(Setting.Impact.HIGH, Setting.Flag.REBUILDS_CHUNKS, CHUNK_THREADS);
        describe(Setting.Impact.HIGH, OCCLUSION_CULLING);
        describe(Setting.Impact.MEDIUM, Setting.Flag.VULKAN, COMPACT_TERRAIN, FACE_CULLING);
        for (Option option : List.of(UNCAPPED, MIPMAP_TYPE, MOD_SHADERS)) {
            option.describe(Setting.Impact.LOW, Setting.Flag.VULKAN);
        }
        load();
    }

    private static void describe(Setting.Impact impact, Option... options) {
        for (Option option : options) {
            option.describe(impact);
        }
    }

    private static void describe(Setting.Impact impact, Setting.Flag flag, Option... options) {
        for (Option option : options) {
            option.describe(impact, flag);
        }
    }

    /** The tooltip of a game option shown on a page, or {@code null}. */
    public static String vanillaTooltip(String name) {
        return VANILLA_TOOLTIPS.get(name);
    }

    /** What a game option costs, or {@code null}. */
    public static Setting.Impact vanillaImpact(String name) {
        return VANILLA_IMPACTS.get(name);
    }

    /** What applying a change of a game option does, or {@code null}. */
    public static Setting.Flag vanillaFlag(String name) {
        return VANILLA_FLAGS.get(name);
    }

    private Options() {
    }

    private static IntOption fog(String key, String label, String where) {
        return new IntOption(key, label, FOG_DEFAULT, FOG_OFF, 1, FOG_DEFAULT,
                value -> value == FOG_DEFAULT ? "Default" : value == FOG_OFF ? "OFF" : value + (value == 1 ? " chunk" : " chunks"),
                "Where fog ends in " + where + ". Default is the same as vanilla. OFF removes it. Fog under water, in lava and"
                        + " from blindness stays the same.");
    }

    /** The fog distance option of a dimension, by the game's dimension id (0 the Overworld, -1 the Nether, 1 the End). */
    public static IntOption fog(int dimension) {
        return dimension == -1 ? FOG_NETHER : dimension == 1 ? FOG_END : FOG_OVERWORLD;
    }

    private static BoolOption particles(String label, String key, String tooltip) {
        return new BoolOption("particles." + key, label, true, tooltip);
    }

    private static <T extends Option> T add(T option) {
        ALL.add(option);
        return option;
    }

    /** Called by every option that changes. */
    static void changed() {
        dirty = true;
    }

    /** The game's directory, where {@code config} and {@code shaderpacks} are. */
    public static Path gameDirectory() {
        return (Launch.minecraftHome != null ? Launch.minecraftHome : new File(".")).toPath();
    }

    private static File file() {
        return gameDirectory().resolve("config/ichor.properties").toFile();
    }

    /** The saved settings; {@code -Dichor.option.<key>=<value>} overrides one (for test runs). */
    private static void load() {
        File file = file();
        Properties properties = new Properties();
        if (file.isFile()) {
            try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
                properties.load(reader);
            } catch (IOException e) {
                LOG.warn("Ichor couldn't read " + file + " (" + e + "); its settings start at their defaults");
            }
        }
        // Settings of older versions that others took over.
        if ("false".equals(properties.getProperty("fog")) && !properties.containsKey(FOG_OVERWORLD.key)) {
            for (IntOption fog : List.of(FOG_OVERWORLD, FOG_NETHER, FOG_END)) {
                properties.setProperty(fog.key, Integer.toString(FOG_OFF));
            }
        }
        if ("true".equals(properties.getProperty("showFps")) && !properties.containsKey(SHOW_FPS.key)) {
            properties.setProperty(SHOW_FPS.key, FpsOverlay.BASIC.name());
        }
        shaderPack = properties.getProperty(SHADER_PACK, "").trim();
        for (Option option : ALL) {
            String value = System.getProperty("ichor.option." + option.key, properties.getProperty(option.key));
            if (value != null) {
                option.load(value.trim());
            }
        }
    }

    /** Sets the option {@code key} from its saved form, as if changed on the screen (the {@code option} debug command). */
    public static void set(String key, String value) {
        for (Option option : ALL) {
            if (option.key.equals(key)) {
                option.load(value);
                option.changed();
                return;
            }
        }
        LOG.warn("Ichor: no option " + key);
    }

    /** Every option's value in its saved form, to put back with {@link #restore} (between bundled test scenes). */
    public static Map<String, String> snapshot() {
        Map<String, String> values = new java.util.HashMap<>();
        for (Option option : ALL) {
            values.put(option.key, option.save());
        }
        return values;
    }

    /** Sets every option that differs from {@code values} (a {@link #snapshot}) back, as the screen would. */
    public static void restore(Map<String, String> values) {
        for (Option option : ALL) {
            String value = values.get(option.key);
            if (value != null && !value.equals(option.save())) {
                option.load(value);
                option.changed();
            }
        }
    }

    public static String shaderPack() {
        return shaderPack;
    }

    /** Keeps the shader pack's name for the next start; {@code patch.ShaderWorld.choose} is what changes it now. */
    public static void shaderPack(String name) {
        if (!shaderPack.equals(name)) {
            shaderPack = name;
            dirty = true;
            save();
        }
    }

    /** Writes the settings if any changed since the last save. */
    public static void save() {
        if (!dirty) {
            return;
        }
        dirty = false;
        File file = file();
        TreeMap<String, String> values = new TreeMap<>();
        for (Option option : ALL) {
            values.put(option.key, option.save());
        }
        values.put(SHADER_PACK, shaderPack);
        try {
            Files.createDirectories(file.getParentFile().toPath());
            try (Writer writer = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8)) {
                writer.write("# Ichor's video settings (Options > Video Settings in the game)\n");
                for (var entry : values.entrySet()) {
                    writer.write(entry.getKey() + "=" + entry.getValue() + "\n");
                }
            }
        } catch (IOException e) {
            LOG.warn("Ichor couldn't save its settings to " + file + ": " + e);
        }
    }
}
