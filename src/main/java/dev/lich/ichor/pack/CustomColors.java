package dev.lich.ichor.pack;

import dev.lich.ichor.options.GameSetting;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.StringTokenizer;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resource packs' custom colours in OptiFine's format, as OptiFine on 1.7.10 and 1.8.9 read them:
 * {@code mcpatcher/color.properties}, the colour maps in {@code mcpatcher/colormap/} (water, swamp grass and leaves,
 * spruce and birch leaves, sky, fog, underwater, redstone, stems, per-block maps, ...) and the lightmaps in
 * {@code mcpatcher/lightmap/}.
 * <p>
 * This class reads them ({@link #load}, on every resource reload and when the Custom Colors setting changes) and does
 * the arithmetic that doesn't name a game class: the colour map lookups, the lightmap, the sky and fog colour
 * conversions and their fading. Each version's {@code pack.Colors} asks the world (biomes, blocks) and hooks the game.
 * What's loaded never changes afterwards, so the chunk builder threads read it freely.
 */
public final class CustomColors {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final String MAPS = "mcpatcher/colormap/";
    private static final Pattern BLOCK_ID_NAME = Pattern.compile("^block([0-9]+).*$");

    /** Colour map formats. */
    public static final int VANILLA = 0;
    public static final int GRID = 1;
    public static final int FIXED = 2;

    /** What reading the packs needs from the version. */
    public interface Host {
        /** Whether the 1.8.9 rules apply, else the 1.7.10 ones. */
        boolean rules189();

        /** A pack file's contents (a path within assets/minecraft), or null if no pack nor the game has it. */
        InputStream open(String path) throws IOException;

        /** The enabled packs' files, for the folders the 1.8.9 rules list. */
        PackFiles files();

        /** The blocks a 1.8.9 block list names ({@code stone grass:snowy=false 35:1-3 ...}), or null. */
        Ctm.MatchBlock[] parseBlocks(String value);

        /** The id of the block registered under this name ({@code stone}, {@code minecraft:stone}), or -1. */
        int blockId(String name);
    }

    private static volatile CustomColors current = new CustomColors(false);

    // Everything below is set while loading and only read afterwards.

    public final boolean rules189;
    /** Whether the Custom Colors setting was on when this was loaded (water.png counts either way, as in OptiFine). */
    public boolean on;
    public Colormap water;
    public Colormap pine;
    public Colormap birch;
    public Colormap swampGrass;
    public Colormap swampFoliage;
    public Colormap sky;
    public Colormap fog;
    public Colormap underwater;
    public Colormap underlava;
    public Colormap redstone;
    public Colormap xpOrb;
    public Colormap durability;
    public Colormap stem;
    public Colormap pumpkinStem;
    public Colormap melonStem;
    public Colormap mycelium;
    /** 1.7.10: the game's own grass and foliage colour maps, from the top pack. */
    public Colormap grass;
    public Colormap foliage;
    /** By dimension. */
    public final Map<Integer, Lightmaps> lightmaps = new HashMap<>();
    /** 1.8.9: by block id, the colour maps whose blocks include it, files first, in OptiFine's order. */
    private Colormap[][] blockMaps;
    /** 1.7.10: by block id 0..255, the palette per metadata ({@code [0]} for all of them when 1 long), -1 for none. */
    private int[][] palettes;
    private Colormap[] paletteMaps;
    /** Whether a color.properties was there (1.7.10 then takes the pack's way for every block colour). */
    public boolean properties;

    public int lilypad = -1;
    public int particleWater = -1;
    public int particlePortal = -1;
    public int xpBar = -1;
    public int sign = -1;
    public int xpOrbTime = -1;
    /** Colours as floats 0..1, or null. */
    public float[] fogNether;
    public float[] fogEnd;
    public float[] skyEnd;
    /** {@code text.code.0} to {@code 31}, -1 where not set. */
    public final int[] textCodes = new int[32];
    public final Map<String, Integer> potions = new HashMap<>();
    public final Map<String, Integer> eggShells = new HashMap<>();
    public final Map<String, Integer> eggSpots = new HashMap<>();
    public final Map<String, Integer> sheep = new HashMap<>();
    public final Map<String, Integer> collars = new HashMap<>();
    /** {@code map.<name>}, by MapColor index. */
    public final Map<Integer, Integer> mapColors = new HashMap<>();
    /** The pack's {@code clouds=}: 0 off, 1 fast, 2 fancy, -1 none. */
    public int clouds = -1;

    private CustomColors(boolean rules189) {
        this.rules189 = rules189;
        java.util.Arrays.fill(textCodes, -1);
    }

    /** What's loaded now. */
    public static CustomColors get() {
        return current;
    }

    /** Reads the packs now on; {@code on} is the Custom Colors setting. */
    public static void load(Host host, boolean on) {
        CustomColors colors = new CustomColors(host.rules189());
        colors.on = on;
        try {
            colors.read(host);
        } catch (RuntimeException e) {
            LOG.error("Ichor: can't read the resource packs' custom colours", e);
            colors = new CustomColors(host.rules189());
        }
        current = colors;
    }

    // Reading

    private int defaultFormat = VANILLA;

    private void read(Host host) {
        Properties props = properties(host, "mcpatcher/color.properties");
        if (rules189 && props != null) {
            String format = props.getProperty("palette.format");
            if (format != null) {
                int parsed = format(format);
                if (parsed < 0) {
                    LOG.warn("Ichor: color.properties: unknown palette.format {}", format);
                } else {
                    defaultFormat = parsed;
                }
            }
        }
        if (props != null) {
            String value = props.getProperty("clouds");
            if (value != null) {
                clouds = switch (value.trim().toLowerCase(java.util.Locale.ROOT)) {
                    case "fast" -> 1;
                    case "fancy" -> 2;
                    case "off" -> 0;
                    default -> -1;
                };
            }
        }
        water = map(host, 256, "water.png", "watercolorX.png");
        if (!rules189) {
            grass = image(host, "textures/colormap/grass.png", 65536);
            foliage = image(host, "textures/colormap/foliage.png", 65536);
        }
        if (!on) {
            return;
        }
        pine = map(host, 256, "pine.png", "pinecolor.png");
        birch = map(host, 256, "birch.png", "birchcolor.png");
        swampGrass = map(host, 256, "swampgrass.png", "swampgrasscolor.png");
        swampFoliage = map(host, 256, "swampfoliage.png", "swampfoliagecolor.png");
        sky = map(host, 256, "sky0.png", "skycolor0.png");
        fog = map(host, 256, "fog0.png", "fogcolor0.png");
        underwater = map(host, 256, "underwater.png", "underwatercolor.png");
        redstone = map(host, 16, "redstone.png", "redstonecolor.png");
        stem = map(host, 8, "stem.png", "stemcolor.png");
        mycelium = map(host, -1, "myceliumparticle.png", "myceliumparticlecolor.png");
        if (rules189) {
            underlava = map(host, 256, "underlava.png", "underlavacolor.png");
            xpOrb = map(host, -1, "xporb.png");
            durability = map(host, -1, "durability.png");
            pumpkinStem = map(host, -1, "pumpkinstem.png");
            melonStem = map(host, -1, "melonstem.png");
        }
        readLightmaps(host);
        if (props != null) {
            properties = true;
            readProperties(host, props);
        }
        if (rules189) {
            readBlockMaps(host, props);
        }
        int count = (water != null ? 1 : 0) + (pine != null ? 1 : 0) + (birch != null ? 1 : 0) + (swampGrass != null ? 1 : 0)
                + (swampFoliage != null ? 1 : 0) + (sky != null ? 1 : 0) + (fog != null ? 1 : 0) + (underwater != null ? 1 : 0)
                + (underlava != null ? 1 : 0) + (redstone != null ? 1 : 0) + (stem != null ? 1 : 0) + (mycelium != null ? 1 : 0)
                + (xpOrb != null ? 1 : 0) + (durability != null ? 1 : 0);
        if (count > 0 || properties || !lightmaps.isEmpty()) {
            LOG.info("Ichor: custom colours: {} colour maps, {} lightmaps{}", count, lightmaps.size(),
                    properties ? ", color.properties" : "");
        }
    }

    /** A fixed-name colour map in mcpatcher/colormap: the first of {@code names} there. */
    private Colormap map(Host host, int nominal, String... names) {
        for (String name : names) {
            Colormap map;
            if (rules189) {
                map = colormap(host, MAPS + name);
            } else {
                int pixels = nominal == 256 ? 65536 : nominal;
                map = image(host, MAPS + name, pixels);
            }
            if (map != null) {
                return map;
            }
        }
        return null;
    }

    /**
     * 1.7.10: a colour map straight from an image, which must have {@code pixels} pixels (-1: any); maps of 65536 are
     * read as 256 wide whatever their shape.
     */
    private Colormap image(Host host, String path, int pixels) {
        int[] argb = pixels(host, path);
        if (argb == null) {
            return null;
        }
        int width = argb[argb.length - 2];
        int height = argb[argb.length - 1];
        int[] colors = java.util.Arrays.copyOf(argb, argb.length - 2);
        if (pixels > 0 && colors.length != pixels) {
            LOG.warn("Ichor: {} has {} pixels, not {}", path, colors.length, pixels);
            return null;
        }
        if (pixels == 65536) {
            width = 256;
            height = 256;
        }
        return new Colormap(path, VANILLA, colors, width, height);
    }

    /**
     * 1.8.9: the colour map of an image, with the format and the rest from a .properties file of the same name if there
     * is one.
     */
    private Colormap colormap(Host host, String path) {
        if (!exists(host, path)) {
            return null;
        }
        String propertiesPath = path.endsWith(".png") ? path.substring(0, path.length() - 4) + ".properties" : path + ".properties";
        Properties props = properties(host, propertiesPath);
        if (props != null) {
            return colormap(host, propertiesPath, props);
        }
        props = new Properties();
        props.setProperty("source", path);
        return colormap(host, path, props);
    }

    /** A colour map from its properties ({@code path} the .properties or the image), or null if it isn't valid. */
    private Colormap colormap(Host host, String path, Properties props) {
        int slash = path.lastIndexOf('/');
        String basePath = slash < 0 ? "" : path.substring(0, slash);
        String name = path.substring(slash + 1);
        int dot = name.lastIndexOf('.');
        if (dot >= 0) {
            name = name.substring(0, dot);
        }
        String formatValue = props.getProperty("format");
        int format = formatValue == null ? defaultFormat : format(formatValue.trim());
        if (format < 0) {
            LOG.warn("Ichor: {}: unknown format {}", path, formatValue);
            return null;
        }
        String source = props.getProperty("source");
        source = source != null ? source(source, basePath) : basePath.isEmpty() ? name : basePath + "/" + name;
        int color = hex(props.getProperty("color"), path, "color");
        int yVariance = count(props.getProperty("yVariance"), path);
        int yOffset = count(props.getProperty("yOffset"), path);
        Colormap map;
        if (format == FIXED) {
            map = new Colormap(path, FIXED, null, 0, 0);
            map.color = color >= 0 ? color : 0xFFFFFF;
        } else {
            int[] argb = pixels(host, source + ".png");
            if (argb == null || argb.length <= 2) {
                LOG.warn("Ichor: {}: can't read {}.png", path, source);
                return null;
            }
            int width = argb[argb.length - 2];
            int height = argb[argb.length - 1];
            if (width <= 0 || height <= 0) {
                return null;
            }
            map = new Colormap(path, format, java.util.Arrays.copyOf(argb, argb.length - 2), width, height);
            map.yVariance = yVariance;
            map.yOffset = yOffset;
            map.color = color >= 0 ? color : format == VANILLA ? map.at(127, 127) : map.grid(1, 0, 64, 0);
        }
        map.name = name;
        String blocks = props.getProperty("blocks");
        if (blocks != null) {
            map.blocks = host.parseBlocks(blocks);
        }
        return map;
    }

    /** 1.8.9's {@code source=}: relative to the properties file unless it starts in a known folder. */
    private static String source(String value, String basePath) {
        String path = stripPng(value.trim());
        path = fixPath(path, basePath);
        if (!path.startsWith(basePath) && !path.startsWith("textures/") && !path.startsWith("mcpatcher/")) {
            path = basePath + "/" + path;
        }
        path = stripPng(path);
        if (path.startsWith("/")) {
            path = path.substring(1);
        }
        return path;
    }

    private static String stripPng(String path) {
        return path.endsWith(".png") ? path.substring(0, path.length() - 4) : path;
    }

    /** A path in a properties file, resolved against the file. */
    static String fixPath(String path, String basePath) {
        if (path.startsWith("assets/minecraft/")) {
            return path.substring("assets/minecraft/".length());
        }
        if (path.startsWith("./")) {
            return basePath + "/" + path.substring(2);
        }
        if (path.startsWith("/~")) {
            path = path.substring(1);
        }
        if (path.startsWith("~/")) {
            return "mcpatcher/" + path.substring(2);
        }
        if (path.startsWith("/")) {
            return "mcpatcher/" + path.substring(1);
        }
        return path;
    }

    private static int format(String value) {
        return switch (value) {
            case "vanilla" -> VANILLA;
            case "grid" -> GRID;
            case "fixed" -> FIXED;
            default -> -1;
        };
    }

    private void readLightmaps(Host host) {
        if (!rules189) {
            for (int dimension = -1; dimension <= 1; dimension++) {
                Lightmap map = lightmap(host, "mcpatcher/lightmap/world" + dimension + ".png");
                if (map != null) {
                    lightmaps.put(dimension, new Lightmaps(map, null, null));
                }
            }
            return;
        }
        String folder = "mcpatcher/lightmap/";
        for (String path : host.files().list(folder + "world", ".png")) {
            String name = path.substring(folder.length(), path.length() - 4);
            int dimension;
            try {
                dimension = Integer.parseInt(name.substring("world".length()).trim());
            } catch (NumberFormatException e) {
                if (!name.endsWith("_rain") && !name.endsWith("_thunder")) {
                    LOG.warn("Ichor: lightmap {}: no dimension number", path);
                }
                continue;
            }
            Lightmap normal = lightmap(host, path);
            if (normal == null) {
                continue;
            }
            String base = path.substring(0, path.length() - 4);
            Lightmap rain = lightmap(host, base + "_rain.png");
            Lightmap thunder = lightmap(host, base + "_thunder.png");
            if (rain != null || thunder != null) {
                if (rain == null) {
                    rain = normal;
                }
                if (thunder == null) {
                    thunder = rain;
                }
            }
            lightmaps.put(dimension, new Lightmaps(normal, rain, thunder));
        }
    }

    private Lightmap lightmap(Host host, String path) {
        int[] argb = pixels(host, path);
        if (argb == null) {
            return null;
        }
        int width = argb[argb.length - 2];
        int height = argb[argb.length - 1];
        if (width < 16 || (height != 32 && height != 64) && height < 32) {
            LOG.warn("Ichor: lightmap {} is {}x{}: at least 16 wide and 32 or 64 high", path, width, height);
            return null;
        }
        return new Lightmap(java.util.Arrays.copyOf(argb, argb.length - 2), width, height);
    }

    private void readProperties(Host host, Properties props) {
        lilypad = hex(props.getProperty("lilypad"), "color.properties", "lilypad");
        particleWater = hex(props.getProperty("particle.water"), "color.properties", "particle.water");
        if (particleWater < 0) {
            particleWater = hex(props.getProperty("drop.water"), "color.properties", "drop.water");
        }
        particlePortal = hex(props.getProperty("particle.portal"), "color.properties", "particle.portal");
        fogNether = vec(hex(props.getProperty("fog.nether"), "color.properties", "fog.nether"));
        fogEnd = vec(hex(props.getProperty("fog.end"), "color.properties", "fog.end"));
        skyEnd = vec(hex(props.getProperty("sky.end"), "color.properties", "sky.end"));
        Map<String, String> palettes = new LinkedHashMap<>();
        for (String key : new java.util.TreeSet<>(props.stringPropertyNames())) {
            String value = props.getProperty(key);
            if (key.startsWith("text.code.")) {
                try {
                    int code = Integer.parseInt(key.substring("text.code.".length()));
                    if (code >= 0 && code < 32) {
                        textCodes[code] = hex(value, "color.properties", key);
                        continue;
                    }
                } catch (NumberFormatException e) {
                    // warned below
                }
                LOG.warn("Ichor: color.properties: no text colour code {}", key);
            } else if (key.startsWith("palette.block.")) {
                palettes.put(key.substring("palette.block.".length()), value);
            } else if (rules189) {
                m5Key(key, value);
            }
        }
        if (rules189) {
            paletteValues = palettes;
        } else {
            readPalettes(host, palettes);
        }
    }

    private void m5Key(String key, String value) {
        if (key.equals("text.xpbar")) {
            xpBar = hex(value, "color.properties", key);
        } else if (key.equals("text.sign")) {
            sign = hex(value, "color.properties", key);
        } else if (key.equals("xporb.time")) {
            try {
                xpOrbTime = Integer.parseInt(value.trim());
            } catch (NumberFormatException e) {
                LOG.warn("Ichor: color.properties: xporb.time {} isn't a number", value);
            }
        } else if (key.startsWith("potion.")) {
            put(potions, key.substring("potion.".length()), value, key);
        } else if (key.startsWith("egg.shell.")) {
            put(eggShells, key.substring("egg.shell.".length()), value, key);
        } else if (key.startsWith("egg.spots.")) {
            put(eggSpots, key.substring("egg.spots.".length()), value, key);
        } else if (key.startsWith("sheep.")) {
            put(sheep, dye(key.substring("sheep.".length())), value, key);
        } else if (key.startsWith("collar.")) {
            put(collars, dye(key.substring("collar.".length())), value, key);
        } else if (key.startsWith("map.")) {
            int index = mapIndex(key.substring("map.".length()));
            int color = hex(value, "color.properties", key);
            if (index >= 0 && color >= 0) {
                mapColors.put(index, color);
            }
        }
    }

    private static void put(Map<String, Integer> map, String name, String value, String key) {
        int color = hex(value, "color.properties", key);
        if (color >= 0) {
            map.put(name, color);
        }
    }

    private static String dye(String name) {
        return name.equals("lightBlue") ? "light_blue" : name;
    }

    private static final String[] MAP_NAMES = {"air", "grass", "sand", "cloth", "tnt", "ice", "iron", "foliage", "snow",
            "clay", "dirt", "stone", "water", "wood", "quartz", "adobe", "magenta", "light_blue", "yellow", "lime", "pink",
            "gray", "silver", "cyan", "purple", "blue", "brown", "green", "red", "black", "gold", "diamond", "lapis",
            "emerald", "podzol", "netherrack"};

    private static int mapIndex(String name) {
        switch (name) {
            case "white":
                return 8;
            case "orange":
                return 15;
            case "lightBlue":
                return 17;
            default:
                break;
        }
        for (int i = 0; i < MAP_NAMES.length; i++) {
            if (MAP_NAMES[i].equals(name)) {
                return i;
            }
        }
        return -1;
    }

    /** 1.8.9: color.properties' palettes, read with the per-block maps. */
    private Map<String, String> paletteValues = Map.of();

    /** 1.8.9's per-block colour maps: the files in colormap/custom and colormap/blocks, then the palettes. */
    private void readBlockMaps(Host host, Properties props) {
        List<Colormap> maps = new ArrayList<>();
        PackFiles files = host.files();
        List<String> paths = new ArrayList<>(files.list(MAPS + "custom/", ".properties"));
        paths.addAll(files.list(MAPS + "blocks/", ".properties"));
        paths.sort(null);
        for (String path : paths) {
            Properties map = properties(host, path);
            if (map == null) {
                continue;
            }
            Colormap colormap = colormap(host, path, map);
            if (colormap == null) {
                continue;
            }
            if (colormap.blocks == null) {
                colormap.blocks = derivedBlocks(host, colormap.name);
            }
            if (colormap.blocks == null) {
                LOG.warn("Ichor: {}: no blocks to colour", path);
                continue;
            }
            maps.add(colormap);
        }
        for (Map.Entry<String, String> palette : paletteValues.entrySet()) {
            String image = fixPath(palette.getKey(), "mcpatcher");
            Colormap colormap = colormap(host, image);
            if (colormap == null) {
                LOG.warn("Ichor: color.properties: no palette {}", image);
                continue;
            }
            Ctm.MatchBlock[] blocks = host.parseBlocks(palette.getValue());
            if (blocks == null) {
                LOG.warn("Ichor: color.properties: palette {} names no blocks", image);
                continue;
            }
            colormap.blocks = colormap.blocks == null ? blocks : concat(colormap.blocks, blocks);
            maps.add(colormap);
        }
        if (maps.isEmpty()) {
            return;
        }
        Map<Integer, List<Colormap>> byId = new TreeMap<>();
        for (Colormap map : maps) {
            java.util.Set<Integer> ids = new java.util.LinkedHashSet<>();
            for (Ctm.MatchBlock block : map.blocks) {
                if (block.id() >= 0) {
                    ids.add(block.id());
                }
            }
            for (int id : ids) {
                byId.computeIfAbsent(id, k -> new ArrayList<>()).add(map);
            }
        }
        int size = 0;
        for (int id : byId.keySet()) {
            size = Math.max(size, id + 1);
        }
        blockMaps = new Colormap[size][];
        byId.forEach((id, list) -> blockMaps[id] = list.toArray(new Colormap[0]));
        LOG.info("Ichor: custom colours: {} block colour maps", maps.size());
    }

    private static Ctm.MatchBlock[] concat(Ctm.MatchBlock[] a, Ctm.MatchBlock[] b) {
        Ctm.MatchBlock[] all = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, all, a.length, b.length);
        return all;
    }

    /** The blocks a per-block map is for when it doesn't say: by its name, a block name, {@code block<id>} or a list. */
    private static Ctm.MatchBlock[] derivedBlocks(Host host, String name) {
        int id = host.blockId(name);
        if (id >= 0) {
            return new Ctm.MatchBlock[]{new Ctm.MatchBlock(id, -1)};
        }
        Matcher matcher = BLOCK_ID_NAME.matcher(name);
        if (matcher.matches()) {
            try {
                return new Ctm.MatchBlock[]{new Ctm.MatchBlock(Integer.parseInt(matcher.group(1)), -1)};
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return host.parseBlocks(name);
    }

    /** 1.7.10's palettes: numeric ids 0..255 with an optional metadata, each image 65536 pixels. */
    private void readPalettes(Host host, Map<String, String> values) {
        palettes = new int[256][];
        for (int i = 0; i < 256; i++) {
            palettes[i] = new int[]{-1};
        }
        paletteMaps = new Colormap[values.size()];
        int index = 0;
        for (Map.Entry<String, String> palette : values.entrySet()) {
            int i = index++;
            paletteMaps[i] = image(host, fixPath(palette.getKey(), "mcpatcher"), 65536);
            StringTokenizer tokens = new StringTokenizer(palette.getValue(), " ,;");
            while (tokens.hasMoreTokens()) {
                String token = tokens.nextToken();
                int colon = token.indexOf(':');
                try {
                    int id = Integer.parseInt(colon < 0 ? token : token.substring(0, colon));
                    if (id < 0 || id > 255 || id == 2 || id == 31 || id == 18 || id == 106) {
                        continue;
                    }
                    if (colon < 0) {
                        palettes[id][0] = i;
                    } else {
                        int meta = Integer.parseInt(token.substring(colon + 1));
                        if (meta < 0 || meta > 15) {
                            continue;
                        }
                        if (palettes[id].length == 1) {
                            palettes[id] = new int[16];
                            java.util.Arrays.fill(palettes[id], -1);
                        }
                        palettes[id][meta] = i;
                    }
                } catch (NumberFormatException e) {
                    LOG.warn("Ichor: color.properties: palette block {} isn't an id", token);
                }
            }
        }
    }

    // Lookups for the version's code

    /** 1.8.9: the first per-block colour map for this block, or null. */
    public Colormap blockMap(int id, int meta) {
        Colormap[][] maps = blockMaps;
        if (maps == null || id < 0 || id >= maps.length || maps[id] == null) {
            return null;
        }
        for (Colormap map : maps[id]) {
            for (Ctm.MatchBlock block : map.blocks) {
                if (block.matches(id, meta)) {
                    return map;
                }
            }
        }
        return null;
    }

    /** 1.8.9: whether any per-block colour maps are loaded. */
    public boolean hasBlockMaps() {
        return blockMaps != null;
    }

    /** 1.7.10: the palette for this block, or null. */
    public Colormap palette(int id, int meta) {
        if (palettes == null || id < 0 || id >= 256) {
            return null;
        }
        int[] entry = palettes[id];
        int index = entry.length > 1 ? entry[meta & 15] : entry[0];
        return index >= 0 ? paletteMaps[index] : null;
    }

    /** 1.8.9: whether grass and leaves keep the game's own colours. */
    public boolean defaultGrassFoliage() {
        return pine == null && birch == null && swampGrass == null && swampFoliage == null;
    }

    /** 1.7.10: whether blocks keep the game's own colours. */
    public boolean defaultBlockColors() {
        return defaultGrassFoliage() && palettes == null;
    }

    /** The sky colour as both versions compute it: the map's colour scaled by how far the game's is from noon's. */
    public static void skyColor(int color, float[] rgb) {
        rgb[0] = (color >> 16 & 255) / 255.0f * (rgb[0] / 0.5f);
        rgb[1] = (color >> 8 & 255) / 255.0f * (rgb[1] / 0.66275f);
        rgb[2] = (color & 255) / 255.0f * rgb[2];
    }

    /** The fog colour likewise. */
    public static void fogColor(int color, float[] rgb) {
        rgb[0] = (color >> 16 & 255) / 255.0f * (rgb[0] / 0.753f);
        rgb[1] = (color >> 8 & 255) / 255.0f * (rgb[1] / 0.8471f);
        rgb[2] = (color & 255) / 255.0f * rgb[2];
    }

    /** A hash of a position, for grid maps' y variance. */
    public static int intHash(int x) {
        x = x ^ 61 ^ x >> 16;
        x += x << 3;
        x ^= x >> 4;
        x *= 668265261;
        x ^= x >> 15;
        return x;
    }

    /** The average of nine or more colours, channel by channel with integer division. */
    public static int average(int r, int g, int b, int count) {
        return (r / count) << 16 | (g / count) << 8 | b / count;
    }

    // File helpers

    private static boolean exists(Host host, String path) {
        try (InputStream in = host.open(path)) {
            return in != null;
        } catch (IOException e) {
            return false;
        }
    }

    private static Properties properties(Host host, String path) {
        try (InputStream in = host.open(path)) {
            if (in == null) {
                return null;
            }
            Properties props = new Properties();
            props.load(in);
            return props;
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn("Ichor: can't read {}: {}", path, e.toString());
            return null;
        }
    }

    /** An image's pixels as ARGB, row by row, then its width and height; null if there's none. */
    private static int[] pixels(Host host, String path) {
        try (InputStream in = host.open(path)) {
            if (in == null) {
                return null;
            }
            BufferedImage image = ImageIO.read(in);
            if (image == null) {
                LOG.warn("Ichor: {} isn't an image", path);
                return null;
            }
            int width = image.getWidth();
            int height = image.getHeight();
            int[] argb = new int[width * height + 2];
            image.getRGB(0, 0, width, height, argb, 0, width);
            argb[argb.length - 2] = width;
            argb[argb.length - 1] = height;
            return argb;
        } catch (IOException | RuntimeException e) {
            LOG.warn("Ichor: can't read {}: {}", path, e.toString());
            return null;
        }
    }

    /** A colour in hex ({@code 1f3a5c}), -1 if not set or not valid. */
    private static int hex(String value, String file, String key) {
        if (value == null) {
            return -1;
        }
        try {
            return Integer.parseInt(value.trim(), 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            LOG.warn("Ichor: {}: {}={} isn't a colour", file, key, value);
            return -1;
        }
    }

    private static int count(String value, String file) {
        if (value == null) {
            return 0;
        }
        try {
            int count = Integer.parseInt(value.trim());
            if (count >= 0) {
                return count;
            }
        } catch (NumberFormatException e) {
            // warned below
        }
        LOG.warn("Ichor: {}: {} isn't a count", file, value);
        return 0;
    }

    private static float[] vec(int color) {
        return color < 0 ? null : new float[]{(color >> 16 & 255) / 255.0f, (color >> 8 & 255) / 255.0f, (color & 255) / 255.0f};
    }

    /** A colour map: an image looked up by climate (vanilla) or by biome and height (grid), or one colour (fixed). */
    public static final class Colormap {
        public final String path;
        public final int format;
        public String name;
        Ctm.MatchBlock[] blocks;
        public int color;
        public int yVariance;
        public int yOffset;
        public final int width;
        public final int height;
        private final int[] colors;

        Colormap(String path, int format, int[] colors, int width, int height) {
            this.path = path;
            this.format = format;
            this.colors = colors;
            this.width = width;
            this.height = height;
        }

        /** Whether it's one colour everywhere (not smoothed). */
        public boolean constant() {
            return format == FIXED;
        }

        /** Pixels for the maps read along a row (redstone, stems, ...); 1 for a fixed map. */
        public int length() {
            return colors == null ? 1 : colors.length;
        }

        /** Pixel {@code i} of a map read along a row, clamped; a fixed map's colour. */
        public int get(int i) {
            if (colors == null) {
                return color;
            }
            return colors[Math.clamp(i, 0, colors.length - 1)] & 0xFFFFFF;
        }

        public int at(int x, int y) {
            if (colors == null) {
                return color;
            }
            return colors[Math.clamp(y, 0, height - 1) * width + Math.clamp(x, 0, width - 1)] & 0xFFFFFF;
        }

        /** 1.8.9's lookup for a vanilla map: by temperature (already for the height) and rainfall. */
        public int vanilla(float temperature, float rainfall) {
            if (colors == null) {
                return color;
            }
            double t = Math.clamp(temperature, 0.0f, 1.0f);
            double r = Math.clamp(rainfall, 0.0f, 1.0f) * t;
            return at((int) ((1.0 - t) * (width - 1)), (int) ((1.0 - r) * (height - 1)));
        }

        /** 1.7.10's lookup: the same with floats, on a 256 by 256 map. */
        public int lookup1710(float temperature, float rainfall) {
            float t = Math.clamp(temperature, 0.0f, 1.0f);
            float r = Math.clamp(rainfall, 0.0f, 1.0f) * t;
            return colors[(int) ((1.0f - r) * 255.0f) << 8 | (int) ((1.0f - t) * 255.0f)] & 0xFFFFFF;
        }

        /** A grid map's lookup: column the biome id, row the height (varied per column if the map says). */
        public int grid(int biomeId, int x, int y, int z) {
            if (colors == null) {
                return color;
            }
            int row = y - yOffset;
            if (yVariance > 0) {
                int seed = x << 16 + z;
                int hash = intHash(seed);
                row += (hash & 255) % (yVariance * 2 + 1) - yVariance;
            }
            return at(biomeId, row);
        }

        /** A random pixel (mycelium particles). */
        public int random(java.util.Random random) {
            return colors == null ? color : colors[random.nextInt(colors.length)];
        }
    }

    /** A dimension's lightmap, with rain and thunder ones (1.8.9) or null. */
    public record Lightmaps(Lightmap normal, Lightmap rain, Lightmap thunder) {
        /**
         * The game's lightmap ({@code out}, 256 colours) for this moment, or false to leave it to the game. The 1.8.9
         * rules weigh the rain and thunder maps in outside the Nether and the End.
         */
        public boolean compute(int dimension, float sun, boolean lightning, float torch, float gamma, boolean nightVision,
                               float rainStrength, float thunderStrength, int[] out, int[][] scratch) {
            if (rain == null || dimension == -1 || dimension == 1 || rainStrength <= 1.0e-4f && thunderStrength <= 1.0e-4f) {
                return normal.compute(sun, lightning, torch, gamma, nightVision, out);
            }
            float thunder = thunderStrength;
            if (rainStrength > 0) {
                thunder /= rainStrength;
            }
            float[] weights = {1 - rainStrength, rainStrength - thunder, thunder};
            Lightmap[] maps = {normal, rain, this.thunder};
            int[][] buffers = new int[3][];
            float[] used = new float[3];
            int n = 0;
            for (int i = 0; i < 3; i++) {
                if (weights[i] <= 1.0e-4f) {
                    continue;
                }
                int[] buffer = n == 0 ? out : scratch[n - 1];
                if (maps[i].compute(sun, lightning, torch, gamma, nightVision, buffer)) {
                    buffers[n] = buffer;
                    used[n] = weights[i];
                    n++;
                }
            }
            if (n == 2) {
                for (int i = 0; i < 256; i++) {
                    out[i] = 0xFF000000 | mix(buffers[0][i], used[0], buffers[1][i], used[1], 0, 0, 16) << 16
                            | mix(buffers[0][i], used[0], buffers[1][i], used[1], 0, 0, 8) << 8
                            | mix(buffers[0][i], used[0], buffers[1][i], used[1], 0, 0, 0);
                }
            } else if (n == 3) {
                for (int i = 0; i < 256; i++) {
                    out[i] = 0xFF000000 | mix(buffers[0][i], used[0], buffers[1][i], used[1], buffers[2][i], used[2], 16) << 16
                            | mix(buffers[0][i], used[0], buffers[1][i], used[1], buffers[2][i], used[2], 8) << 8
                            | mix(buffers[0][i], used[0], buffers[1][i], used[1], buffers[2][i], used[2], 0);
                }
            }
            return true;
        }

        private static int mix(int a, float wa, int b, float wb, int c, float wc, int shift) {
            return (int) ((a >> shift & 255) * wa + (b >> shift & 255) * wb + (c >> shift & 255) * wc);
        }
    }

    /**
     * A lightmap image: rows 0-15 the sky light levels, its columns the sun's brightness; rows 16-31 the block light
     * levels, its columns the torches' flicker; rows 32-63, if there, the same with Night Vision.
     */
    public static final class Lightmap {
        private final float[] pixels;
        private final int width;
        private final int height;

        Lightmap(int[] argb, int width, int height) {
            this.width = width;
            this.height = height;
            pixels = new float[argb.length * 3];
            for (int i = 0; i < argb.length; i++) {
                pixels[i * 3] = (argb[i] >> 16 & 255) / 255.0f;
                pixels[i * 3 + 1] = (argb[i] >> 8 & 255) / 255.0f;
                pixels[i * 3 + 2] = (argb[i] & 255) / 255.0f;
            }
        }

        /**
         * A pack's lightmap: for each sky and block light level, the image's colour at the sun's brightness plus the
         * one at the torches' flicker, with the brightness setting (gamma) applied as the game does.
         */
        public boolean compute(float sunBrightness, boolean lightning, float torchFlicker, float gamma, boolean nightVision, int[] out) {
            if (nightVision && height < 64) {
                return false;
            }
            int start = nightVision ? 32 : 0;
            float sun = 1.1666666f * (sunBrightness - 0.2f);
            if (lightning) {
                sun = 1.0f;
            }
            float sunX = Math.clamp(sun, 0.0f, 1.0f) * (width - 1);
            float torchX = Math.clamp(torchFlicker + 0.5f, 0.0f, 1.0f) * (width - 1);
            // Past the game's range a black light map gets the little light the game's own has in
            // full darkness, or no brightness would lift it.
            float bright = Math.max(gamma, 0.0f);
            boolean applyGamma = bright > 1.0e-4f;
            float least = 0.03f * Math.clamp((bright - 1.0f) / (GameSetting.MAX_BRIGHTNESS - 1.0f), 0.0f, 1.0f);
            float[] s = new float[48];
            float[] t = new float[48];
            column(sunX, start, s);
            column(torchX, start + 16, t);
            for (int sky = 0; sky < 16; sky++) {
                for (int block = 0; block < 16; block++) {
                    int color = 0xFF000000;
                    for (int c = 0; c < 3; c++) {
                        float v = Math.clamp(s[sky * 3 + c] + t[block * 3 + c], 0.0f, 1.0f);
                        if (applyGamma) {
                            v = Math.max(v, least);
                            float inverse = 1.0f - v;
                            inverse = 1.0f - inverse * inverse * inverse * inverse;
                            v = Math.min(bright * inverse + (1.0f - bright) * v, 1.0f);
                        }
                        color |= (int) (v * 255.0f) << (16 - c * 8);
                    }
                    out[sky * 16 + block] = color;
                }
            }
            return true;
        }

        /** The colours of rows {@code row}..{@code row+15} at column x, between the two nearest columns. */
        private void column(float x, int row, float[] out) {
            int low = (int) Math.floor(x);
            int high = (int) Math.ceil(x);
            for (int i = 0; i < 16; i++) {
                int base = (row + i) * width;
                for (int c = 0; c < 3; c++) {
                    if (low == high) {
                        out[i * 3 + c] = pixels[(base + low) * 3 + c];
                    } else {
                        out[i * 3 + c] = pixels[(base + low) * 3 + c] * (1.0f - (x - low))
                                + pixels[(base + high) * 3 + c] * (1.0f - (high - x));
                    }
                }
            }
        }
    }

    /** A colour that moves towards its target over about a second. */
    public static final class Fader {
        private boolean set;
        private double r;
        private double g;
        private double b;
        private long last = System.currentTimeMillis();

        /** Fades towards {@code rgb} and puts the faded colour there. */
        public void fade(float[] rgb) {
            if (!set) {
                set = true;
                r = rgb[0];
                g = rgb[1];
                b = rgb[2];
                return;
            }
            long now = System.currentTimeMillis();
            long dt = now - last;
            if (dt != 0) {
                last = now;
                if (Math.abs(rgb[0] - r) >= 0.004 || Math.abs(rgb[1] - g) >= 0.004 || Math.abs(rgb[2] - b) >= 0.004) {
                    double k = Math.clamp(dt * 0.001, 0.0, 1.0);
                    r += (rgb[0] - r) * k;
                    g += (rgb[1] - g) * k;
                    b += (rgb[2] - b) * k;
                }
            }
            rgb[0] = (float) r;
            rgb[1] = (float) g;
            rgb[2] = (float) b;
        }
    }
}
