package dev.lich.ichor.pack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * Resource packs' container GUI textures as OptiFine on 1.8.9 has them: {@code optifine/gui/container/**.properties}
 * rules by container, name, biome, height and the container's own conditions (a chest's size, a beacon's levels, a
 * villager's profession, ...), each replacing some of the textures under {@code textures/gui/}. The version finds the
 * container and fills in a {@link Subject}.
 */
public final class CustomGuis {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    /** Christmas by the computer's date, worked out once. */
    public static final boolean CHRISTMAS;

    static {
        Calendar calendar = Calendar.getInstance();
        CHRISTMAS = calendar.get(Calendar.MONTH) + 1 == 12 && calendar.get(Calendar.DAY_OF_MONTH) >= 24
                && calendar.get(Calendar.DAY_OF_MONTH) <= 26;
    }

    /** The containers, in OptiFine's order. */
    public enum Container {
        ANVIL("anvil"), BEACON("beacon"), BREWING_STAND("brewing_stand"), CHEST("generic_54"), CRAFTING("crafting_table"),
        DISPENSER("dispenser"), ENCHANTMENT("enchanting_table"), FURNACE("furnace"), HOPPER("hopper"), HORSE("horse"),
        VILLAGER("villager"), SHULKER_BOX("shulker_box"), CREATIVE(null), INVENTORY("inventory");

        /** The container's main texture, or null. */
        final String texture;

        Container(String texture) {
            this.texture = texture == null ? null : "textures/gui/container/" + texture + ".png";
        }
    }

    /** What the version knows of the open container. Unknown numbers are -1, unknown names null. */
    public static final class Subject {
        public Container container;
        public int biome = -1;
        public int y;
        public String name;
        public int beaconLevels = -1;
        public boolean large;
        public boolean trapped;
        public boolean christmas;
        public boolean ender;
        /** horse, donkey, mule, dispenser or dropper; null for none. */
        public String variant;
        public int profession = -1;
        /** A villager's career; 0 where the game has none (1.7.10), which matches a rule without careers only. */
        public int career = -1;
    }

    private static final class Rule {
        Container container;
        final Map<String, String> textures = new HashMap<>();
        Formats.NameMatch name;
        boolean[] biomes;
        int[][] heights;
        Boolean large;
        Boolean trapped;
        Boolean christmas;
        Boolean ender;
        int[][] levels;
        int[][] professions;
        Set<String> variants;

        boolean matches(Subject s) {
            if (container != s.container) {
                return false;
            }
            if (biomes != null && (s.biome < 0 || s.biome >= biomes.length || !biomes[s.biome])) {
                return false;
            }
            if (heights != null && !Formats.inRanges(heights, s.y)) {
                return false;
            }
            if (name != null && (s.name == null || !name.matches(s.name))) {
                return false;
            }
            switch (container) {
                case BEACON -> {
                    return s.beaconLevels >= 0 && (levels == null || Formats.inRanges(levels, s.beaconLevels));
                }
                case CHEST -> {
                    return (large == null || large == s.large) && (trapped == null || trapped == s.trapped)
                            && (christmas == null || christmas == s.christmas) && (ender == null || ender == s.ender);
                }
                case DISPENSER, HORSE -> {
                    return s.variant != null && (variants == null || variants.contains(s.variant));
                }
                case VILLAGER -> {
                    return professions == null || profession(professions, s.profession, s.career);
                }
                default -> {
                    return true;
                }
            }
        }
    }

    /** The version's lookups for parsing: a biome list as a table by biome id. */
    public interface Host extends Formats.Files {
        boolean[] biomes(String value);
    }

    private final Map<Container, List<Rule>> rules = new EnumMap<>(Container.class);

    private CustomGuis() {
    }

    /** The packs' rules, highest pack first and each pack's files in path order; null when there are none. */
    public static CustomGuis load(Host host) {
        CustomGuis guis = new CustomGuis();
        PackFiles files = host.files();
        int count = 0;
        for (int pack = files.size() - 1; pack >= 0; pack--) {
            List<String> paths = new ArrayList<>();
            for (String name : files.names(pack)) {
                if (name.startsWith("optifine/gui/container/") && name.endsWith(".properties")) {
                    paths.add(name);
                }
            }
            paths.sort(null);
            for (String path : paths) {
                Rule rule = parse(host, files, pack, path);
                if (rule != null) {
                    guis.rules.computeIfAbsent(rule.container, c -> new ArrayList<>()).add(rule);
                    count++;
                }
            }
        }
        if (count == 0) {
            return null;
        }
        LOG.info("Ichor: custom GUIs: {} rules", count);
        return guis;
    }

    /** The textures the first rule that matches replaces (path to path), or null. */
    public Map<String, String> textures(Subject subject) {
        List<Rule> list = rules.get(subject.container);
        if (list == null) {
            return null;
        }
        for (Rule rule : list) {
            if (rule.matches(subject)) {
                return rule.textures;
            }
        }
        return null;
    }

    private static Rule parse(Host host, PackFiles files, int pack, String path) {
        Properties props = new Formats.OrderedProperties();
        try (InputStream in = files.open(pack, path)) {
            if (in == null) {
                return null;
            }
            props.load(in);
        } catch (Exception e) {
            LOG.warn("Ichor: can't read {}: {}", path, e.toString());
            return null;
        }
        String basePath = Formats.folder(path);
        Rule rule = new Rule();
        String container = props.getProperty("container");
        if (container != null) {
            for (Container c : Container.values()) {
                if (c.name().equalsIgnoreCase(container.trim())) {
                    rule.container = c;
                }
            }
        }
        if (rule.container == null) {
            LOG.warn("Ichor: custom GUI {}: no container", path);
            return null;
        }
        String main = props.getProperty("texture");
        if (main != null && rule.container.texture != null) {
            rule.textures.put(rule.container.texture, texture(main, basePath));
        }
        for (String key : props.stringPropertyNames()) {
            if (key.startsWith("texture.")) {
                String rel = key.substring("texture.".length()).replace('\\', '/');
                if (rel.startsWith("/")) {
                    rel = rel.substring(1);
                }
                if (rel.endsWith(".png")) {
                    rel = rel.substring(0, rel.length() - 4);
                }
                rule.textures.put("textures/gui/" + rel + ".png", texture(props.getProperty(key), basePath));
            }
        }
        if (rule.textures.isEmpty()) {
            LOG.warn("Ichor: custom GUI {}: no texture", path);
            return null;
        }
        String name = props.getProperty("name");
        if (name != null) {
            rule.name = Formats.NameMatch.parse(name);
        }
        String biomes = props.getProperty("biomes");
        if (biomes != null) {
            rule.biomes = host.biomes(biomes);
        }
        String heights = props.getProperty("heights");
        if (heights != null) {
            rule.heights = Formats.rangeList(heights, path);
        }
        rule.large = Formats.parseBoolean(props.getProperty("large"), path);
        rule.trapped = Formats.parseBoolean(props.getProperty("trapped"), path);
        rule.christmas = Formats.parseBoolean(props.getProperty("christmas"), path);
        rule.ender = Formats.parseBoolean(props.getProperty("ender"), path);
        String levels = props.getProperty("levels");
        if (levels != null) {
            rule.levels = Formats.rangeList(levels, path);
        }
        String professions = props.getProperty("professions");
        if (professions != null) {
            rule.professions = RandomEntities.professions(professions);
            if (rule.professions == null) {
                LOG.warn("Ichor: custom GUI {}: bad professions {}", path, professions);
                return null;
            }
        }
        String variants = props.getProperty("variants");
        if (variants != null) {
            Set<String> allowed = rule.container == Container.HORSE ? Set.of("horse", "donkey", "mule", "llama")
                    : rule.container == Container.DISPENSER ? Set.of("dispenser", "dropper") : Set.of();
            rule.variants = new java.util.HashSet<>();
            for (String token : variants.trim().toLowerCase(Locale.ROOT).split(" +")) {
                if (!allowed.contains(token)) {
                    LOG.warn("Ichor: custom GUI {}: bad variants {}", path, variants);
                    return null;
                }
                rule.variants.add(token);
            }
        }
        String colors = props.getProperty("colors");
        if (colors != null && RandomEntities.dyes(colors.toLowerCase(Locale.ROOT)) == null) {
            LOG.warn("Ichor: custom GUI {}: bad colors {}", path, colors);
            return null;
        }
        return rule;
    }

    /** A rule's texture: resolved as a path, .png added, and always put under the properties' folder. */
    private static String texture(String value, String basePath) {
        String path = Formats.fixPath(value.trim(), basePath);
        if (!path.endsWith(".png")) {
            path += ".png";
        }
        return basePath + "/" + path;
    }

    private static boolean profession(int[][] professions, int profession, int career) {
        if (career < 0) {
            return false;
        }
        for (int[] entry : professions) {
            if (entry[0] != profession) {
                continue;
            }
            if (entry.length == 1) {
                return true;
            }
            for (int i = 1; i < entry.length; i++) {
                if (entry[i] == career) {
                    return true;
                }
            }
        }
        return false;
    }
}
