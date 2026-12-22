package dev.lich.ichor.pack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.StringTokenizer;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Custom item textures as OptiFine on 1.8.9 has them: the rules of every pack's {@code mcpatcher/cit} (and
 * {@code optifine/cit}) folder and its potion images, in one order across the packs (layer, weight, folder, file), and
 * which rule a stack matches (damage, stack size, enchantments, NBT). The version draws what a rule says: an item's
 * texture or model, its enchantment glints, armor textures.
 */
public final class Cit {
    private static final Logger LOG = LogManager.getLogger("Ichor");

    public static final int ITEM = 1;
    public static final int ENCHANTMENT = 2;
    public static final int ARMOR = 3;

    /** 1.8.9's enchantment names and their ids, for 1.7.10, which has no names. */
    public static final Map<String, Integer> ENCHANTMENTS = Map.ofEntries(
            Map.entry("protection", 0), Map.entry("fire_protection", 1), Map.entry("feather_falling", 2),
            Map.entry("blast_protection", 3), Map.entry("projectile_protection", 4), Map.entry("respiration", 5),
            Map.entry("aqua_affinity", 6), Map.entry("thorns", 7), Map.entry("depth_strider", 8), Map.entry("sharpness", 16),
            Map.entry("smite", 17), Map.entry("bane_of_arthropods", 18), Map.entry("knockback", 19), Map.entry("fire_aspect", 20),
            Map.entry("looting", 21), Map.entry("efficiency", 32), Map.entry("silk_touch", 33), Map.entry("unbreaking", 34),
            Map.entry("fortune", 35), Map.entry("power", 48), Map.entry("punch", 49), Map.entry("flame", 50),
            Map.entry("infinity", 51), Map.entry("luck_of_the_sea", 61), Map.entry("lure", 62));

    /** Potion image names and their potion ids (effect potions: b, b+16, b+32, b+48). */
    private static final Map<String, int[]> POTIONS = new HashMap<>();

    static {
        String[] fixed = {"water", "0", "awkward", "16", "thick", "32", "potent", "48", "mundane", "64", "clear", "7",
                "bungling", "23", "charming", "39", "rank", "55", "thin", "15", "debonair", "31", "sparkling", "47", "stinky", "63"};
        for (int i = 0; i < fixed.length; i += 2) {
            POTIONS.put(fixed[i], new int[]{Integer.parseInt(fixed[i + 1])});
        }
        String[] effects = {"regeneration", "1", "movespeed", "2", "speed", "2", "fireresistance", "3", "fire_resistance", "3",
                "poison", "4", "heal", "5", "instant_health", "5", "nightvision", "6", "night_vision", "6", "weakness", "8",
                "damageboost", "9", "strength", "9", "moveslowdown", "10", "slowness", "10", "leaping", "11", "harm", "12",
                "instant_damage", "12", "waterbreathing", "13", "water_breathing", "13", "invisibility", "14"};
        for (int i = 0; i < effects.length; i += 2) {
            int b = Integer.parseInt(effects[i + 1]);
            POTIONS.put(effects[i], new int[]{b, b + 16, b + 32, b + 48});
        }
    }

    /** What the version looks up while parsing. */
    public interface Host extends Formats.Files {
        /** An item's id by name or number, or -1. */
        int itemId(String name);

        /** An enchantment's id by name, or -1. */
        int enchantmentId(String name);
    }

    /** The version's NBT tags, as the conditions walk them. */
    public interface Nbt {
        /** A compound's tag by name; a list's element by index, or its size (a {@link Integer}) for "count"; else null. */
        Object child(Object tag, String segment);

        /** A compound's values or a list's elements; null for any other tag. */
        Collection<?> children(Object tag);

        /** The tag as text: strings raw, numbers in decimal (ints in hex form if asked), others as the game writes them. */
        String text(Object tag, boolean hexInt);
    }

    /** A stack as the rules see it. */
    public static final class Stack {
        public int id;
        public int damage;
        public int maxDamage;
        public int size;
        /** Enchantment ids and levels in NBT order (duplicates kept). */
        public int[] enchantmentIds = new int[0];
        public int[] enchantmentLevels = new int[0];
        public Object nbt;
        public boolean offHand;
    }

    /** One rule. */
    public static final class Rule {
        public String path;
        public String name;
        public String basePath;
        public int type;
        public int[] items;
        /** The main texture's name (a resource path without {@code .png}), or null. */
        public String texture;
        /** {@code texture.<k>} keys (full keys) to texture names. */
        public final Map<String, String> textures = new LinkedHashMap<>();
        public String model;
        public final Map<String, String> models = new LinkedHashMap<>();
        public int[][] damage;
        public boolean damagePercent;
        public int damageMask;
        public int[][] stackSize;
        public int[][] enchantmentIds;
        public int[][] enchantmentLevels;
        final List<NbtCondition> nbt = new ArrayList<>();
        /** 0 any, 1 main, 2 off. */
        public int hand;
        public String blend = "add";
        public float speed;
        public float rotation;
        public int layer;
        public int weight;

        /** A texture name's resource path ({@code textures/items/} for a bare name, {@code .png} added). */
        public static String location(String texture) {
            String path = texture.contains("/") ? texture : "textures/items/" + texture;
            return path + ".png";
        }

        /** A texture name's sprite name in an atlas ({@code textures/} and {@code .png} left out). */
        public static String sprite(String texture) {
            String path = location(texture);
            if (path.startsWith("textures/")) {
                path = path.substring("textures/".length());
            }
            return path.substring(0, path.length() - ".png".length());
        }

        /** The texture for {@code key} ({@code texture.<key>}), or null. */
        public String texture(String key) {
            return textures.get("texture." + key);
        }

        @Override
        public String toString() {
            return path;
        }
    }

    /** One {@code nbt.<path>} condition. */
    static final class NbtCondition {
        String[] parents;
        String name;
        boolean negative;
        Formats.NameMatch value;
        boolean hex;

        boolean matches(Object root, Nbt nbt) {
            boolean m = match(root, nbt);
            return negative != m;
        }

        private boolean match(Object root, Nbt nbt) {
            if (root == null) {
                return false;
            }
            Object tag = root;
            for (String parent : parents) {
                tag = nbt.child(tag, parent);
                if (tag == null) {
                    return false;
                }
            }
            if (name.equals("*")) {
                Collection<?> children = nbt.children(tag);
                if (children == null) {
                    return false;
                }
                for (Object child : children) {
                    if (value.matches(text(child, nbt))) {
                        return true;
                    }
                }
                return false;
            }
            Object child = nbt.child(tag, name);
            return child != null && value.matches(text(child, nbt));
        }

        private String text(Object tag, Nbt nbt) {
            if (tag instanceof Integer count) {
                return hex ? hex(count) : Integer.toString(count);
            }
            return nbt.text(tag, hex);
        }
    }

    /** {@code "#" + toHexString(v)}, left-padded with 0 to six digits. */
    public static String hex(int v) {
        StringBuilder s = new StringBuilder(Integer.toHexString(v));
        while (s.length() < 6) {
            s.insert(0, '0');
        }
        return "#" + s;
    }

    private static final Pattern HEX = Pattern.compile("^#[0-9a-f]{6}+$");
    private static final Comparator<Rule> ORDER = Comparator.<Rule>comparingInt(r -> r.layer)
            .thenComparing((a, b) -> b.weight - a.weight)
            .thenComparing(r -> r.basePath)
            .thenComparing(r -> r.name);

    private final Map<Integer, List<Rule>> itemRules = new HashMap<>();
    private final Map<Integer, List<Rule>> enchantmentRules = new HashMap<>();
    private final List<Rule> all = new ArrayList<>();
    /** {@code mcpatcher/cit.properties}' useGlint. */
    public boolean useGlint = true;

    private Cit() {
    }

    /** Every rule, in pack order (for the version to register textures and models). */
    public List<Rule> rules() {
        return all;
    }

    /** The packs' rules, or null when there are none. */
    public static Cit load(Host host) {
        Cit cit = new Cit();
        PackFiles files = host.files();
        for (int pack = files.size() - 1; pack >= 0; pack--) {
            TreeMap<String, Properties> named = new TreeMap<>();
            for (String path : files.names(pack)) {
                if ((path.startsWith("mcpatcher/cit/") || path.startsWith("optifine/cit/")) && path.endsWith(".properties")) {
                    Properties props = new Formats.OrderedProperties();
                    try (InputStream in = files.open(pack, path)) {
                        if (in == null) {
                            continue;
                        }
                        props.load(in);
                    } catch (Exception e) {
                        LOG.warn("Ichor: can't read {}: {}", path, e.toString());
                        continue;
                    }
                    named.put(path, props);
                } else if (path.endsWith(".png")) {
                    potion(path, named);
                }
            }
            for (Map.Entry<String, Properties> entry : named.entrySet()) {
                Rule rule = parse(host, entry.getKey(), entry.getValue());
                if (rule == null) {
                    continue;
                }
                cit.all.add(rule);
                if (rule.items != null) {
                    for (int id : rule.items) {
                        if (id <= 0) {
                            continue;
                        }
                        cit.itemRules.computeIfAbsent(id, k -> new ArrayList<>()).add(rule);
                    }
                }
                if (rule.type == ENCHANTMENT) {
                    for (int id = 0; id < 256; id++) {
                        if (Formats.inRanges(rule.enchantmentIds, id)) {
                            cit.enchantmentRules.computeIfAbsent(id, k -> new ArrayList<>()).add(rule);
                        }
                    }
                }
            }
            for (List<Rule> list : cit.itemRules.values()) {
                list.sort(ORDER);
            }
            for (List<Rule> list : cit.enchantmentRules.values()) {
                list.sort(ORDER);
            }
        }
        Properties global = Formats.properties(host, "mcpatcher/cit.properties");
        if (global != null && global.getProperty("useGlint") != null) {
            cit.useGlint = Boolean.parseBoolean(global.getProperty("useGlint").trim());
        }
        if (cit.all.isEmpty()) {
            return null;
        }
        LOG.info("Ichor: custom items: {} rules", cit.all.size());
        return cit;
    }

    /** The automatic potion rules: images under {@code mcpatcher/cit/potion/<normal|splash|linger>/}. */
    private static void potion(String path, Map<String, Properties> named) {
        for (String folder : new String[]{"mcpatcher/cit/potion/", "mcpatcher/cit/Potion/"}) {
            if (!path.startsWith(folder)) {
                continue;
            }
            String rest = path.substring(folder.length());
            int slash = rest.indexOf('/');
            if (slash < 0) {
                return;
            }
            String type = rest.substring(0, slash);
            if (!type.equals("normal") && !type.equals("splash") && !type.equals("linger")) {
                return;
            }
            String name = rest.substring(slash + 1, rest.length() - ".png".length());
            if (name.endsWith("_n") || name.endsWith("_s")) {
                return;
            }
            Properties props = new Properties();
            props.setProperty("type", "item");
            if (name.equals("empty") && type.equals("normal")) {
                props.setProperty("items", "374");
            } else {
                int[] ids = POTIONS.get(name);
                if (ids == null) {
                    LOG.warn("Ichor: custom items: unknown potion {}", path);
                    return;
                }
                StringBuilder damage = new StringBuilder();
                for (int id : ids) {
                    damage.append(damage.isEmpty() ? "" : " ").append(type.equals("splash") ? id | 16384 : id);
                }
                props.setProperty("items", "373");
                props.setProperty("damage", damage.toString());
                props.setProperty("damageMask", name.equals("water") || name.equals("mundane") ? "16511" : "16447");
                String file = name.contains("/") ? name.substring(name.lastIndexOf('/') + 1) : name;
                props.setProperty(type.equals("splash") ? "texture.potion_bottle_splash" : "texture.potion_bottle_drinkable", file);
            }
            named.put(path.substring(0, path.length() - ".png".length()) + ".properties", props);
            return;
        }
    }

    private static Rule parse(Host host, String path, Properties props) {
        Rule rule = new Rule();
        rule.path = path;
        rule.basePath = Formats.folder(path);
        String file = path.substring(path.lastIndexOf('/') + 1);
        int dot = file.lastIndexOf('.');
        rule.name = dot >= 0 ? file.substring(0, dot) : file;
        String type = props.getProperty("type", "item");
        rule.type = switch (type) {
            case "item" -> ITEM;
            case "enchantment" -> ENCHANTMENT;
            case "armor" -> ARMOR;
            default -> 0;
        };
        String items = props.getProperty("items");
        if (items == null) {
            items = props.getProperty("matchItems");
        }
        if (items != null) {
            rule.items = items(host, items, path);
        } else if (rule.type == ITEM || rule.type == ARMOR) {
            int id = host.itemId(rule.name);
            rule.items = id > 0 ? new int[]{id} : null;
        }
        for (String key : props.stringPropertyNames()) {
            if (key.startsWith("texture.")) {
                rule.textures.put(key, textureName(props.getProperty(key), rule.basePath));
            } else if (key.startsWith("model.")) {
                rule.models.put(key, modelName(props.getProperty(key), rule.basePath));
            }
        }
        String texture = props.getProperty("texture");
        if (texture == null) {
            texture = props.getProperty("tile");
        }
        if (texture == null) {
            texture = props.getProperty("source");
        }
        if (texture != null) {
            rule.texture = textureName(texture, rule.basePath);
        } else if (rule.type != ARMOR) {
            if (rule.textures.containsKey("texture.bow_standby")) {
                rule.texture = rule.textures.get("texture.bow_standby");
            } else if (props.getProperty("model") == null && rule.models.isEmpty()) {
                rule.texture = textureName(rule.name, rule.basePath);
            }
        }
        String model = props.getProperty("model");
        if (model != null) {
            rule.model = modelName(model, rule.basePath);
        } else if (rule.type != ARMOR && rule.models.containsKey("model.bow_standby")) {
            rule.model = rule.models.get("model.bow_standby");
        }
        String damage = props.getProperty("damage");
        if (damage != null) {
            if (damage.contains("%")) {
                rule.damagePercent = true;
                damage = damage.replace("%", "");
            }
            rule.damage = ranges(damage, null, path);
            rule.damageMask = Formats.parseInt(props.getProperty("damageMask"), 0);
        }
        rule.stackSize = ranges(props.getProperty("stackSize"), null, path);
        String enchantments = props.getProperty("enchantmentIDs");
        if (enchantments == null) {
            enchantments = props.getProperty("enchantments");
        }
        rule.enchantmentIds = ranges(enchantments, host, path);
        rule.enchantmentLevels = ranges(props.getProperty("enchantmentLevels"), null, path);
        for (String key : props.stringPropertyNames()) {
            if (key.startsWith("nbt.")) {
                NbtCondition condition = nbt(key.substring(4), props.getProperty(key));
                if (condition != null) {
                    rule.nbt.add(condition);
                }
            }
        }
        String hand = props.getProperty("hand");
        if (hand != null) {
            rule.hand = switch (hand.toLowerCase(Locale.ROOT)) {
                case "main" -> 1;
                case "off" -> 2;
                default -> 0;
            };
        }
        String blend = props.getProperty("blend");
        if (blend != null) {
            String b = blend.trim().toLowerCase(Locale.ROOT);
            rule.blend = Set.of("alpha", "add", "subtract", "multiply", "dodge", "burn", "screen", "overlay", "replace").contains(b) ? b : "add";
        }
        rule.speed = Formats.parseFloat(props.getProperty("speed"), 0);
        rule.rotation = Formats.parseFloat(props.getProperty("rotation"), 0);
        rule.layer = Formats.parseInt(props.getProperty("layer"), 0);
        rule.weight = Formats.parseInt(props.getProperty("weight"), 0);
        if (rule.name.isEmpty() || rule.type == 0) {
            LOG.warn("Ichor: custom items {}: no name or bad type", path);
            return null;
        }
        if ((rule.type == ITEM || rule.type == ARMOR) && rule.items == null) {
            LOG.warn("Ichor: custom items {}: no items", path);
            return null;
        }
        if (rule.texture == null && rule.textures.isEmpty() && rule.model == null && rule.models.isEmpty()) {
            LOG.warn("Ichor: custom items {}: no texture or model", path);
            return null;
        }
        if (rule.type == ENCHANTMENT && rule.enchantmentIds == null) {
            LOG.warn("Ichor: custom items {}: no enchantments", path);
            return null;
        }
        return rule;
    }

    private static int[] items(Host host, String value, String path) {
        Set<Integer> ids = new java.util.TreeSet<>();
        StringTokenizer tokens = new StringTokenizer(value.trim(), " ");
        while (tokens.hasMoreTokens()) {
            String token = tokens.nextToken();
            int id = Formats.parseInt(token, -1);
            if (id >= 0) {
                ids.add(id);
                continue;
            }
            String[] parts = token.split("-");
            if (token.contains("-") && parts.length == 2) {
                int a = Formats.parseInt(parts[0], -1);
                int b = Formats.parseInt(parts[1], -1);
                if (a >= 0 && b >= 0) {
                    for (int i = Math.min(a, b); i <= Math.max(a, b); i++) {
                        ids.add(i);
                    }
                    continue;
                }
            }
            id = host.itemId(token);
            if (id <= 0) {
                LOG.warn("Ichor: custom items {}: unknown item {}", path, token);
                continue;
            }
            ids.add(id);
        }
        int[] array = new int[ids.size()];
        int i = 0;
        for (int id : ids) {
            array[i++] = id;
        }
        return array;
    }

    /** A list of numbers and ranges; with a host, tokens may be enchantment names. Null if absent or invalid. */
    private static int[][] ranges(String value, Host host, String path) {
        if (value == null) {
            return null;
        }
        List<int[]> list = new ArrayList<>();
        StringTokenizer tokens = new StringTokenizer(value, " ");
        while (tokens.hasMoreTokens()) {
            String token = tokens.nextToken().trim();
            if (host != null) {
                int id = host.enchantmentId(token);
                if (id >= 0) {
                    list.add(new int[]{id, id});
                    continue;
                }
            }
            if (token.indexOf('-') != token.lastIndexOf('-')) {
                LOG.warn("Ichor: custom items {}: bad range {}", path, value);
                return null;
            }
            StringTokenizer parts = new StringTokenizer(token, "- ");
            int[] numbers = new int[parts.countTokens()];
            for (int i = 0; i < numbers.length; i++) {
                numbers[i] = Formats.parseInt(parts.nextToken(), -1);
                if (numbers[i] < 0) {
                    LOG.warn("Ichor: custom items {}: bad range {}", path, value);
                    return null;
                }
            }
            if (numbers.length == 1) {
                int n = numbers[0];
                list.add(token.startsWith("-") ? new int[]{0, n} : token.endsWith("-") ? new int[]{n, 65535} : new int[]{n, n});
            } else if (numbers.length == 2) {
                list.add(new int[]{Math.min(numbers[0], numbers[1]), Math.max(numbers[0], numbers[1])});
            } else {
                LOG.warn("Ichor: custom items {}: bad range {}", path, value);
                return null;
            }
        }
        return list.toArray(new int[0][]);
    }

    /** A texture's path: relative to the rule's folder unless under textures/ or mcpatcher/. */
    static String textureName(String value, String basePath) {
        String v = value.trim();
        if (v.endsWith(".png")) {
            v = v.substring(0, v.length() - 4);
        }
        v = Formats.fixPath(v, basePath);
        if (!v.startsWith(basePath) && !v.startsWith("textures/") && !v.startsWith("mcpatcher/")) {
            v = basePath + "/" + v;
        }
        if (v.endsWith(".png")) {
            v = v.substring(0, v.length() - 4);
        }
        if (v.startsWith("/")) {
            v = v.substring(1);
        }
        return v;
    }

    /** A model's path: relative to the rule's folder unless under block/, item/ or mcpatcher/. */
    static String modelName(String value, String basePath) {
        String v = value.trim();
        if (v.endsWith(".json")) {
            v = v.substring(0, v.length() - 5);
        }
        v = Formats.fixPath(v, basePath);
        if (!v.startsWith(basePath) && !v.startsWith("block/") && !v.startsWith("item/") && !v.startsWith("mcpatcher/")) {
            v = basePath + "/" + v;
        }
        if (v.endsWith(".json")) {
            v = v.substring(0, v.length() - 5);
        }
        if (v.startsWith("/")) {
            v = v.substring(1);
        }
        return v;
    }

    private static NbtCondition nbt(String path, String value) {
        List<String> segments = new ArrayList<>();
        StringTokenizer tokens = new StringTokenizer(path, ".");
        while (tokens.hasMoreTokens()) {
            segments.add(tokens.nextToken());
        }
        if (segments.isEmpty()) {
            return null;
        }
        NbtCondition condition = new NbtCondition();
        condition.name = segments.removeLast();
        condition.parents = segments.toArray(new String[0]);
        String v = value;
        if (v.startsWith("!")) {
            condition.negative = true;
            v = v.substring(1);
        }
        condition.value = Formats.NameMatch.parse(v);
        if (condition.value == null) {
            return null;
        }
        boolean exact = !v.startsWith("pattern:") && !v.startsWith("ipattern:") && !v.startsWith("regex:") && !v.startsWith("iregex:");
        condition.hex = exact && HEX.matcher(Formats.unescapeJava(v)).matches();
        return condition;
    }

    /** The first rule of a type for the stack, or null. */
    public Rule find(Stack stack, int type, Nbt nbt) {
        List<Rule> list = itemRules.get(stack.id);
        if (list == null) {
            return null;
        }
        for (Rule rule : list) {
            if (rule.type == type && matches(rule, stack, nbt)) {
                return rule;
            }
        }
        return null;
    }

    /** The enchantment rules to draw as glint layers, in the stack's enchantment order. */
    public List<Rule> glints(Stack stack, Nbt nbt) {
        List<Rule> layers = new ArrayList<>();
        if (enchantmentRules.isEmpty() || stack.enchantmentIds.length == 0) {
            return layers;
        }
        Set<Integer> seen = new HashSet<>();
        for (int id : stack.enchantmentIds) {
            List<Rule> rules = enchantmentRules.get(id);
            if (rules == null) {
                continue;
            }
            for (Rule rule : rules) {
                if (seen.add(id) && matches(rule, stack, nbt) && rule.texture != null) {
                    layers.add(rule);
                }
            }
        }
        return layers;
    }

    static boolean matches(Rule rule, Stack stack, Nbt nbt) {
        if (rule.damage != null) {
            int d = stack.damage;
            if (rule.damageMask != 0) {
                d &= rule.damageMask;
            }
            if (rule.damagePercent) {
                d = (int) ((double) (d * 100) / (double) stack.maxDamage);
            }
            if (!Formats.inRanges(rule.damage, d)) {
                return false;
            }
        }
        if (rule.stackSize != null && !Formats.inRanges(rule.stackSize, stack.size)) {
            return false;
        }
        if (rule.enchantmentIds != null && !any(rule.enchantmentIds, stack.enchantmentIds)) {
            return false;
        }
        if (rule.enchantmentLevels != null && !any(rule.enchantmentLevels, stack.enchantmentLevels)) {
            return false;
        }
        for (NbtCondition condition : rule.nbt) {
            if (!condition.matches(stack.nbt, nbt)) {
                return false;
            }
        }
        return rule.hand == 0 || (rule.hand == 2) == stack.offHand;
    }

    private static boolean any(int[][] ranges, int[] values) {
        for (int v : values) {
            if (Formats.inRanges(ranges, v)) {
                return true;
            }
        }
        return false;
    }
}
