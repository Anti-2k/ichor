package dev.lich.ichor.shaderpack;

import dev.lich.ichor.pack.Formats;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A pack's {@code block.properties}, {@code item.properties} and {@code entity.properties}: the numbers its programs
 * know things by ({@code block.31=tallgrass double_plant:half=lower}), in the file's order, in which the first that
 * names a thing counts. Which things the names mean is up to each version.
 */
public final class IdMap {
    /** The number, and the things it stands for, separated by spaces. */
    public record Entry(int id, String things) {
    }

    /** What 1.7.10 and 1.8.9 call entities that packs know by newer versions' names, as {@link #entityName} has both. */
    private static final Map<String, String> ENTITIES = Map.ofEntries(Map.entry("magmacube", "lavaslime"),
            Map.entry("zombiepigman", "pigzombie"), Map.entry("zombifiedpiglin", "pigzombie"), Map.entry("horse", "entityhorse"),
            Map.entry("ocelot", "ozelot"), Map.entry("mooshroom", "mushroomcow"), Map.entry("wither", "witherboss"),
            Map.entry("irongolem", "villagergolem"), Map.entry("snowgolem", "snowman"), Map.entry("tnt", "primedtnt"),
            Map.entry("fallingblock", "fallingsand"), Map.entry("minecart", "minecartrideable"),
            Map.entry("chestminecart", "minecartchest"), Map.entry("furnaceminecart", "minecartfurnace"),
            Map.entry("tntminecart", "minecarttnt"), Map.entry("hopperminecart", "minecarthopper"),
            Map.entry("spawnerminecart", "minecartspawner"), Map.entry("commandblockminecart", "minecartcommandblock"),
            Map.entry("fireworksrocket", "fireworksrocketentity"), Map.entry("fireworkrocket", "fireworksrocketentity"),
            Map.entry("potion", "thrownpotion"), Map.entry("enderpearl", "thrownenderpearl"),
            Map.entry("xpbottle", "thrownexpbottle"), Map.entry("experiencebottle", "thrownexpbottle"),
            Map.entry("experienceorb", "xporb"), Map.entry("endcrystal", "endercrystal"),
            Map.entry("eyeofender", "eyeofendersignal"));

    private IdMap() {
    }

    /** The entries of a preprocessed file whose keys start with {@code prefix} and a dot. */
    static List<Entry> read(String text, String prefix) throws IOException {
        List<Entry> entries = new ArrayList<>();
        Formats.OrderedProperties file = new Formats.OrderedProperties();
        file.load(new StringReader(text));
        for (String key : file.orderedKeys()) {
            if (!key.startsWith(prefix + ".")) {
                continue;
            }
            try {
                int id = Integer.parseInt(key.substring(prefix.length() + 1).trim());
                String things = file.getProperty(key).trim().replaceAll("\\s+", " ");
                // The programs get it in 16 bits, as OptiFine gives it to them.
                if (id >= 0 && id <= Short.MAX_VALUE && !things.isEmpty()) {
                    entries.add(new Entry(id, things));
                }
            } catch (NumberFormatException e) {
                // "layer.translucent" and what else newer versions may have.
            }
        }
        return entries;
    }

    /** The numbers by {@link #entityName}, or by the entity's number in the game as text. */
    public static Map<String, Integer> entities(List<Entry> entries) {
        Map<String, Integer> ids = new HashMap<>();
        for (Entry e : entries) {
            for (String name : e.things.split(" ")) {
                ids.putIfAbsent(entityName(name), e.id);
            }
        }
        return ids;
    }

    /** An entity's name as the game ({@code VillagerGolem}) or a pack ({@code minecraft:iron_golem}) gives it, made the same. */
    public static String entityName(String name) {
        String plain = name.startsWith("minecraft:") ? name.substring("minecraft:".length()) : name;
        plain = plain.replace("_", "").toLowerCase(Locale.ROOT);
        return ENTITIES.getOrDefault(plain, plain);
    }
}
