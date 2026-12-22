package dev.lich.ichor.pack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.StringTokenizer;

/**
 * Natural Textures as OptiFine has them: a block face's texture turned and mirrored by its position, so large areas of
 * one block don't show a repeating pattern. Which textures and how ({@code 4} quarter turns, {@code 2} half turns,
 * {@code F} mirrored) come from {@code optifine/natural.properties} or a built-in list. The version keys them by sprite
 * and applies {@link #variant}.
 */
public final class NaturalTextures {
    private static final Logger LOG = LogManager.getLogger("Ichor");

    /** How a texture may change: 0 or 1 no turns, 2 half turns, 4 quarter turns; and whether it may be mirrored. */
    public record Natural(int rotation, boolean flip) {
    }

    /** 1.7.10's list when no pack has natural.properties (only textures no pack replaces). */
    public static final String DEFAULTS_1_7_10 = """
            grass_top 4F, stone 2F, dirt 4F, grass_side F, grass_side_overlay F, stone_slab_top F, bedrock 2F, sand 4F,
            gravel 2, log_oak 2F, log_oak_top 4F, gold_ore 2F, iron_ore 2F, coal_ore 2F, diamond_ore 2F, redstone_ore 2F,
            lapis_ore 2F, obsidian 4F, leaves_oak 2F, leaves_oak_opaque 2F, leaves_jungle 2, leaves_jungle_opaque 2,
            snow 4F, grass_side_snowed F, cactus_side 2F, clay 4F, mycelium_side F, mycelium_top 4F, farmland_wet 2F,
            farmland_dry 2F, netherrack 4F, soul_sand 4F, glowstone 4, log_spruce 2F, log_birch F, leaves_spruce 2F,
            leaves_spruce_opaque 2F, log_jungle 2F, end_stone 4, sandstone_top 4, sandstone_bottom 4F, redstone_lamp_on 4F""";

    /** 1.8.9's list, used as long as no listed texture is a pack's. */
    public static final String DEFAULTS_1_8_9 = """
            grass_side F, grass_side_overlay F, grass_side_snowed F, mycelium_side F, mycelium_top 4F, snow 4F,
            coarse_dirt 4F, dirt_podzol_top 4F, farmland_wet 2F, farmland_dry 2F, stone_granite 2F, stone_diorite 2F,
            stone_andesite 2F, sandstone_top 4, sandstone_bottom 4F, stone_slab_top F, end_stone 4, gravel 2, clay 4F,
            log_oak 2F, log_spruce 2F, log_jungle 2F, log_acacia 2F, log_big_oak 2F, log_birch F, log_oak_top 4F,
            log_spruce_top 4F, log_birch_top 4F, log_jungle_top 4F, log_acacia_top 4F, log_big_oak_top 4F,
            leaves_oak 2F, leaves_spruce 2F, leaves_birch 2F, leaves_big_oak 2F, leaves_acacia 2F, leaves_jungle 2,
            gold_ore 2F, iron_ore 2F, coal_ore 2F, diamond_ore 2F, redstone_ore 2F, lapis_ore 2F, netherrack 4F,
            quartz_ore 2, soul_sand 4F, glowstone 4, redstone_lamp_on 4F, redstone_lamp_off 4F, prismarine_rough 4F,
            obsidian 4F, cactus_side 2F""";

    private NaturalTextures() {
    }

    /** A built-in list as texture name to how. */
    public static Map<String, Natural> defaults(String list) {
        Map<String, Natural> map = new LinkedHashMap<>();
        for (String entry : list.split(",")) {
            String[] parts = entry.trim().split(" ");
            map.put(parts[0], type(parts[1]));
        }
        return map;
    }

    /** A type: 4, 2, F, 4F or 2F, else null. */
    public static Natural type(String type) {
        return switch (type) {
            case "4" -> new Natural(4, false);
            case "2" -> new Natural(2, false);
            case "F" -> new Natural(0, true);
            case "4F" -> new Natural(4, true);
            case "2F" -> new Natural(2, true);
            default -> null;
        };
    }

    /** natural.properties: lines of {@code name = type}, later lines winning. */
    public static Map<String, Natural> parse(String text) {
        Map<String, Natural> map = new LinkedHashMap<>();
        StringTokenizer lines = new StringTokenizer(text, "\n\r");
        while (lines.hasMoreTokens()) {
            String line = lines.nextToken().trim();
            if (line.startsWith("#")) {
                continue;
            }
            StringTokenizer parts = new StringTokenizer(line, "=");
            if (parts.countTokens() != 2) {
                LOG.warn("Ichor: natural.properties: bad line {}", line);
                continue;
            }
            String name = parts.nextToken().trim();
            String value = parts.nextToken().trim();
            Natural natural = type(value);
            if (natural == null) {
                LOG.warn("Ichor: natural.properties: bad type {}", line);
                continue;
            }
            map.put(name, natural);
        }
        return map;
    }

    /**
     * The variant of a face at a block: the turn (0 to 3) in the low two bits, bit 2 mirrored. 1.7.10 gets the game's
     * {@code uvRotate} value (1 and 2 the quarter turns, 3 the half turn); 1.8.9 the quad's corner shift (2 the half
     * turn).
     */
    public static int variant(Natural natural, int x, int y, int z, int side, boolean rules189) {
        int rand = Formats.random(x, y, z, side);
        int rotate = natural.rotation() > 1 ? rand & 3 : 0;
        if (natural.rotation() == 2) {
            rotate = rules189 ? rotate / 2 * 2 : rotate / 2 * 3;
        }
        boolean flip = natural.flip() && (rand & 4) != 0;
        return rotate | (flip ? 4 : 0);
    }
}
