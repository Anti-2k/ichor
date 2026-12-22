package dev.lich.ichor.shaderpack;

import dev.lich.ichor.pack.Expressions;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The uniforms a pack makes itself in {@code shaders.properties}: {@code uniform.<type>.<name>=<expression>}, and
 * {@code variable.<type>.<name>}, which only later expressions see. An expression reads OptiFine's uniforms by name
 * ({@code cameraPosition.y}, {@code gbufferProjection.1.1}) and what the world says ({@code biome}, {@code is_sneaking}).
 * They are worked out once a frame, in the file's order; one that can't be understood is left out, and its uniform
 * stays 0.
 */
final class CustomUniforms {
    private static final Logger LOG = LogManager.getLogger("Ichor");

    private static final List<String> COMPONENTS = List.of("x", "y", "z", "w");
    private static final List<String> COLORS = List.of("r", "g", "b", "a");

    /** A uniform or variable: its value's parts, worked out into {@code value}. */
    private record Custom(String name, boolean uniform, boolean integer, Expressions.Expr[] parts, float[] value) {
    }

    private final List<Custom> all = new ArrayList<>();
    private final Map<String, Custom> byName = new HashMap<>();
    private final PackUniforms uniforms;
    private final WorldState world;

    CustomUniforms(ShaderProperties properties, PackUniforms uniforms, WorldState world) {
        this.uniforms = uniforms;
        this.world = world;
        properties.values.forEach((key, value) -> {
            String[] parts = key.split("\\.");
            boolean uniform = parts[0].equals("uniform");
            if (parts.length == 3 && (uniform || parts[0].equals("variable"))) {
                try {
                    Custom custom = parse(parts[1], parts[2], uniform, value);
                    all.add(custom);
                    byName.put(custom.name, custom);
                } catch (Expressions.ParseException | IllegalArgumentException e) {
                    LOG.warn("Ichor: the shader pack's {} isn't understood, so it stays 0: {}", key, e.getMessage());
                }
            }
        });
    }

    private Custom parse(String type, String name, boolean uniform, String text) throws Expressions.ParseException {
        Expressions.Expr[] parts = switch (type) {
            case "bool" -> new Expressions.Expr[]{Expressions.parseBool(text, this::resolve)};
            case "int", "float" -> new Expressions.Expr[]{Expressions.parseFloat(text, this::resolve)};
            case "vec2" -> vector(text, 2);
            case "vec3" -> vector(text, 3);
            case "vec4" -> vector(text, 4);
            default -> throw new IllegalArgumentException("no type " + type);
        };
        return new Custom(name, uniform, type.equals("int"), parts, new float[parts.length]);
    }

    /** {@code vec3(a, b, c)}, or the name of another vector. */
    private Expressions.Expr[] vector(String text, int size) throws Expressions.ParseException {
        String t = text.trim();
        List<String> parts = new ArrayList<>();
        if (t.matches("vec" + size + "\\s*\\(.*\\)")) {
            int level = 0;
            int start = t.indexOf('(') + 1;
            for (int i = start; i < t.length(); i++) {
                char c = t.charAt(i);
                if (c == '(') {
                    level++;
                } else if (c == ')' && level-- == 0 || c == ',' && level == 0) {
                    parts.add(t.substring(start, i));
                    start = i + 1;
                }
            }
        } else if (t.matches("\\w+")) {
            for (String component : COMPONENTS.subList(0, size)) {
                parts.add(t + "." + component);
            }
        }
        if (parts.size() != size) {
            throw new IllegalArgumentException("not a vec" + size + ": " + text);
        }
        Expressions.Expr[] parsed = new Expressions.Expr[size];
        for (int i = 0; i < size; i++) {
            parsed[i] = Expressions.parseFloat(parts.get(i), this::resolve);
        }
        return parsed;
    }

    private Expressions.Expr resolve(String name) {
        Custom custom = byName.get(name);
        if (custom != null && custom.value.length == 1) {
            float[] value = custom.value;
            return custom.parts[0].bool() ? (Expressions.BoolExpr) () -> value[0] != 0 : (Expressions.FloatExpr) () -> value[0];
        }
        int flag = WorldState.FLAGS.indexOf(name);
        if (flag >= 0) {
            return (Expressions.BoolExpr) () -> world.flags[flag];
        }
        switch (name) {
            case "biome" -> {
                return (Expressions.FloatExpr) () -> world.biome;
            }
            case "temperature" -> {
                return (Expressions.FloatExpr) () -> world.temperature;
            }
            case "rainfall" -> {
                return (Expressions.FloatExpr) () -> world.rainfall;
            }
            case "biome_precipitation" -> {
                return (Expressions.FloatExpr) () -> world.precipitation;
            }
            default -> {
            }
        }
        if (name.startsWith("BIOME_")) {
            // A biome of a later version is none the player can be in.
            float id = world.biomes.getOrDefault(name.substring("BIOME_".length()), -1);
            return (Expressions.FloatExpr) () -> id;
        }
        String[] parts = name.split("\\.");
        if (parts.length == 2 && byName.get(parts[0]) != null) {
            float[] value = byName.get(parts[0]).value;
            int i = component(parts[1]);
            return i >= 0 && i < value.length ? (Expressions.FloatExpr) () -> value[i] : null;
        }
        float[] known = uniforms.value(parts[0]);
        if (known == null) {
            return null;
        }
        int i;
        if (known.length == 16 && parts.length == 3) {
            i = digit(parts[1]) * 4 + digit(parts[2]);
        } else if (known.length > 1 && known.length < 16 && parts.length == 2) {
            i = component(parts[1]);
        } else {
            i = known.length == 1 && parts.length == 1 ? 0 : -1;
        }
        return i >= 0 && i < known.length ? (Expressions.FloatExpr) () -> uniforms.value(parts[0])[i] : null;
    }

    private static int component(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return Math.max(COMPONENTS.indexOf(n), COLORS.indexOf(n));
    }

    private static int digit(String text) {
        return text.length() == 1 && text.charAt(0) >= '0' && text.charAt(0) <= '3' ? text.charAt(0) - '0' : -16;
    }

    /** Works them all out for this frame. */
    void update() {
        for (Custom c : all) {
            for (int i = 0; i < c.parts.length; i++) {
                Expressions.Expr e = c.parts[i];
                float value = e.bool() ? e.test() ? 1 : 0 : e.eval();
                c.value[i] = c.integer ? (int) value : value;
            }
            if (c.uniform) {
                uniforms.set(c.name, c.value);
            }
        }
    }
}
