package dev.lich.ichor.pack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.StringTokenizer;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resource packs' random entity textures in OptiFine's format: an entity's texture replaced by one of its numbered
 * alternatives ({@code creeper2.png}, {@code creeper3.png}, ...) picked from the entity's id, or by rules
 * ({@code creeper.properties}: biomes, heights, names, professions, health, ...). OptiFine on 1.8.9 reads
 * {@code optifine/random/} and {@code mcpatcher/mob/} and the tile entities' and paintings' textures too; on 1.7.10 it
 * reads {@code mcpatcher/mob/} for mobs only, with fewer keys. Each version's {@code pack.RandomMobs} hooks the game's
 * texture binds while an entity is drawn and fills in a {@link Subject}.
 */
public final class RandomEntities {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final String[] DEPENDENT = {"_armor", "_eyes", "_exploding", "_shooting", "_fur", "_invulnerable",
            "_angry", "_tame", "_collar"};
    /** EnumDyeColor's names, in its order (the wool metadata). */
    public static final String[] DYES = {"white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
            "silver", "cyan", "purple", "blue", "brown", "green", "red", "black"};
    private static final Entry NONE = new Entry(null, null);

    /** What reading the packs needs from the version. */
    public interface Host extends Formats.Files {
        /** Whether the 1.8.9 rules apply, else the 1.7.10 ones. */
        boolean rules189();

        /** The biome ids an OptiFine biome list names ({@code !} negates), as a membership table by id, or null. */
        boolean[] biomes(String value);
    }

    /** The entity being drawn, as the rules ask about it; filled in by the version before each lookup. */
    public static final class Subject {
        public int id;
        /** The biome at its spawn position, or -1. */
        public int biome = -1;
        public boolean hasPosition;
        public int y;
        public boolean living;
        public int health;
        public int maxHealth;
        public String name;
        public boolean villager;
        public int profession;
        public int career;
        public boolean wolf;
        /** The collar's dye index if a tamed wolf, else -1. */
        public int collar = -1;
        public boolean child;
        public boolean world;
        public int moonPhase;
        public int dayTime;
        /** 0 clear, 1 rain, 2 thunder. */
        public int weather;
    }

    private final Host host;
    private final boolean rules189;
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();

    public RandomEntities(Host host) {
        this.host = host;
        this.rules189 = host.rules189();
    }

    /** Whether a texture (a path in the minecraft domain) has alternatives: rules or numbered variants. */
    public boolean varies(String path) {
        return entries.computeIfAbsent(path, this::make) != NONE;
    }

    /** Whether {@link #texture} may give another texture for {@code path}: if not, the entity needn't be looked at. */
    public boolean replaces(String path) {
        return entry(path) != null;
    }

    /** The alternatives of an entity's texture, or null. */
    private Entry entry(String path) {
        String lookup = path;
        if (rules189 && path.startsWith("horse/")) {
            lookup = horse(path);
        }
        if (!lookup.startsWith("textures/entity/") && !(rules189 && lookup.startsWith("textures/painting/"))) {
            return null;
        }
        Entry entry = entries.computeIfAbsent(lookup, this::make);
        return entry == NONE ? null : entry;
    }

    /** A texture's alternatives: rules, or plain numbered variants. */
    private record Entry(Rule[] rules, String[] variants) {
    }

    private static final class Rule {
        final int index;
        String[] textures;
        int[] weights;
        int[] sums;
        int sumAll;
        boolean[] biomes;
        int[][] heights;
        int[][] health;
        boolean healthPercent;
        Formats.NameMatch name;
        int[][] professions;
        boolean[] collars;
        Boolean baby;
        int[][] moonPhases;
        int[][] dayTimes;
        boolean[] weather;

        Rule(int index) {
            this.index = index;
        }
    }

    /**
     * The texture to bind in place of {@code path} (a path in the minecraft domain) for this entity, or null for the
     * texture itself.
     */
    public String texture(String path, Subject subject) {
        Entry entry = entry(path);
        if (entry == null) {
            return null;
        }
        if (entry.rules != null) {
            for (Rule rule : entry.rules) {
                if (matches(rule, subject)) {
                    return pick(rule, subject.id);
                }
            }
        }
        if (entry.variants != null) {
            return entry.variants[Math.floorMod(subject.id, entry.variants.length)];
        }
        return null;
    }

    private static final String[] HORSE_ABBR = {"hwh", "hcr", "hch", "hbr", "hbl", "hgr", "hdb"};
    private static final String[] HORSE_COATS = {"white", "creamy", "chestnut", "brown", "black", "gray", "darkbrown"};

    private static String horse(String path) {
        for (int i = 0; i < HORSE_ABBR.length; i++) {
            if (path.startsWith(HORSE_ABBR[i], "horse/".length())) {
                return "textures/entity/horse/horse_" + HORSE_COATS[i] + ".png";
            }
        }
        return path;
    }

    private static String pick(Rule rule, int id) {
        if (rule.weights == null) {
            return rule.textures[Math.floorMod(id, rule.textures.length)];
        }
        int r = Math.floorMod(id, rule.sumAll);
        for (int i = 0; i < rule.sums.length; i++) {
            if (rule.sums[i] > r) {
                return rule.textures[i];
            }
        }
        return rule.textures[0];
    }

    private boolean matches(Rule rule, Subject s) {
        if (rule.biomes != null && (s.biome < 0 || s.biome >= rule.biomes.length || !rule.biomes[s.biome])) {
            return false;
        }
        if (rule.heights != null && s.hasPosition) {
            boolean in = Formats.inRanges(rule.heights, s.y);
            if (!rules189) {
                // 1.7.10: a rule with a height test is decided by it alone.
                return in;
            }
            if (!in) {
                return false;
            }
        }
        if (rule.health != null) {
            int health = s.health;
            if (rule.healthPercent && s.maxHealth > 0) {
                health = (int) (health * 100.0 / s.maxHealth);
            }
            if (!Formats.inRanges(rule.health, health)) {
                return false;
            }
        }
        if (rule.name != null && !rule.name.matches(s.name)) {
            return false;
        }
        if (rule.professions != null && s.villager) {
            if (s.profession < 0 || s.career < 0) {
                return false;
            }
            boolean found = false;
            for (int[] profession : rule.professions) {
                if (profession[0] != s.profession) {
                    continue;
                }
                if (profession.length == 1) {
                    found = true;
                    break;
                }
                for (int i = 1; i < profession.length; i++) {
                    if (profession[i] == s.career) {
                        found = true;
                        break;
                    }
                }
                if (found) {
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        if (rule.collars != null && s.wolf && (s.collar < 0 || !rule.collars[s.collar])) {
            return false;
        }
        if (rule.baby != null && s.living && s.child != rule.baby) {
            return false;
        }
        if (s.world) {
            if (rule.moonPhases != null && !Formats.inRanges(rule.moonPhases, s.moonPhase)) {
                return false;
            }
            if (rule.dayTimes != null && !Formats.inRanges(rule.dayTimes, s.dayTime)) {
                return false;
            }
            if (rule.weather != null && !rule.weather[s.weather]) {
                return false;
            }
        }
        return true;
    }

    // Reading

    /** The tree path of a texture: optifine/random/... or mcpatcher/mob/..., or null if it has none. */
    private static String treePath(String base, boolean mcpatcher) {
        if (mcpatcher) {
            return base.startsWith("textures/entity/") ? "mcpatcher/mob/" + base.substring("textures/entity/".length()) : null;
        }
        return base.startsWith("textures/") ? "optifine/random/" + base.substring("textures/".length()) : null;
    }

    private static String indexed(String path, int index) {
        int dot = path.lastIndexOf('.');
        return dot < 0 ? null : path.substring(0, dot) + index + path.substring(dot);
    }

    private Entry make(String base) {
        try {
            Entry entry = null;
            if (rules189) {
                entry = make(base, false);
            }
            if (entry == null) {
                entry = make(base, true);
            }
            return entry == null ? NONE : entry;
        } catch (RuntimeException e) {
            LOG.warn("Ichor: random textures of {}: {}", base, e.toString());
            return NONE;
        }
    }

    private Entry make(String base, boolean mcpatcher) {
        String tree = treePath(base, mcpatcher);
        if (tree == null) {
            return null;
        }
        String propsPath = tree.substring(0, tree.length() - 4) + ".properties";
        if (!host.has(propsPath)) {
            propsPath = parentProperties(tree);
        }
        if (propsPath != null) {
            Properties props = Formats.properties(host, propsPath);
            if (props != null) {
                return new Entry(rules(props, propsPath, base), null);
            }
        }
        List<String> variants = new ArrayList<>();
        variants.add(base);
        for (int i = 1; i < variants.size() + 10; i++) {
            String variant = indexed(tree, i + 1);
            if (variant != null && host.has(variant)) {
                variants.add(variant);
            }
        }
        if (variants.size() <= 1) {
            return null;
        }
        LOG.info("Ichor: random textures: {}, {} variants", base, variants.size());
        return new Entry(null, variants.toArray(new String[0]));
    }

    /** {@code sheep_fur.png} without its own properties uses {@code sheep.properties}. */
    private String parentProperties(String tree) {
        String noExt = tree.substring(0, tree.length() - 4);
        for (String suffix : DEPENDENT) {
            if (noExt.endsWith(suffix)) {
                String parent = noExt.substring(0, noExt.length() - suffix.length()) + ".properties";
                return host.has(parent) ? parent : null;
            }
        }
        return null;
    }

    private Rule[] rules(Properties props, String path, String base) {
        List<Rule> rules = new ArrayList<>();
        int count = props.size();
        for (int i = 1; i <= count; i++) {
            String textures = rules189 ? props.getProperty("textures." + i) : null;
            if (textures == null) {
                textures = props.getProperty("skins." + i);
            }
            if (textures == null) {
                continue;
            }
            Rule rule = rule(props, path, base, i, textures);
            if (rule != null) {
                rules.add(rule);
            }
        }
        LOG.info("Ichor: random textures: {}, {} rules", base, rules.size());
        return rules.toArray(new Rule[0]);
    }

    private Rule rule(Properties props, String path, String base, int i, String textureList) {
        String what = path + " rule " + i;
        Rule rule = new Rule(i);
        int[] numbers = Formats.intList(textureList, what);
        if (numbers == null || numbers.length == 0) {
            LOG.warn("Ichor: {}: no textures", what);
            return null;
        }
        boolean mcpatcher = path.startsWith("mcpatcher/mob/");
        String tree = treePath(base, mcpatcher);
        if (tree == null) {
            LOG.warn("Ichor: {}: no folder for {}", what, base);
            return null;
        }
        rule.textures = new String[numbers.length];
        for (int t = 0; t < numbers.length; t++) {
            if (numbers[t] <= 1) {
                rule.textures[t] = base;
                continue;
            }
            String texture = indexed(tree, numbers[t]);
            if (texture == null || !host.has(texture)) {
                LOG.warn("Ichor: {}: no texture {}", what, texture);
                return null;
            }
            rule.textures[t] = texture;
        }
        int[] weights = Formats.intList(props.getProperty("weights." + i), what);
        if (weights != null) {
            int n = rule.textures.length;
            int[] w = new int[n];
            int sum = 0;
            for (int value : weights) {
                sum += value;
            }
            int average = weights.length == 0 ? 0 : sum / weights.length;
            for (int t = 0; t < n; t++) {
                w[t] = t < weights.length ? weights[t] : average;
            }
            rule.weights = w;
            rule.sums = new int[n];
            int total = 0;
            for (int t = 0; t < n; t++) {
                if (w[t] < 0) {
                    LOG.warn("Ichor: {}: negative weight", what);
                    return null;
                }
                total += w[t];
                rule.sums[t] = total;
            }
            rule.sumAll = total <= 0 ? 1 : total;
        }
        String biomes = props.getProperty("biomes." + i);
        if (biomes != null) {
            rule.biomes = host.biomes(biomes);
        }
        rule.heights = Formats.rangeList(props.getProperty("heights." + i), what);
        if (rule.heights == null) {
            rule.heights = minMaxHeight(props, i);
        }
        String name = props.getProperty("name." + i);
        if (name != null) {
            rule.name = Formats.NameMatch.parse(name);
        }
        String professions = props.getProperty("professions." + i);
        if (professions != null) {
            rule.professions = professions(professions);
            if (rule.professions == null) {
                LOG.warn("Ichor: {}: bad professions {}", what, professions);
                return null;
            }
        }
        if (rules189) {
            String health = props.getProperty("health." + i);
            if (health != null) {
                rule.healthPercent = health.contains("%");
                rule.health = Formats.rangeList(health.replace("%", ""), what);
            }
            String collars = props.getProperty("collarColors." + i);
            if (collars != null) {
                rule.collars = dyes(collars);
                if (rule.collars == null) {
                    LOG.warn("Ichor: {}: bad collar colours {}", what, collars);
                    return null;
                }
            }
            rule.baby = Formats.parseBoolean(props.getProperty("baby." + i), what);
            rule.moonPhases = Formats.rangeList(props.getProperty("moonPhase." + i), what);
            rule.dayTimes = Formats.rangeList(props.getProperty("dayTime." + i), what);
            rule.weather = weather(props.getProperty("weather." + i));
        }
        return rule;
    }

    private static int[][] minMaxHeight(Properties props, int i) {
        String min = props.getProperty("minHeight." + i);
        String max = props.getProperty("maxHeight." + i);
        if (min == null && max == null) {
            return null;
        }
        int low = min == null ? 0 : Formats.parseInt(min, -1);
        int high = max == null ? 256 : Formats.parseInt(max, -1);
        if (low < 0 || high < 0) {
            return null;
        }
        return new int[][]{{low, high}};
    }

    private static final String[] PROFESSIONS = {"farmer", "librarian", "priest", "blacksmith", "butcher", "nitwit"};
    private static final String[][] CAREERS = {{"farmer", "fisherman", "shepherd", "fletcher"}, {"librarian", "cartographer"},
            {"cleric"}, {"armor", "weapon", "tool"}, {"butcher", "leather"}, {"nitwit"}};

    /** Professions: {@code prof[:career,career]} per token; [profession, careers...]; null if any is bad. */
    static int[][] professions(String value) {
        List<int[]> list = new ArrayList<>();
        for (String token : value.trim().split(" +")) {
            if (token.isEmpty()) {
                continue;
            }
            String t = token.toLowerCase(Locale.ROOT);
            String prof = t;
            String careers = null;
            int colon = t.indexOf(':');
            if (colon >= 0) {
                prof = t.substring(0, colon);
                careers = t.substring(colon + 1);
            }
            int p = Formats.parseInt(prof, -1);
            if (p < 0) {
                for (int k = 0; k < PROFESSIONS.length; k++) {
                    if (PROFESSIONS[k].equals(prof)) {
                        p = k;
                    }
                }
            }
            if (p < 0) {
                return null;
            }
            List<Integer> entry = new ArrayList<>();
            entry.add(p);
            if (careers != null) {
                for (String c : careers.split(",")) {
                    int career = Formats.parseInt(c, -1);
                    if (career < 0 && p < CAREERS.length) {
                        for (int k = 0; k < CAREERS[p].length; k++) {
                            if (CAREERS[p][k].equals(c)) {
                                career = k + 1;
                            }
                        }
                    }
                    if (career < 0) {
                        return null;
                    }
                    entry.add(career);
                }
            }
            int[] array = new int[entry.size()];
            for (int k = 0; k < array.length; k++) {
                array[k] = entry.get(k);
            }
            list.add(array);
        }
        return list.toArray(new int[0][]);
    }

    /** Dye colour names as a table by dye index, or null if any isn't one. */
    public static boolean[] dyes(String value) {
        boolean[] table = new boolean[16];
        StringTokenizer tokens = new StringTokenizer(value, " ");
        while (tokens.hasMoreTokens()) {
            String token = tokens.nextToken();
            int index = -1;
            for (int k = 0; k < DYES.length; k++) {
                if (DYES[k].equalsIgnoreCase(token)) {
                    index = k;
                }
            }
            if (index < 0) {
                return null;
            }
            table[index] = true;
        }
        return table;
    }

    /** clear, rain, thunder; null (no condition) if any token is something else. */
    private static boolean[] weather(String value) {
        if (value == null) {
            return null;
        }
        boolean[] table = new boolean[3];
        StringTokenizer tokens = new StringTokenizer(value, " ");
        while (tokens.hasMoreTokens()) {
            switch (tokens.nextToken().toLowerCase(Locale.ROOT)) {
                case "clear" -> table[0] = true;
                case "rain" -> table[1] = true;
                case "thunder" -> table[2] = true;
                default -> {
                    return null;
                }
            }
        }
        return table;
    }
}
