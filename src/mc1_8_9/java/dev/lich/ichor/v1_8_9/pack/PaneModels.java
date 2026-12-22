package dev.lich.ichor.v1_8_9.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.minecraft.util.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

/**
 * Vanilla 1.8.9's glass pane models as OptiFine has them, which connected textures need to look right. Vanilla mirrors
 * the glass on some sides of a pane ({@code pane_n}, {@code pane_ne}, {@code pane_ns} and {@code pane_nse} map the
 * texture right to left on the faces that look west or north), and the stained panes use separate south and west models
 * where the plain pane turns its north ones; so a row of panes shows its glass flipped from block to block and a
 * connected tile's frame at the wrong end. Here the default pack's streams of them are rewritten as they're read
 * ({@code DefaultResourcePackMixin}): those faces map left to right over the same part of the block, and the stained
 * panes' block states turn the north models as the plain pane's do. A resource pack's own models and block states are
 * left alone, as OptiFine leaves them.
 */
public final class PaneModels {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final Set<String> MODELS = Set.of("models/block/pane_n.json", "models/block/pane_ne.json", "models/block/pane_ns.json",
            "models/block/pane_nse.json");
    private static final String STATES = "blockstates/";
    private static final String STAINED = "_stained_glass_pane.json";
    /** The plain glass pane's variants: each connection set's model (after the colour's prefix) and turn. */
    private static final String[][] VARIANTS = {
            {"east=false,north=false,south=false,west=false", "nsew", "0"},
            {"east=false,north=true,south=false,west=false", "n", "0"},
            {"east=true,north=false,south=false,west=false", "n", "90"},
            {"east=false,north=false,south=true,west=false", "n", "180"},
            {"east=false,north=false,south=false,west=true", "n", "270"},
            {"east=true,north=true,south=false,west=false", "ne", "0"},
            {"east=true,north=false,south=true,west=false", "ne", "90"},
            {"east=false,north=false,south=true,west=true", "ne", "180"},
            {"east=false,north=true,south=false,west=true", "ne", "270"},
            {"east=false,north=true,south=true,west=false", "ns", "0"},
            {"east=true,north=false,south=false,west=true", "ns", "90"},
            {"east=true,north=true,south=true,west=false", "nse", "0"},
            {"east=true,north=false,south=true,west=true", "nse", "90"},
            {"east=false,north=true,south=true,west=true", "nse", "180"},
            {"east=true,north=true,south=false,west=true", "nse", "270"},
            {"east=true,north=true,south=true,west=true", "nsew", "0"},
    };

    private PaneModels() {
    }

    /** The default pack's stream of {@code location}: rewritten if it's one of the pane files, else {@code in}. */
    public static InputStream stream(ResourceLocation location, InputStream in) {
        if (in == null || !"minecraft".equals(location.getResourceDomain())) {
            return in;
        }
        String path = location.getResourcePath();
        boolean model = MODELS.contains(path);
        boolean states = path.startsWith(STATES) && path.endsWith(STAINED);
        if (!model && !states) {
            return in;
        }
        byte[] bytes;
        try (InputStream source = in) {
            bytes = source.readAllBytes();
        } catch (IOException e) {
            LOG.warn("Ichor: can't read the glass pane file {}: {}", location, e.toString());
            return new ByteArrayInputStream(new byte[0]);
        }
        try {
            JsonObject json = new JsonParser().parse(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            if (model) {
                unmirror(json);
            } else {
                rotate(json);
            }
            return new ByteArrayInputStream(json.toString().getBytes(StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            LOG.warn("Ichor: can't fix the glass pane file {}, keeping the game's: {}", location, e.toString());
            return new ByteArrayInputStream(bytes);
        }
    }

    /** Faces of the {@code #pane} texture mapped right to left map left to right, over the mirror image of their range. */
    private static void unmirror(JsonObject model) {
        if (!model.has("elements")) {
            return;
        }
        for (JsonElement element : model.getAsJsonArray("elements")) {
            JsonObject faces = element.getAsJsonObject().getAsJsonObject("faces");
            if (faces == null) {
                continue;
            }
            for (Map.Entry<String, JsonElement> entry : faces.entrySet()) {
                JsonObject face = entry.getValue().getAsJsonObject();
                if (!face.has("uv") || !face.has("texture") || !"#pane".equals(face.get("texture").getAsString())) {
                    continue;
                }
                JsonArray uv = face.getAsJsonArray("uv");
                float u1 = uv.get(0).getAsFloat();
                float u2 = uv.get(2).getAsFloat();
                if (u1 > u2) {
                    JsonArray fixed = new JsonArray();
                    fixed.add(new JsonPrimitive(16 - u1));
                    fixed.add(uv.get(1));
                    fixed.add(new JsonPrimitive(16 - u2));
                    fixed.add(uv.get(3));
                    face.add("uv", fixed);
                }
            }
        }
    }

    /** A stained pane's block states as the plain pane's: its own models (by the prefix of its north one), turned. */
    private static void rotate(JsonObject states) {
        JsonObject variants = states.getAsJsonObject("variants");
        String north = variants.getAsJsonObject("east=false,north=true,south=false,west=false").get("model").getAsString();
        if (!north.endsWith("_n")) {
            return;
        }
        String prefix = north.substring(0, north.length() - 1);
        JsonObject fixed = new JsonObject();
        for (String[] variant : VARIANTS) {
            JsonObject entry = new JsonObject();
            entry.addProperty("model", prefix + variant[1]);
            int y = Integer.parseInt(variant[2]);
            if (y != 0) {
                entry.addProperty("y", y);
            }
            fixed.add(variant[0], entry);
        }
        states.add("variants", fixed);
    }
}
