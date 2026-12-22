package dev.lich.ichor.pack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.StringTokenizer;

/**
 * Connected textures in OptiFine's format ({@code mcpatcher/ctm/**.properties}): textures of block faces chosen by
 * their neighbours, as OptiFine on 1.7.10 and 1.8.9 choose them. This is the part both versions share: reading the
 * rules and, for one face of one block, picking the tile; the versions register the tiles in the block atlas
 * ({@link Host}), give the neighbours ({@link View}) and draw the result. Nothing here names a game class: sprites,
 * block states and materials are the game's objects, compared by identity.
 * <p>
 * Rules are tried in OptiFine's order (packs from the top one down, files by name, rules by tile before rules by
 * block); the first that gives a texture wins. Overlay rules (1.8.9) only add quads and never stop the search.
 */
public final class Ctm {
    private static final Logger LOG = LogManager.getLogger("Ichor");

    /** Sides: down, up, north, south, west, east. */
    public static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;
    public static final int[] DX = {0, 0, 0, 0, -1, 1};
    public static final int[] DY = {-1, 1, 0, 0, 0, 0};
    public static final int[] DZ = {0, 0, -1, 1, 0, 0};

    /** A tile meaning "no match here, try the next rule" (1.8.9's {@code <skip>}). */
    public static final Object SKIP = new Object();
    /** A tile meaning "keep the face's texture" (1.8.9's {@code <default>}). */
    public static final Object KEEP = new Object();

    // ---------------------------------------------------------------------------------------------- version hooks

    /** What loading the rules needs from the game version. */
    public interface Host {
        /** Whether the 1.8.9 rules apply, else the 1.7.10 ones. */
        boolean rules189();

        /** A pack file's contents, or null. */
        InputStream open(String path) throws IOException;

        /** The blocks a matchBlocks-style value names (version syntax), or null if it names none. */
        MatchBlock[] parseBlocks(String value);

        /** Registers a tile in the block atlas (§3.2 of the format: {@code name} as the rule resolved it). */
        Object registerTile(String name);

        /** The sprite a matchTiles name means, registered if needed. */
        Object registerMatchTile(String name);

        /** The sprite already registered under a name a properties file is called after, or null. */
        Object existingSprite(String name);

        /** The default state of the block a tintBlock value names, or null. */
        Object tintState(String value);
    }

    /** A block a rule matches: its id, and the metadata values (bit n for meta n), or -1 for any. */
    public record MatchBlock(int id, int metas) {
        boolean matches(int blockId, int meta) {
            return id == blockId && (metas == -1 || (metas >> meta & 1) != 0);
        }
    }

    /** The world around a face being drawn, as the version reads it. */
    public interface View {
        int id(int x, int y, int z);

        int meta(int x, int y, int z);

        /** The block state as stored (1.8.9, compared by identity); null on 1.7.10. */
        Object state(int x, int y, int z);

        /** Whether the block there is the default air state (1.8.9). */
        boolean air(int x, int y, int z);

        Object material(int x, int y, int z);

        /** The texture the block there shows on that side, as connect=tile compares it. */
        Object icon(int x, int y, int z, int side);

        /** The biome's name, lower case without spaces. */
        String biome(int x, int z);

        /** A tile entity's custom name there, or null (1.8.9). */
        String customName(int x, int y, int z);

        /** {@code isOpaqueCube} of the block there (1.8.9 overlays). */
        boolean opaqueCube(int x, int y, int z);

        /** A full cube model there: {@code isFullCube}, or glass (1.8.9 overlays). */
        boolean fullCube(int x, int y, int z);

        /** A snow layer there (1.8.9 overlays). */
        boolean snowLayer(int x, int y, int z);

        /** The axis kind of a block id: 0 none, 1 a rotated pillar (logs, hay), 2 quartz pillars. */
        int pillar(int id);
    }

    // ---------------------------------------------------------------------------------------------- rules

    public enum Method {
        CTM(47), CTM_COMPACT(5), HORIZONTAL(4), VERTICAL(4), HORIZONTAL_VERTICAL(7), VERTICAL_HORIZONTAL(7), TOP(1), RANDOM(1),
        REPEAT(0), FIXED(1), OVERLAY(17), OVERLAY_CTM(47), OVERLAY_RANDOM(1), OVERLAY_REPEAT(0), OVERLAY_FIXED(1);

        final int tiles;

        Method(int tiles) {
            this.tiles = tiles;
        }

        public boolean overlay() {
            return ordinal() >= OVERLAY.ordinal();
        }
    }

    /** {@code connect}. */
    private static final int CONNECT_BLOCK = 0, CONNECT_TILE = 1, CONNECT_MATERIAL = 2;
    /** Render layers of overlays: solid, cutout_mipped, cutout, translucent (the game's EnumWorldBlockLayer order). */
    public static final int LAYER_SOLID = 0, LAYER_CUTOUT_MIPPED = 1, LAYER_CUTOUT = 2, LAYER_TRANSLUCENT = 3;

    /** One properties file. */
    public static final class Rule {
        final String name;
        final String basePath;
        public final Method method;
        MatchBlock[] matchBlocks;
        Object[] matchTiles;
        int metadata = -1;
        int maxMeta = -1;
        int connect;
        int faces = 63;
        Set<String> biomes;
        boolean biomesNegated;
        int[] heights;
        boolean innerSeams;
        int width;
        int height;
        int[] sumWeights;
        int sumAllWeights;
        int randomLoops;
        int symmetry = 1;
        boolean linked;
        String nameRule;
        MatchBlock[] connectBlocks;
        Object[] connectTiles;
        public int tintIndex = -1;
        public Object tintState;
        public int layer = LAYER_CUTOUT_MIPPED;
        /** {@code ctm.<n>}: a whole tile for a 47-index (ctm_compact), or -1. */
        public int[] compactTiles;
        public Object[] tiles;

        Rule(String name, String basePath, Method method) {
            this.name = name;
            this.basePath = basePath;
            this.method = method;
        }
    }

    private final boolean rules189;
    /** Rules by the sprite they match (matchTiles). */
    private final Map<Object, Rule[]> byTile = new IdentityHashMap<>();
    /** Rules by block id (matchBlocks). */
    private final Rule[][] byBlock = new Rule[4096][];
    /** Some rule's tile is another rule's matchTiles: run more passes over a changed texture. */
    private boolean multipass;
    private final int count;

    private Ctm(boolean rules189, List<Rule> rules) {
        this.rules189 = rules189;
        Map<Object, List<Rule>> tiles = new IdentityHashMap<>();
        List<List<Rule>> blocks = new ArrayList<>();
        for (int i = 0; i < 4096; i++) {
            blocks.add(null);
        }
        Set<Object> outputs = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (Rule rule : rules) {
            if (rule.matchTiles != null) {
                for (Object tile : rule.matchTiles) {
                    tiles.computeIfAbsent(tile, k -> new ArrayList<>()).add(rule);
                }
            }
            if (rule.matchBlocks != null) {
                for (MatchBlock block : rule.matchBlocks) {
                    int id = block.id() & 4095;
                    List<Rule> list = blocks.get(id);
                    if (list == null) {
                        list = new ArrayList<>();
                        blocks.set(id, list);
                    }
                    if (!list.contains(rule)) {
                        list.add(rule);
                    }
                }
            }
            outputs.addAll(Arrays.asList(rule.tiles));
        }
        for (Map.Entry<Object, List<Rule>> entry : tiles.entrySet()) {
            byTile.put(entry.getKey(), entry.getValue().toArray(new Rule[0]));
            if (outputs.contains(entry.getKey())) {
                multipass = true;
            }
        }
        for (int i = 0; i < 4096; i++) {
            List<Rule> list = blocks.get(i);
            if (list != null) {
                byBlock[i] = list.toArray(new Rule[0]);
            }
        }
        count = rules.size();
    }

    /** The number of rules read. */
    public int size() {
        return count;
    }

    /** Whether a rule may apply to faces with this texture or of this block: what the caller can skip cheaply. */
    public boolean mayApply(Object icon, int blockId) {
        return byTile.containsKey(icon) || byBlock[blockId & 4095] != null;
    }

    /**
     * Reads every rule of the packs, the top pack first ({@code files} lists them lowest first), and registers their
     * tiles through the host. {@code defaults} are built-in rules after every pack's (paths and their properties).
     */
    public static Ctm load(PackFiles files, Host host, List<Map.Entry<String, Properties>> defaults) {
        List<Rule> rules = new ArrayList<>();
        List<List<String>> perPack = files.listPerPack("mcpatcher/ctm/", ".properties");
        for (int pack = perPack.size() - 1; pack >= 0; pack--) {
            List<String> names = new ArrayList<>(perPack.get(pack));
            // Java's String order, as Arrays.sort.
            names.sort(null);
            List<Rule> tileRules = new ArrayList<>();
            for (String path : names) {
                Properties properties = new Properties();
                try (InputStream in = host.open(path)) {
                    if (in == null) {
                        continue;
                    }
                    properties.load(in);
                } catch (IOException | IllegalArgumentException e) {
                    LOG.warn("Ichor: connected textures: can't read {}: {}", path, e.toString());
                    continue;
                }
                Rule rule = parse(path, properties, host);
                if (rule != null) {
                    tileRules.add(rule);
                }
            }
            rules.addAll(tileRules);
        }
        for (Map.Entry<String, Properties> entry : defaults) {
            Rule rule = parse(entry.getKey(), entry.getValue(), host);
            if (rule != null) {
                rules.add(rule);
            }
        }
        return new Ctm(host.rules189(), rules);
    }

    private static Rule parse(String path, Properties p, Host host) {
        try {
            return parseRule(path, p, host);
        } catch (RuntimeException e) {
            LOG.warn("Ichor: connected textures: {}: {}", path, e.toString());
            return null;
        }
    }

    private static Rule parseRule(String path, Properties p, Host host) {
        boolean rules189 = host.rules189();
        int slash = path.lastIndexOf('/');
        String basePath = slash < 0 ? "" : path.substring(0, slash);
        String file = path.substring(slash + 1);
        int dot = file.lastIndexOf('.');
        String name = dot < 0 ? file : file.substring(0, dot);
        String methodName = p.getProperty("method", "ctm").trim();
        Method method = switch (methodName) {
            case "ctm", "glass" -> Method.CTM;
            case "horizontal", "bookshelf" -> Method.HORIZONTAL;
            case "vertical" -> Method.VERTICAL;
            case "top" -> Method.TOP;
            case "random" -> Method.RANDOM;
            case "repeat" -> Method.REPEAT;
            case "fixed" -> Method.FIXED;
            case "horizontal+vertical", "h+v" -> Method.HORIZONTAL_VERTICAL;
            case "vertical+horizontal", "v+h" -> Method.VERTICAL_HORIZONTAL;
            case "ctm_compact" -> rules189 ? Method.CTM_COMPACT : null;
            case "overlay" -> rules189 ? Method.OVERLAY : null;
            case "overlay_fixed" -> rules189 ? Method.OVERLAY_FIXED : null;
            case "overlay_random" -> rules189 ? Method.OVERLAY_RANDOM : null;
            case "overlay_repeat" -> rules189 ? Method.OVERLAY_REPEAT : null;
            case "overlay_ctm" -> rules189 ? Method.OVERLAY_CTM : null;
            default -> null;
        };
        if (method == null) {
            LOG.warn("Ichor: connected textures: {}: unknown method {}", path, methodName);
            return null;
        }
        Rule rule = new Rule(name, basePath, method);
        String blocks = p.getProperty("matchBlocks");
        if (blocks != null) {
            rule.matchBlocks = host.parseBlocks(blocks);
        }
        String tiles = p.getProperty("matchTiles");
        if (tiles != null) {
            rule.matchTiles = matchTiles(tiles, basePath, host);
        }
        if (rule.matchBlocks == null && name.startsWith("block")) {
            int end = 5;
            while (end < name.length() && Character.isDigit(name.charAt(end))) {
                end++;
            }
            if (end > 5) {
                rule.matchBlocks = new MatchBlock[]{new MatchBlock(Integer.parseInt(name.substring(5, end)), -1)};
            }
        }
        if (rule.matchBlocks == null && rule.matchTiles == null) {
            Object sprite = host.existingSprite(name);
            if (sprite != null) {
                rule.matchTiles = new Object[]{sprite};
            }
        }
        if (rule.matchBlocks == null && rule.matchTiles == null) {
            LOG.warn("Ichor: connected textures: {}: no matchBlocks or matchTiles", path);
            return null;
        }
        String metadata = p.getProperty("metadata");
        if (metadata != null) {
            rule.metadata = 0;
            for (int value : intList(metadata, " ,")) {
                if (value < 16) {
                    rule.metadata |= 1 << value;
                }
            }
        }
        rule.maxMeta = -1;
        if (rule.metadata != -1) {
            rule.maxMeta = 31 - Integer.numberOfLeadingZeros(rule.metadata);
        }
        if (rule.matchBlocks != null) {
            for (MatchBlock block : rule.matchBlocks) {
                if (block.metas() != -1 && block.metas() != 0) {
                    rule.maxMeta = Math.max(rule.maxMeta, 31 - Integer.numberOfLeadingZeros(block.metas()));
                }
            }
        }
        String connect = p.getProperty("connect");
        if (connect == null) {
            rule.connect = rule.matchBlocks != null ? CONNECT_BLOCK : CONNECT_TILE;
        } else {
            rule.connect = switch (connect.trim()) {
                case "block" -> CONNECT_BLOCK;
                case "tile" -> CONNECT_TILE;
                case "material" -> CONNECT_MATERIAL;
                default -> -1;
            };
            if (rule.connect < 0) {
                LOG.warn("Ichor: connected textures: {}: unknown connect {}", path, connect);
                return null;
            }
        }
        String faces = p.getProperty("faces");
        if (faces != null) {
            int mask = 0;
            StringTokenizer tokens = new StringTokenizer(faces, " ,");
            while (tokens.hasMoreTokens()) {
                String face = tokens.nextToken().trim().toLowerCase(Locale.ROOT);
                int bits = switch (face) {
                    case "bottom" -> 1;
                    case "top" -> 2;
                    case "north" -> 4;
                    case "south" -> 8;
                    case "west" -> 16;
                    case "east" -> 32;
                    case "sides" -> 60;
                    case "all" -> 63;
                    case "down" -> rules189 ? 1 : -1;
                    case "up" -> rules189 ? 2 : -1;
                    default -> -1;
                };
                if (bits < 0) {
                    LOG.warn("Ichor: connected textures: {}: unknown face {}", path, face);
                    return null;
                }
                mask |= bits;
            }
            rule.faces = mask;
        }
        String biomes = p.getProperty("biomes");
        if (biomes != null) {
            String list = biomes.trim();
            if (list.startsWith("!")) {
                rule.biomesNegated = true;
                list = list.substring(1);
            }
            rule.biomes = new HashSet<>();
            for (String biome : list.split("\\s+")) {
                if (!biome.isEmpty()) {
                    rule.biomes.add(biome.toLowerCase(Locale.ROOT).equals("nether") ? "hell" : biome.toLowerCase(Locale.ROOT));
                }
            }
        }
        rule.heights = heights(p);
        String renderPass = p.getProperty("renderPass");
        if (renderPass != null && parseInt(renderPass, 0) > 0) {
            LOG.warn("Ichor: connected textures: {}: renderPass isn't supported", path);
            return null;
        }
        rule.innerSeams = rules189 && bool(p.getProperty("innerSeams"));
        rule.width = parseInt(p.getProperty("width"), 0);
        rule.height = parseInt(p.getProperty("height"), 0);
        String symmetry = p.getProperty("symmetry");
        if (symmetry != null) {
            rule.symmetry = switch (symmetry.trim()) {
                case "opposite" -> 2;
                case "all" -> 6;
                default -> 1;
            };
        }
        rule.linked = rules189 && bool(p.getProperty("linked"));
        rule.randomLoops = rules189 ? parseInt(p.getProperty("randomLoops"), 0) : 0;
        if (rules189) {
            rule.nameRule = p.getProperty("name");
            String connectBlocks = p.getProperty("connectBlocks");
            if (connectBlocks != null) {
                rule.connectBlocks = host.parseBlocks(connectBlocks);
            }
            String connectTiles = p.getProperty("connectTiles");
            if (connectTiles != null) {
                rule.connectTiles = matchTiles(connectTiles, basePath, host);
            }
            rule.tintIndex = parseInt(p.getProperty("tintIndex"), -1);
            String tintBlock = p.getProperty("tintBlock");
            if (tintBlock != null) {
                rule.tintState = host.tintState(tintBlock);
            }
            String layer = p.getProperty("layer");
            if (layer != null) {
                rule.layer = switch (layer.trim().toLowerCase(Locale.ROOT)) {
                    case "solid" -> LAYER_SOLID;
                    case "cutout" -> LAYER_CUTOUT;
                    case "translucent" -> LAYER_TRANSLUCENT;
                    default -> LAYER_CUTOUT_MIPPED;
                };
            }
        }
        String tileList = p.getProperty("tiles");
        if (tileList == null) {
            LOG.warn("Ichor: connected textures: {}: no tiles", path);
            return null;
        }
        List<Object> tileIcons = new ArrayList<>();
        for (String tile : tileNames(tileList)) {
            String resolved = fixPath(tile, basePath);
            if (!resolved.startsWith(basePath) && !resolved.startsWith("textures/") && !resolved.startsWith("mcpatcher/")) {
                resolved = basePath + "/" + resolved;
            }
            if (resolved.endsWith(".png")) {
                resolved = resolved.substring(0, resolved.length() - 4);
            }
            if (!rules189 && resolved.startsWith("textures/blocks/")) {
                resolved = resolved.substring("textures/blocks/".length());
            }
            if (resolved.startsWith("/")) {
                resolved = resolved.substring(1);
            }
            if (rules189 && resolved.endsWith("<skip>")) {
                tileIcons.add(SKIP);
            } else if (rules189 && resolved.endsWith("<default>") && !method.overlay()) {
                tileIcons.add(KEEP);
            } else {
                tileIcons.add(host.registerTile(resolved));
            }
        }
        rule.tiles = tileIcons.toArray();
        if (rule.tiles.length == 0) {
            LOG.warn("Ichor: connected textures: {}: no tiles", path);
            return null;
        }
        if (rules189) {
            for (String key : p.stringPropertyNames()) {
                if (key.startsWith("ctm.")) {
                    int index = parseInt(key.substring(4), -1);
                    int tile = parseInt(p.getProperty(key), -1);
                    if (index >= 0 && index < 47 && tile >= 0 && tile < rule.tiles.length) {
                        if (rule.compactTiles == null) {
                            rule.compactTiles = new int[47];
                            Arrays.fill(rule.compactTiles, -1);
                        }
                        rule.compactTiles[index] = tile;
                    }
                }
            }
        }
        String weights = p.getProperty("weights");
        int n = rule.tiles.length;
        if (weights != null && (method == Method.RANDOM || method == Method.OVERLAY_RANDOM)) {
            int[] given = intList(weights, " ,");
            int[] w = new int[n];
            int sum = 0;
            for (int value : given) {
                sum += value;
            }
            int average = given.length == 0 ? 0 : sum / given.length;
            for (int i = 0; i < n; i++) {
                w[i] = i < given.length ? given[i] : average;
            }
            rule.sumWeights = new int[n];
            int total = 0;
            for (int i = 0; i < n; i++) {
                total += w[i];
                rule.sumWeights[i] = total;
            }
            rule.sumAllWeights = total <= 0 ? 1 : total;
        }
        if (!valid(rule, path, rules189)) {
            return null;
        }
        return rule;
    }

    private static boolean valid(Rule rule, String path, boolean rules189) {
        int n = rule.tiles.length;
        Method m = rule.method;
        boolean ok = switch (m) {
            case CTM, OVERLAY_CTM -> n >= 47;
            case CTM_COMPACT -> n >= 5;
            case HORIZONTAL, VERTICAL -> n == 4;
            case HORIZONTAL_VERTICAL, VERTICAL_HORIZONTAL -> n == 7;
            case TOP, FIXED, OVERLAY_FIXED -> n == 1;
            case RANDOM, OVERLAY_RANDOM -> n >= 1 && rule.randomLoops >= 0 && rule.randomLoops <= 9;
            case REPEAT, OVERLAY_REPEAT -> rule.width >= 1 && rule.height >= 1 && (rules189 || rule.width <= 16 && rule.height <= 16)
                    && n == rule.width * rule.height;
            case OVERLAY -> n >= 17;
        };
        if (ok && m.overlay() && rule.layer == LAYER_SOLID) {
            ok = false;
        }
        if (!ok) {
            LOG.warn("Ichor: connected textures: {}: wrong tiles for method {}", path, m.name().toLowerCase(Locale.ROOT));
        }
        return ok;
    }

    private static Object[] matchTiles(String value, String basePath, Host host) {
        List<Object> sprites = new ArrayList<>();
        StringTokenizer tokens = new StringTokenizer(value, " ");
        while (tokens.hasMoreTokens()) {
            String tile = tokens.nextToken();
            if (tile.endsWith(".png")) {
                tile = tile.substring(0, tile.length() - 4);
            }
            Object sprite = host.registerMatchTile(fixPath(tile, basePath));
            if (sprite != null) {
                sprites.add(sprite);
            }
        }
        return sprites.isEmpty() ? null : sprites.toArray();
    }

    /** A path in a rule, resolved against the rule's file. */
    static String fixPath(String path, String basePath) {
        if (path.startsWith("assets/minecraft/")) {
            path = path.substring("assets/minecraft/".length());
        }
        if (path.startsWith("./")) {
            return basePath + "/" + path.substring(2);
        }
        if (path.startsWith("/~/")) {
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

    /** The {@code tiles} list: names, with {@code a-b} expanded to the numbers a to b. */
    private static List<String> tileNames(String value) {
        List<String> names = new ArrayList<>();
        StringTokenizer tokens = new StringTokenizer(value, " ,");
        while (tokens.hasMoreTokens()) {
            String token = tokens.nextToken();
            int dash = token.indexOf('-');
            if (dash > 0) {
                String[] parts = token.split("-");
                if (parts.length == 2) {
                    int from = parseInt(parts[0], -1);
                    int to = parseInt(parts[1], -1);
                    if (from >= 0 && to >= 0) {
                        for (int i = from; i <= to; i++) {
                            names.add(Integer.toString(i));
                        }
                        continue;
                    }
                }
            }
            names.add(token);
        }
        return names;
    }

    /** Ints and {@code a-b} ranges, negative numbers dropped. */
    public static int[] intList(String value, String separators) {
        List<Integer> values = new ArrayList<>();
        StringTokenizer tokens = new StringTokenizer(value, separators);
        while (tokens.hasMoreTokens()) {
            String token = tokens.nextToken().trim();
            if (token.contains("-")) {
                String[] parts = token.split("-");
                if (parts.length != 2) {
                    continue;
                }
                int from = parseInt(parts[0], -1);
                int to = parseInt(parts[1], -1);
                if (from >= 0 && to >= from) {
                    for (int i = from; i <= to; i++) {
                        values.add(i);
                    }
                }
            } else {
                int number = parseInt(token, -1);
                if (number >= 0) {
                    values.add(number);
                }
            }
        }
        return values.stream().mapToInt(Integer::intValue).toArray();
    }

    private static int[] heights(Properties p) {
        String heights = p.getProperty("heights");
        if (heights != null) {
            List<Integer> ranges = new ArrayList<>();
            StringTokenizer tokens = new StringTokenizer(heights, " ,");
            while (tokens.hasMoreTokens()) {
                String token = tokens.nextToken().trim();
                int dash = token.indexOf('-', 1);
                int from;
                int to;
                if (dash > 0) {
                    from = parseInt(token.substring(0, dash), Integer.MIN_VALUE);
                    to = parseInt(token.substring(dash + 1), Integer.MIN_VALUE);
                } else {
                    from = parseInt(token, Integer.MIN_VALUE);
                    to = from;
                }
                if (from == Integer.MIN_VALUE || to == Integer.MIN_VALUE) {
                    return legacyHeights(p);
                }
                ranges.add(Math.min(from, to));
                ranges.add(Math.max(from, to));
            }
            return ranges.stream().mapToInt(Integer::intValue).toArray();
        }
        return legacyHeights(p);
    }

    private static int[] legacyHeights(Properties p) {
        String min = p.getProperty("minHeight");
        String max = p.getProperty("maxHeight");
        if (min == null && max == null) {
            return null;
        }
        return new int[]{parseInt(min, -1), parseInt(max, 1024)};
    }

    static int parseInt(String value, int fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            int number = Integer.parseInt(value.trim());
            return number < 0 && fallback >= -1 ? fallback : number;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static boolean bool(String value) {
        return value != null && value.trim().equalsIgnoreCase("true");
    }

    // ---------------------------------------------------------------------------------------------- lookup

    /** What a face gets: its texture (or the unchanged one), a ctm_compact index, and overlay tiles. */
    public static final class Result {
        /** The texture for the face; the given one when no rule changed it. */
        public Object icon;
        /** A ctm_compact rule's 47-index and the rule, or null. */
        public Rule compactRule;
        public int compactIndex;
        /** Overlay tiles (1.8.9) and the rules that added them. */
        public final List<Object> overlayTiles = new ArrayList<>();
        public final List<Rule> overlayRules = new ArrayList<>();
        /** Whether a full quad may take overlays (1.8.9). */
        boolean fullQuad;

        public void reset(Object icon, boolean fullQuad) {
            this.icon = icon;
            this.compactRule = null;
            this.fullQuad = fullQuad;
            overlayTiles.clear();
            overlayRules.clear();
        }
    }

    /**
     * The texture of the face {@code side} of the block at x, y, z (id, meta, and on 1.8.9 its state), which shows
     * {@code icon}: into {@code result}. {@code fancy} is Connected Textures Fancy, else Fast. {@code fullQuad} says
     * whether a 1.8.9 quad covers its whole face (overlays only go on those).
     */
    public void face(View view, int x, int y, int z, int id, int meta, Object state, int side, Object icon, boolean fancy,
                     boolean fullQuad, Result result) {
        result.reset(icon, fullQuad);
        Object found = single(view, x, y, z, id, meta, state, side, icon, true, fancy, result, 0);
        if (found == null || found == KEEP || result.compactRule != null) {
            return;
        }
        result.icon = found;
        if (multipass) {
            Object current = found;
            for (int pass = 1; pass <= 3; pass++) {
                Object next = single(view, x, y, z, id, meta, state, side, current, false, fancy, result, pass);
                if (next == null || next == KEEP || next == current) {
                    break;
                }
                current = next;
                result.icon = next;
            }
        }
    }

    /** One pass: the first rule's texture, or null for none (the result's compact rule may be set instead). */
    private Object single(View v, int x, int y, int z, int id, int meta, Object state, int side, Object icon, boolean checkBlocks,
                          boolean fancy, Result result, int pass) {
        Rule[] rules = byTile.get(icon);
        if (rules != null) {
            for (Rule rule : rules) {
                if (rules189 && rule.matchBlocks != null && !matchesId(rule.matchBlocks, id)) {
                    continue;
                }
                Object tile = apply(rule, v, x, y, z, id, meta, state, side, icon, fancy, result, pass);
                if (tile != null) {
                    return tile;
                }
                if (result.compactRule != null) {
                    return null;
                }
            }
        }
        if (checkBlocks) {
            rules = byBlock[id & 4095];
            if (rules != null) {
                for (Rule rule : rules) {
                    if (rules189 && rule.matchTiles != null && !contains(rule.matchTiles, icon)) {
                        continue;
                    }
                    Object tile = apply(rule, v, x, y, z, id, meta, state, side, icon, fancy, result, pass);
                    if (tile != null) {
                        return tile;
                    }
                    if (result.compactRule != null) {
                        return null;
                    }
                }
            }
        }
        return null;
    }

    private static boolean matchesId(MatchBlock[] blocks, int id) {
        for (MatchBlock block : blocks) {
            if (block.id() == id) {
                return true;
            }
        }
        return false;
    }

    private static boolean contains(Object[] sprites, Object sprite) {
        for (Object s : sprites) {
            if (s == sprite) {
                return true;
            }
        }
        return false;
    }

    /** {@code apply}: the rule's gates, then its method; null if it doesn't give a texture. */
    private Object apply(Rule rule, View v, int x, int y, int z, int id, int meta, Object state, int side, Object icon, boolean fancy,
                         Result result, int pass) {
        int axis = 0;
        int adjusted = meta;
        int pillar = v.pillar(id);
        if (pillar == 1) {
            int a = (meta & 12) >> 2;
            axis = a == 1 ? 2 : a == 2 ? 1 : 0;
            if (!rules189 || rule.maxMeta <= 3) {
                adjusted = meta & 3;
            }
        } else if (pillar == 2) {
            axis = meta == 3 ? 2 : meta == 4 ? 1 : 0;
            if (meta > 2 && (!rules189 || rule.maxMeta <= 2)) {
                adjusted = 2;
            }
        }
        if (rules189) {
            if (rule.matchBlocks != null && !matches(rule.matchBlocks, id, adjusted)) {
                return null;
            }
            if (rule.metadata != -1 && (adjusted > 15 || (rule.metadata >> adjusted & 1) == 0)) {
                return null;
            }
        }
        if (side >= 0 && rule.faces != 63) {
            int s = fixSideByAxis(side, axis);
            if ((rule.faces & 1 << s) == 0) {
                return null;
            }
        }
        if (rule.heights != null && !inHeights(rule.heights, y)) {
            return null;
        }
        if (rule.biomes != null) {
            boolean listed = rule.biomes.contains(v.biome(x, z));
            if (listed == rule.biomesNegated) {
                return null;
            }
        }
        if (rules189 && rule.nameRule != null && !nameMatches(rule.nameRule, v.customName(x, y, z))) {
            return null;
        }
        if (!rules189 && rule.metadata != -1 && (adjusted > 15 || (rule.metadata >> adjusted & 1) == 0)) {
            return null;
        }
        Neighbours n = new Neighbours(v, rule, x, y, z, id, meta, state, side, icon);
        return switch (rule.method) {
            case CTM -> tile(rule, ctmIndex(n, side, axis, fancy, rule));
            case CTM_COMPACT -> {
                if (pass == 0) {
                    int index = ctmIndex(n, side, axis, fancy, rule);
                    if (rule.compactTiles != null && rule.compactTiles[index] >= 0) {
                        yield tile(rule, rule.compactTiles[index]);
                    }
                    result.compactRule = rule;
                    result.compactIndex = index;
                    yield null;
                }
                yield overlay(rule, n, side, axis, fancy, result);
            }
            case HORIZONTAL -> horizontal(rule, n, side, axis);
            case VERTICAL -> vertical(rule, n, side, axis);
            case HORIZONTAL_VERTICAL -> {
                Object h = horizontal(rule, n, side, axis);
                if (h != null && h != icon && h != rule.tiles[3]) {
                    yield h;
                }
                Object vertical = vertical(rule, n, side, axis);
                yield vertical == rule.tiles[0] ? rule.tiles[4] : vertical == rule.tiles[1] ? rule.tiles[5]
                        : vertical == rule.tiles[2] ? rule.tiles[6] : vertical;
            }
            case VERTICAL_HORIZONTAL -> {
                Object vertical = vertical(rule, n, side, axis);
                if (vertical != null && vertical != icon && vertical != rule.tiles[3]) {
                    yield vertical;
                }
                Object h = horizontal(rule, n, side, axis);
                yield h == rule.tiles[0] ? rule.tiles[4] : h == rule.tiles[1] ? rule.tiles[5] : h == rule.tiles[2] ? rule.tiles[6] : h;
            }
            case TOP -> top(rule, n, side, axis);
            case RANDOM -> tile(rule, randomIndex(rule, v, x, y, z, id, side));
            case REPEAT -> tile(rule, repeatIndex(rule, x, y, z, side));
            case FIXED -> tile(rule, 0);
            default -> overlay(rule, n, side, axis, fancy, result);
        };
    }

    /** A tile of the rule, with 1.8.9's markers: {@code <skip>} gives no match, {@code <default>} the unchanged texture. */
    private static Object tile(Rule rule, int index) {
        if (index < 0 || index >= rule.tiles.length) {
            return null;
        }
        Object tile = rule.tiles[index];
        return tile == SKIP ? null : tile;
    }

    private static boolean matches(MatchBlock[] blocks, int id, int meta) {
        for (MatchBlock block : blocks) {
            if (block.matches(id, meta)) {
                return true;
            }
        }
        return false;
    }

    private static int fixSideByAxis(int side, int axis) {
        if (axis == 1) {
            return switch (side) {
                case 0 -> 2;
                case 1 -> 3;
                case 2 -> 1;
                case 3 -> 0;
                default -> side;
            };
        }
        if (axis == 2) {
            return switch (side) {
                case 0 -> 4;
                case 1 -> 5;
                case 4 -> 1;
                case 5 -> 0;
                default -> side;
            };
        }
        return side;
    }

    private static boolean inHeights(int[] ranges, int y) {
        for (int i = 0; i + 1 < ranges.length; i += 2) {
            if (y >= ranges[i] && y <= ranges[i + 1]) {
                return true;
            }
        }
        return false;
    }

    /** The {@code name} test: prefixes pattern:, ipattern:, regex:, iregex:, else exact; a leading ! is ignored. */
    static boolean nameMatches(String rule, String name) {
        if (name == null) {
            return false;
        }
        String value = rule.startsWith("!") ? rule.substring(1) : rule;
        value = unescape(value);
        if (value.startsWith("pattern:")) {
            return wildcard(value.substring(8), name, false);
        }
        if (value.startsWith("ipattern:")) {
            return wildcard(value.substring(9), name, true);
        }
        if (value.startsWith("regex:")) {
            return name.matches(value.substring(6));
        }
        if (value.startsWith("iregex:")) {
            return name.toLowerCase(Locale.ROOT).matches(value.substring(7).toLowerCase(Locale.ROOT));
        }
        return value.equals(name);
    }

    static String unescape(String value) {
        if (value.indexOf('\\') < 0) {
            return value;
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' && i + 1 < value.length()) {
                char next = value.charAt(++i);
                switch (next) {
                    case 'n' -> out.append('\n');
                    case 'r' -> out.append('\r');
                    case 't' -> out.append('\t');
                    case 'u' -> {
                        if (i + 4 < value.length()) {
                            out.append((char) Integer.parseInt(value.substring(i + 1, i + 5), 16));
                            i += 4;
                        }
                    }
                    default -> out.append(next);
                }
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    static boolean wildcard(String pattern, String text, boolean ignoreCase) {
        if (ignoreCase) {
            pattern = pattern.toLowerCase(Locale.ROOT);
            text = text.toLowerCase(Locale.ROOT);
        }
        StringBuilder regex = new StringBuilder();
        for (char c : pattern.toCharArray()) {
            switch (c) {
                case '*' -> regex.append(".*");
                case '?' -> regex.append('.');
                default -> regex.append(java.util.regex.Pattern.quote(String.valueOf(c)));
            }
        }
        return text.matches(regex.toString());
    }

    // ---------------------------------------------------------------------------------------------- neighbours

    /** The face being looked at and its neighbour tests. */
    private final class Neighbours {
        final View v;
        final Rule rule;
        final int x, y, z, id, meta, side;
        final Object state;
        final Object icon;
        final Object material;

        Neighbours(View v, Rule rule, int x, int y, int z, int id, int meta, Object state, int side, Object icon) {
            this.v = v;
            this.rule = rule;
            this.x = x;
            this.y = y;
            this.z = z;
            this.id = id;
            this.meta = meta;
            this.state = state;
            this.side = side;
            this.icon = icon;
            this.material = rule.connect == CONNECT_MATERIAL ? v.material(x, y, z) : null;
        }

        /** {@code isNeighbour}: the face connects to the block at x, y, z. */
        boolean connects(int nx, int ny, int nz) {
            if (rules189 && state != null && v.state(nx, ny, nz) == state) {
                return true;
            }
            return switch (rule.connect) {
                case CONNECT_TILE -> (!rules189 || !v.air(nx, ny, nz)) && v.icon(nx, ny, nz, side >= 0 ? side : 1) == icon;
                case CONNECT_MATERIAL -> (!rules189 || !v.air(nx, ny, nz)) && v.material(nx, ny, nz) == material;
                default -> v.id(nx, ny, nz) == id && v.meta(nx, ny, nz) == meta;
            };
        }

        boolean connects(int dir) {
            return connects(x + DX[dir], y + DY[dir], z + DZ[dir]);
        }

        boolean connects(int a, int b) {
            return connects(x + DX[a] + DX[b], y + DY[a] + DY[b], z + DZ[a] + DZ[b]);
        }
    }

    /** The face frame (left, right, bottom, top) of a side, with 1.8.9's axis variants for log ends. */
    private int[] frame(int side, int axis) {
        if (rules189) {
            if (side == NORTH && axis == 1) {
                return new int[]{WEST, EAST, UP, DOWN};
            }
            if (side == EAST && axis == 2) {
                return new int[]{NORTH, SOUTH, UP, DOWN};
            }
        }
        return switch (side) {
            case DOWN -> rules189 ? new int[]{WEST, EAST, NORTH, SOUTH} : new int[]{WEST, EAST, SOUTH, NORTH};
            case UP -> new int[]{WEST, EAST, SOUTH, NORTH};
            case NORTH -> new int[]{EAST, WEST, DOWN, UP};
            case SOUTH -> new int[]{WEST, EAST, DOWN, UP};
            case WEST -> new int[]{NORTH, SOUTH, DOWN, UP};
            case EAST -> new int[]{SOUTH, NORTH, DOWN, UP};
            default -> null;
        };
    }

    private static final int[] BASE_INDEX = {0, 36, 12, 24, 1, 37, 13, 25, 3, 39, 15, 27, 2, 38, 14, 26};

    /** The 47-tile index ({@code ctm}): L, R, B, T connections, then Fancy's missing corners. */
    private int ctmIndex(Neighbours n, int side, int axis, boolean fancy, Rule rule) {
        if (side < 0) {
            return 0;
        }
        int[] f = frame(side, axis);
        int fx = n.x + DX[side];
        int fy = n.y + DY[side];
        int fz = n.z + DZ[side];
        boolean[] b = new boolean[4];
        for (int i = 0; i < 4; i++) {
            b[i] = n.connects(f[i]);
            if (rule.innerSeams && b[i]) {
                b[i] = !n.connects(fx + DX[f[i]], fy + DY[f[i]], fz + DZ[f[i]]);
            }
        }
        // L, R, B, T as bits 3, 2, 1, 0 of the table's key.
        int index = BASE_INDEX[(b[0] ? 8 : 0) | (b[1] ? 4 : 0) | (b[2] ? 2 : 0) | (b[3] ? 1 : 0)];
        if (index == 0 || !fancy) {
            return index;
        }
        int l = f[0];
        int r = f[1];
        int bo = f[2];
        int t = f[3];
        // "Corner missing": BR, BL, TR, TL.
        boolean br = corner(n, r, bo, fx, fy, fz, rule);
        boolean bl = corner(n, l, bo, fx, fy, fz, rule);
        boolean tr = corner(n, r, t, fx, fy, fz, rule);
        boolean tl = corner(n, l, t, fx, fy, fz, rule);
        return switch (index) {
            case 13 -> br ? 4 : 13;
            case 15 -> bl ? 5 : 15;
            case 37 -> tr ? 16 : 37;
            case 39 -> tl ? 17 : 39;
            case 14 -> br && bl ? 7 : !br && bl ? 31 : br ? 29 : 14;
            case 25 -> br && tr ? 6 : br ? 30 : tr ? 28 : 25;
            case 27 -> tl && bl ? 19 : !tl && bl ? 41 : tl ? 43 : 27;
            case 38 -> tl && tr ? 18 : tl ? 40 : tr ? 42 : 38;
            case 26 -> CORNERS_ALL[(br ? 8 : 0) | (bl ? 4 : 0) | (tr ? 2 : 0) | (tl ? 1 : 0)];
            default -> index;
        };
    }

    private boolean corner(Neighbours n, int a, int b, int fx, int fy, int fz, Rule rule) {
        boolean missing = !n.connects(a, b);
        if (rule.innerSeams && !missing) {
            missing = n.connects(fx + DX[a] + DX[b], fy + DY[a] + DY[b], fz + DZ[a] + DZ[b]);
        }
        return missing;
    }

    /** Index 26 (connected on every side) by missing BR BL TR TL. */
    private static final int[] CORNERS_ALL = {26, 45, 44, 22, 33, 23, 35, 9, 32, 34, 10, 21, 11, 8, 20, 46};

    private Object horizontal(Rule rule, Neighbours n, int side, int axis) {
        int[] hlr = horizontalDirs(side, axis);
        if (hlr == null) {
            return side < 0 ? rule.tiles[3] : null;
        }
        boolean left = n.connects(hlr[0]);
        boolean right = n.connects(hlr[1]);
        return rule.tiles[left && right ? 1 : left ? 2 : right ? 0 : 3];
    }

    private int[] horizontalDirs(int side, int axis) {
        if (side < 0) {
            return null;
        }
        if (rules189) {
            return switch (axis) {
                case 1 -> switch (side) {
                    case 0 -> new int[]{EAST, WEST};
                    case 1, 2, 3 -> new int[]{WEST, EAST};
                    case 4 -> new int[]{DOWN, UP};
                    default -> new int[]{UP, DOWN};
                };
                case 2 -> switch (side) {
                    case 0 -> new int[]{SOUTH, NORTH};
                    case 1, 4, 5 -> new int[]{NORTH, SOUTH};
                    case 2 -> new int[]{DOWN, UP};
                    default -> new int[]{UP, DOWN};
                };
                default -> switch (side) {
                    case 0, 1, 3 -> new int[]{WEST, EAST};
                    case 2 -> new int[]{EAST, WEST};
                    case 4 -> new int[]{NORTH, SOUTH};
                    default -> new int[]{SOUTH, NORTH};
                };
            };
        }
        return switch (axis) {
            case 1 -> switch (side) {
                case 0, 1 -> new int[]{EAST, WEST};
                case 4, 5 -> new int[]{UP, DOWN};
                default -> null;
            };
            case 2 -> switch (side) {
                case 0, 1 -> new int[]{NORTH, SOUTH};
                case 2, 3 -> new int[]{UP, DOWN};
                default -> null;
            };
            default -> switch (side) {
                case 2 -> new int[]{EAST, WEST};
                case 3 -> new int[]{WEST, EAST};
                case 4 -> new int[]{NORTH, SOUTH};
                case 5 -> new int[]{SOUTH, NORTH};
                default -> null;
            };
        };
    }

    private Object vertical(Rule rule, Neighbours n, int side, int axis) {
        int[] bt = verticalDirs(side, axis);
        if (bt == null) {
            return null;
        }
        boolean bottom = n.connects(bt[0]);
        boolean top = n.connects(bt[1]);
        return rule.tiles[bottom && top ? 1 : bottom ? 2 : top ? 0 : 3];
    }

    private int[] verticalDirs(int side, int axis) {
        if (rules189) {
            return switch (axis) {
                case 1 -> side == 3 ? new int[]{DOWN, UP} : side == 2 ? new int[]{UP, DOWN} : new int[]{SOUTH, NORTH};
                case 2 -> side == 5 ? new int[]{UP, DOWN} : side == 4 ? new int[]{DOWN, UP} : new int[]{WEST, EAST};
                default -> side == 1 ? new int[]{SOUTH, NORTH} : side == 0 ? new int[]{NORTH, SOUTH} : new int[]{DOWN, UP};
            };
        }
        return switch (axis) {
            case 1 -> side == 2 || side == 3 ? null : new int[]{NORTH, SOUTH};
            case 2 -> side == 4 || side == 5 ? null : new int[]{WEST, EAST};
            default -> side == 0 || side == 1 ? null : new int[]{DOWN, UP};
        };
    }

    private Object top(Rule rule, Neighbours n, int side, int axis) {
        int dir;
        switch (axis) {
            case 1 -> {
                if (side == 2 || side == 3) {
                    return null;
                }
                dir = SOUTH;
            }
            case 2 -> {
                if (side == 4 || side == 5) {
                    return null;
                }
                dir = EAST;
            }
            default -> {
                if (side == 0 || side == 1) {
                    return null;
                }
                dir = UP;
            }
        }
        return n.connects(dir) ? rule.tiles[0] : null;
    }

    /** {@code intHash}. */
    public static int intHash(int x) {
        x = x ^ 61 ^ x >> 16;
        x += x << 3;
        x ^= x >> 4;
        x *= 668265261;
        x ^= x >> 15;
        return x;
    }

    private static int random(int x, int y, int z, int face) {
        return intHash(intHash(intHash(intHash(face + 37) + x) + z) + y);
    }

    private int randomIndex(Rule rule, View v, int x, int y, int z, int id, int side) {
        if (rule.tiles.length == 1) {
            return 0;
        }
        int face = side / rule.symmetry * rule.symmetry;
        int py = y;
        if (rule.linked) {
            while (py - 1 >= 0 && v.id(x, py - 1, z) == id) {
                py--;
            }
        }
        int r = random(x, py, z, face) & Integer.MAX_VALUE;
        for (int i = 0; i < rule.randomLoops; i++) {
            r = intHash(r);
        }
        if (rule.sumWeights == null) {
            return r % rule.tiles.length;
        }
        int w = r % rule.sumAllWeights;
        for (int i = 0; i < rule.sumWeights.length; i++) {
            if (w < rule.sumWeights[i]) {
                return i;
            }
        }
        return 0;
    }

    private int repeatIndex(Rule rule, int x, int y, int z, int side) {
        if (rule.tiles.length == 1) {
            return 0;
        }
        int nx;
        int ny;
        switch (side) {
            case 0 -> {
                nx = x;
                ny = rules189 ? -z - 1 : z;
            }
            case 1 -> {
                nx = x;
                ny = z;
            }
            case 2 -> {
                nx = -x - 1;
                ny = -y;
            }
            case 3 -> {
                nx = x;
                ny = -y;
            }
            case 4 -> {
                nx = z;
                ny = -y;
            }
            case 5 -> {
                nx = -z - 1;
                ny = -y;
            }
            default -> {
                nx = 0;
                ny = 0;
            }
        }
        nx = Math.floorMod(nx, rule.width);
        ny = Math.floorMod(ny, rule.height);
        return ny * rule.width + nx;
    }

    // ---------------------------------------------------------------------------------------------- overlays (1.8.9)

    private Object overlay(Rule rule, Neighbours n, int side, int axis, boolean fancy, Result result) {
        if (!result.fullQuad || side < 0) {
            return null;
        }
        switch (rule.method) {
            case OVERLAY_FIXED -> addOverlay(rule, tile(rule, 0), result);
            case OVERLAY_RANDOM -> addOverlay(rule, tile(rule, randomIndex(rule, n.v, n.x, n.y, n.z, n.id, side)), result);
            case OVERLAY_REPEAT -> addOverlay(rule, tile(rule, repeatIndex(rule, n.x, n.y, n.z, side)), result);
            case OVERLAY_CTM -> addOverlay(rule, tile(rule, ctmIndex(n, side, axis, fancy, rule)), result);
            default -> overlayEdges(rule, n, side, axis, result);
        }
        return null;
    }

    private static void addOverlay(Rule rule, Object tile, Result result) {
        if (tile != null && tile != KEEP) {
            result.overlayTiles.add(tile);
            result.overlayRules.add(rule);
        }
    }

    /** The {@code overlay} method: the edges of different full-cube neighbours painted onto this face. */
    private void overlayEdges(Rule rule, Neighbours n, int side, int axis, Result result) {
        int[] f = frame(side, axis);
        int l = f[0], r = f[1], b = f[2], t = f[3];
        boolean sl = overlayNeighbour(rule, n, side, l, -1);
        boolean sr = overlayNeighbour(rule, n, side, r, -1);
        boolean sb = overlayNeighbour(rule, n, side, b, -1);
        boolean st = overlayNeighbour(rule, n, side, t, -1);
        if (sl && sr && sb && st) {
            addOverlay(rule, tile(rule, 8), result);
            return;
        }
        if (sl && sr && sb) {
            addOverlay(rule, tile(rule, 5), result);
            return;
        }
        if (sl && sb && st) {
            addOverlay(rule, tile(rule, 6), result);
            return;
        }
        if (sr && sb && st) {
            addOverlay(rule, tile(rule, 12), result);
            return;
        }
        if (sl && sr && st) {
            addOverlay(rule, tile(rule, 13), result);
            return;
        }
        boolean ebr = overlayNeighbour(rule, n, side, r, b);
        boolean ebl = overlayNeighbour(rule, n, side, l, b);
        boolean etr = overlayNeighbour(rule, n, side, r, t);
        boolean etl = overlayNeighbour(rule, n, side, l, t);
        if (sr && sb) {
            addOverlay(rule, tile(rule, 3), result);
            if (etl) {
                addOverlay(rule, tile(rule, 16), result);
            }
            return;
        }
        if (sl && sb) {
            addOverlay(rule, tile(rule, 4), result);
            if (etr) {
                addOverlay(rule, tile(rule, 14), result);
            }
            return;
        }
        if (sr && st) {
            addOverlay(rule, tile(rule, 10), result);
            if (ebl) {
                addOverlay(rule, tile(rule, 2), result);
            }
            return;
        }
        if (sl && st) {
            addOverlay(rule, tile(rule, 11), result);
            if (ebr) {
                addOverlay(rule, tile(rule, 0), result);
            }
            return;
        }
        boolean ml = matching(rule, n, side, l);
        boolean mr = matching(rule, n, side, r);
        boolean mb = matching(rule, n, side, b);
        boolean mt = matching(rule, n, side, t);
        if (sl) {
            addOverlay(rule, tile(rule, 9), result);
        }
        if (sr) {
            addOverlay(rule, tile(rule, 7), result);
        }
        if (sb) {
            addOverlay(rule, tile(rule, 1), result);
        }
        if (st) {
            addOverlay(rule, tile(rule, 15), result);
        }
        if (ebr && (mr || mb) && !sr && !sb) {
            addOverlay(rule, tile(rule, 0), result);
        }
        if (ebl && (ml || mb) && !sl && !sb) {
            addOverlay(rule, tile(rule, 2), result);
        }
        if (etr && (mr || mt) && !sr && !st) {
            addOverlay(rule, tile(rule, 14), result);
        }
        if (etl && (ml || mt) && !sl && !st) {
            addOverlay(rule, tile(rule, 16), result);
        }
    }

    /** Whether the block in front of the face at nx, ny, nz leaves it visible: not opaque, not a snow layer on top. */
    private boolean open(Neighbours n, int side, int nx, int ny, int nz) {
        int ax = nx + DX[side];
        int ay = ny + DY[side];
        int az = nz + DZ[side];
        return !n.v.opaqueCube(ax, ay, az) && !(side == UP && n.v.snowLayer(ax, ay, az));
    }

    /** {@code isNeighbourOverlay} at the block one or two steps away ({@code b} -1 for one). */
    private boolean overlayNeighbour(Rule rule, Neighbours n, int side, int a, int b) {
        int nx = n.x + DX[a] + (b >= 0 ? DX[b] : 0);
        int ny = n.y + DY[a] + (b >= 0 ? DY[b] : 0);
        int nz = n.z + DZ[a] + (b >= 0 ? DZ[b] : 0);
        View v = n.v;
        if (!v.fullCube(nx, ny, nz)) {
            return false;
        }
        if (rule.connectBlocks != null && !matches(rule.connectBlocks, v.id(nx, ny, nz), v.meta(nx, ny, nz))) {
            return false;
        }
        if (rule.connectTiles != null && !contains(rule.connectTiles, v.icon(nx, ny, nz, side))) {
            return false;
        }
        return open(n, side, nx, ny, nz) && !n.connects(nx, ny, nz);
    }

    /** {@code isNeighbourMatching}. */
    private boolean matching(Rule rule, Neighbours n, int side, int dir) {
        int nx = n.x + DX[dir];
        int ny = n.y + DY[dir];
        int nz = n.z + DZ[dir];
        View v = n.v;
        if (v.air(nx, ny, nz)) {
            return false;
        }
        int nid = v.id(nx, ny, nz);
        int nmeta = v.meta(nx, ny, nz);
        if (rule.matchBlocks != null && !matches(rule.matchBlocks, nid, nmeta)) {
            return false;
        }
        if (rule.metadata != -1 && (nmeta > 15 || (rule.metadata >> nmeta & 1) == 0)) {
            return false;
        }
        if (rule.matchTiles != null && v.icon(nx, ny, nz, side) != n.icon) {
            return false;
        }
        return open(n, side, nx, ny, nz);
    }

    /** {@code ctm_compact}'s pieces of a 47-index, in the format's order; see the 1.8.9 mesher for the geometry. */
    public static final class Compact {
        /** Piece rectangles in the sprite's 0..16 space: x1, y1, x2, y2. */
        public static final int UP = 0, DOWN = 1, LEFT = 2, RIGHT = 3, UP_LEFT = 4, UP_RIGHT = 5, DOWN_LEFT = 6, DOWN_RIGHT = 7;
        public static final int[][] RECT = {{0, 0, 16, 8}, {0, 8, 16, 16}, {0, 0, 8, 16}, {8, 0, 16, 16}, {0, 0, 8, 8}, {8, 0, 16, 8},
                {0, 8, 8, 16}, {8, 8, 16, 16}};
        private static final Map<Integer, int[]> WHOLE = new HashMap<>();
        private static final Map<Integer, int[]> H = new HashMap<>();
        private static final Map<Integer, int[]> V = new HashMap<>();
        private static final Map<Integer, int[]> Q = new HashMap<>();

        static {
            WHOLE.put(2, new int[]{3});
            WHOLE.put(24, new int[]{2});
            WHOLE.put(26, new int[]{1});
            WHOLE.put(46, new int[]{4});
            H.put(1, new int[]{0, 3});
            H.put(3, new int[]{3, 0});
            H.put(25, new int[]{2, 1});
            H.put(27, new int[]{1, 2});
            V.put(12, new int[]{0, 2});
            V.put(14, new int[]{3, 1});
            V.put(36, new int[]{2, 0});
            V.put(38, new int[]{1, 3});
            int[][] q = {{4, 0, 3, 2, 4}, {5, 3, 0, 4, 2}, {6, 2, 4, 2, 4}, {7, 3, 3, 4, 4}, {8, 4, 1, 4, 4}, {9, 4, 4, 4, 1},
                    {10, 1, 4, 1, 4}, {11, 1, 1, 4, 4}, {13, 0, 3, 2, 1}, {15, 3, 0, 1, 2}, {16, 2, 4, 0, 3}, {17, 4, 2, 3, 0},
                    {18, 4, 4, 3, 3}, {19, 4, 2, 4, 2}, {20, 1, 4, 4, 4}, {21, 4, 4, 1, 4}, {22, 4, 4, 1, 1}, {23, 4, 1, 4, 1},
                    {28, 2, 4, 2, 1}, {29, 3, 3, 1, 4}, {30, 2, 1, 2, 4}, {31, 3, 3, 4, 1}, {32, 1, 1, 1, 4}, {33, 1, 1, 4, 1},
                    {34, 4, 1, 1, 4}, {35, 1, 4, 4, 1}, {37, 2, 1, 0, 3}, {39, 1, 2, 3, 0}, {40, 4, 1, 3, 3}, {41, 1, 2, 4, 2},
                    {42, 1, 4, 3, 3}, {43, 4, 2, 1, 2}, {44, 1, 4, 1, 1}, {45, 4, 1, 1, 1}};
            for (int[] row : q) {
                Q.put(row[0], new int[]{row[1], row[2], row[3], row[4]});
            }
        }

        private Compact() {
        }

        /** The pieces of a 47-index: pairs of (piece rectangle, tile index). */
        public static int[] pieces(int index) {
            int[] h = H.get(index);
            if (h != null) {
                return new int[]{LEFT, h[0], RIGHT, h[1]};
            }
            int[] v = V.get(index);
            if (v != null) {
                return new int[]{UP, v[0], DOWN, v[1]};
            }
            int[] q = Q.get(index);
            if (q != null) {
                int ul = q[0], ur = q[1], dl = q[2], dr = q[3];
                if (ul == ur) {
                    return dl == dr ? new int[]{UP, ul, DOWN, dl} : new int[]{UP, ul, DOWN_LEFT, dl, DOWN_RIGHT, dr};
                }
                if (dl == dr) {
                    return new int[]{UP_LEFT, ul, UP_RIGHT, ur, DOWN, dl};
                }
                if (ul == dl) {
                    return ur == dr ? new int[]{LEFT, ul, RIGHT, ur} : new int[]{LEFT, ul, UP_RIGHT, ur, DOWN_RIGHT, dr};
                }
                if (ur == dr) {
                    return new int[]{UP_LEFT, ul, DOWN_LEFT, dl, RIGHT, ur};
                }
                return new int[]{UP_LEFT, ul, UP_RIGHT, ur, DOWN_LEFT, dl, DOWN_RIGHT, dr};
            }
            int[] whole = WHOLE.get(index);
            return new int[]{-1, whole != null ? whole[0] : 0};
        }
    }
}
