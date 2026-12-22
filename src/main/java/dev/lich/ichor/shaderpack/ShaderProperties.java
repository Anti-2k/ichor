package dev.lich.ichor.shaderpack;

import dev.lich.ichor.pack.Expressions;
import dev.lich.ichor.pack.Formats;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A pack's {@code shaders/shaders.properties}: its settings' screens, sliders and profiles, which programs run, and
 * each program's alpha test, blending, scale and buffer flips (OptiFine's shaders.properties). Keys and values
 * that aren't valid are left out, each with a line in {@link #problems}.
 */
public final class ShaderProperties {
    /** A named set of settings' values, and programs it turns off. */
    public record Profile(String name, Map<String, String> values, Set<String> disabledPrograms) {
        /** Whether the settings are as this profile has them. */
        boolean matches(Map<String, ShaderOption> options) {
            for (Map.Entry<String, String> e : values.entrySet()) {
                if (!options.get(e.getKey()).value().equals(e.getValue())) {
                    return false;
                }
            }
            return true;
        }
    }

    /** What's at a place of a settings screen. */
    public sealed interface Entry {
        /** Nothing: a gap. */
        record Empty() implements Entry {
        }

        /** The profile chooser. */
        record ProfileChoice() implements Entry {
        }

        /** A button to another screen. */
        record Link(String screen) implements Entry {
        }

        record Option(ShaderOption option) implements Entry {
        }
    }

    /** A settings screen: {@code ""} is the main one. */
    public record Screen(String name, List<Entry> entries, int columns) {
    }

    /** {@code alphaTest.<program>}: OpenGL's function by name ({@code GREATER}) and reference; null function: off. */
    public record AlphaTest(String function, float reference) {
    }

    /** {@code blend.<program>}: OpenGL's factors by name for colour and alpha; null source: off. */
    public record Blend(String source, String destination, String sourceAlpha, String destinationAlpha) {
    }

    /** {@code scale.<program>}: the part of the screen a pass draws. */
    public record Scale(float scale, float x, float y) {
    }

    /**
     * Iris' {@code image.<name>}: an image programs write, read through {@code sampler} (null for none). Its size is in texels
     * or, {@code relative}, in parts of the window's; {@code cleared} with every frame, or keeping what it has.
     */
    public record CustomImage(String name, String sampler, String format, boolean cleared, boolean relative, float[] size) {
    }

    /** {@code size.buffer.<buffer>}: in texels or, {@code relative}, in parts of the window's size. */
    public record BufferSize(boolean relative, float x, float y) {
        public int width(int window) {
            return Math.max(1, (int) (relative ? x * window : x));
        }

        public int height(int window) {
            return Math.max(1, (int) (relative ? y * window : y));
        }
    }

    /** Iris' {@code bufferObject.<n>}: so many bytes, with {@code relative} for each pixel of that part of the window. */
    public record BufferObject(long size, boolean relative, float x, float y) {
    }

    /** {@code indirect.<program>}: the buffer a compute shader's number of groups is in, and where. */
    public record Indirect(int buffer, long offset) {
    }

    /** Iris' features ({@code iris.features.*}) there are here. */
    private static final Set<String> FEATURES = Set.of("CUSTOM_IMAGES", "COMPUTE_SHADERS", "PER_BUFFER_BLENDING", "SSBO",
            "SEPARATE_HARDWARE_SAMPLERS", "REVERSED_CULLING");
    private static final Set<String> ALPHA_FUNCTIONS = Set.of("NEVER", "LESS", "EQUAL", "LEQUAL", "GREATER", "NOTEQUAL", "GEQUAL", "ALWAYS");
    private static final Set<String> BLEND_FACTORS = Set.of("ZERO", "ONE", "SRC_COLOR", "ONE_MINUS_SRC_COLOR", "DST_COLOR",
            "ONE_MINUS_DST_COLOR", "SRC_ALPHA", "ONE_MINUS_SRC_ALPHA", "DST_ALPHA", "ONE_MINUS_DST_ALPHA", "CONSTANT_COLOR",
            "ONE_MINUS_CONSTANT_COLOR", "CONSTANT_ALPHA", "ONE_MINUS_CONSTANT_ALPHA", "SRC_ALPHA_SATURATE");
    private static final int DEFAULT_COLUMNS = 2;

    /** The file's keys and values as they are, in its order: for what's read where it's used (textures, uniforms). */
    public final Map<String, String> values = new LinkedHashMap<>();
    public final List<Profile> profiles = new ArrayList<>();
    /** The settings shown as sliders. */
    public final Set<String> sliders = new HashSet<>();
    public final Map<String, AlphaTest> alphaTests = new LinkedHashMap<>();
    public final Map<String, Blend> blends = new LinkedHashMap<>();
    public final Map<String, Scale> scales = new LinkedHashMap<>();
    /** Iris' {@code blend.<program>.<buffer>}, by program, then buffer. */
    public final Map<String, Map<Integer, Blend>> bufferBlends = new LinkedHashMap<>();
    public final List<CustomImage> images = new ArrayList<>();
    public final Map<Integer, BufferObject> bufferObjects = new LinkedHashMap<>();
    public final Map<String, Indirect> indirects = new LinkedHashMap<>();
    /** Those of Iris' features the pack asks about that there are: each a macro of its programs'. */
    public final Set<String> features = new LinkedHashSet<>();
    /** {@code size.buffer.<buffer>}: the colour buffers with a size of their own, which only full-screen passes draw into. */
    public final Map<Integer, BufferSize> bufferSizes = new LinkedHashMap<>();
    /** {@code flip.<program>.<buffer>}: whether a pass' output becomes the buffer's contents, by program, then buffer. */
    public final Map<String, Map<Integer, Boolean>> flips = new LinkedHashMap<>();
    /** The keys and values that were left out, and why. */
    public final List<String> problems = new ArrayList<>();
    private final Map<String, Screen> screens = new LinkedHashMap<>();
    private final Map<String, Expressions.BoolExpr> conditions = new LinkedHashMap<>();
    private final Map<String, ShaderOption> options;

    /** Reads the file's text (null: the pack has none) for the settings as they're chosen now. */
    ShaderProperties(String text, Map<String, ShaderOption> options, Environment environment) throws IOException {
        this.options = options;
        if (text == null) {
            return;
        }
        Formats.OrderedProperties file = new Formats.OrderedProperties();
        try {
            file.load(new StringReader(preprocess(text, options, environment)));
        } catch (IllegalArgumentException e) {
            problems.add("shaders.properties: " + e.getMessage());
            return;
        }
        for (String key : file.orderedKeys()) {
            values.put(key, file.getProperty(key).trim());
        }
        for (String key : values.keySet()) {
            if (key.startsWith("profile.")) {
                Profile profile = profile(key.substring("profile.".length()), new HashSet<>());
                if (profile != null) {
                    profiles.add(profile);
                }
            }
        }
        for (String name : words(values.getOrDefault("sliders", ""))) {
            if (options.containsKey(name)) {
                sliders.add(name);
            } else {
                problems.add("sliders: no setting " + name);
            }
        }
        screen("");
        for (Map.Entry<String, String> e : values.entrySet()) {
            program(e.getKey(), e.getValue());
            try {
                storage(e.getKey(), e.getValue(), environment);
            } catch (IllegalArgumentException ex) {
                problems.add(e.getKey() + ": " + e.getValue());
            }
        }
    }

    /** What a map by program has for one: under its path ({@code world0/composite1}), or its name for every dimension. */
    public static <T> T of(Map<String, T> map, String path) {
        T own = map.get(path);
        return own != null ? own : map.get(path.substring(path.lastIndexOf('/') + 1));
    }

    private void storage(String key, String value, Environment environment) {
        List<String> words = new ArrayList<>(words(value));
        if (key.startsWith("size.buffer.")) {
            int buffer = ShaderDirectives.colorBuffer(key.substring("size.buffer.".length()));
            if (buffer < 0 || words.size() != 2) {
                throw new IllegalArgumentException(value);
            }
            // Texels are whole numbers; "1.0" is all of the window.
            bufferSizes.put(buffer, new BufferSize(value.indexOf('.') >= 0, Float.parseFloat(words.get(0)), Float.parseFloat(words.get(1))));
        } else if (key.startsWith("iris.features.")) {
            for (String feature : words) {
                if (FEATURES.contains(feature) && environment.storage()) {
                    features.add(feature);
                } else if (key.endsWith("required")) {
                    problems.add(key + ": " + feature);
                }
            }
        } else if (!environment.storage()) {
            return;
        } else if (key.startsWith("image.")) {
            // Sizes may be settings.
            words.replaceAll(w -> options.containsKey(w) ? options.get(w).value() : w);
            if (words.size() < 7 || words.size() > 9) {
                throw new IllegalArgumentException(value);
            }
            float[] size = new float[words.size() - 6];
            for (int i = 0; i < size.length; i++) {
                size[i] = Float.parseFloat(words.get(6 + i));
            }
            images.add(new CustomImage(key.substring("image.".length()), words.get(0).equals("none") ? null : words.get(0),
                    words.get(2).toUpperCase(Locale.ROOT), words.get(4).equals("true"), words.get(5).equals("true"), size));
        } else if (key.startsWith("bufferObject.")) {
            boolean relative = words.size() == 4 && words.get(1).equals("true");
            bufferObjects.put(Integer.parseInt(key.substring("bufferObject.".length())), new BufferObject(Long.parseLong(words.getFirst()), relative,
                    relative ? Float.parseFloat(words.get(2)) : 0, relative ? Float.parseFloat(words.get(3)) : 0));
        } else if (key.startsWith("indirect.") && words.size() == 2) {
            indirects.put(key.substring("indirect.".length()), new Indirect(Integer.parseInt(words.get(0)), Long.parseLong(words.get(1))));
        }
    }

    /** The file with its preprocessor lines followed; the pack's settings that are on are macros in it too. */
    static String preprocess(String text, Map<String, ShaderOption> options, Environment environment) {
        Preprocessor preprocessor = new Preprocessor();
        environment.macros().forEach(preprocessor::define);
        for (ShaderOption option : options.values()) {
            if (option.defined()) {
                preprocessor.define(option.name, option.isSwitch() ? "" : option.value());
            }
        }
        StringBuilder out = new StringBuilder();
        for (String line : text.split("\\R", -1)) {
            // A '#' and a space start one of the file's comments, which may well go on with "if".
            boolean comment = line.matches("\\s*#\\s.*");
            if (!comment && preprocessor.line(line)) {
                out.append(line).append('\n');
            }
        }
        return out.toString();
    }

    private static List<String> words(String value) {
        String trimmed = value.trim();
        return trimmed.isEmpty() ? List.of() : List.of(trimmed.split("\\s+"));
    }

    private Profile profile(String name, Set<String> parsing) {
        String value = values.get("profile." + name);
        if (value == null || !parsing.add(name)) {
            problems.add("profile." + name + (value == null ? ": no such profile" : ": includes itself"));
            return null;
        }
        Map<String, String> chosen = new LinkedHashMap<>();
        Set<String> disabled = new LinkedHashSet<>();
        for (String word : words(value)) {
            if (word.startsWith("profile.")) {
                Profile parent = profile(word.substring("profile.".length()), parsing);
                if (parent != null) {
                    chosen.putAll(parent.values);
                    disabled.addAll(parent.disabledPrograms);
                }
                continue;
            }
            int separator = word.indexOf('=') >= 0 ? word.indexOf('=') : word.indexOf(':');
            boolean on = !word.startsWith("!");
            String key = separator >= 0 ? word.substring(0, separator) : on ? word : word.substring(1);
            if (key.startsWith("program.")) {
                String program = key.substring("program.".length());
                if (on) {
                    disabled.remove(program);
                } else {
                    disabled.add(program);
                }
                continue;
            }
            String wanted = separator >= 0 ? word.substring(separator + 1) : String.valueOf(on);
            ShaderOption option = options.get(key);
            if (option == null || !option.values.contains(wanted)) {
                problems.add("profile." + name + ": " + word);
                continue;
            }
            option.visible = true;
            chosen.put(key, wanted);
        }
        parsing.remove(name);
        return new Profile(name, Collections.unmodifiableMap(chosen), Collections.unmodifiableSet(disabled));
    }

    /** Reads a screen and those it links to; false if the pack doesn't have it. */
    private boolean screen(String name) {
        if (screens.containsKey(name)) {
            return true;
        }
        String key = name.isEmpty() ? "screen" : "screen." + name;
        String value = values.get(key);
        if (value == null) {
            return false;
        }
        List<Entry> entries = new ArrayList<>();
        // Known before its links are read: two screens may link to each other.
        screens.put(name, new Screen(name, entries, Math.max(1, Formats.parseInt(values.get(key + ".columns"), DEFAULT_COLUMNS))));
        for (String word : words(value)) {
            if (word.equals("<empty>")) {
                entries.add(new Entry.Empty());
            } else if (word.equals("<profile>")) {
                if (!profiles.isEmpty()) {
                    entries.add(new Entry.ProfileChoice());
                }
            } else if (word.equals("*")) {
                entries.add(null);
            } else if (word.startsWith("[") && word.endsWith("]")) {
                String link = word.substring(1, word.length() - 1);
                if (screen(link)) {
                    entries.add(new Entry.Link(link));
                } else {
                    problems.add(key + ": no screen " + link);
                }
            } else {
                ShaderOption option = options.get(word);
                if (option == null) {
                    problems.add(key + ": no setting " + word);
                    entries.add(new Entry.Empty());
                } else {
                    option.visible = true;
                    entries.add(new Entry.Option(option));
                }
            }
        }
        return true;
    }

    /** A settings screen ("" for the main one), its {@code *} replaced by the settings no screen has, or null. */
    public Screen screen(String name, boolean main) {
        Screen screen = screens.get(name);
        if (screen == null && !main) {
            return null;
        }
        List<Entry> entries = new ArrayList<>();
        if (screen == null) {
            // The pack has no screens of its own: every setting on one.
            if (!profiles.isEmpty()) {
                entries.add(new Entry.ProfileChoice());
            }
            rest(entries);
            return new Screen(name, entries, DEFAULT_COLUMNS);
        }
        for (Entry entry : screen.entries) {
            if (entry == null) {
                rest(entries);
            } else {
                entries.add(entry);
            }
        }
        return new Screen(name, entries, screen.columns);
    }

    private void rest(List<Entry> entries) {
        Set<ShaderOption> shown = new HashSet<>();
        for (Screen screen : screens.values()) {
            for (Entry entry : screen.entries) {
                if (entry instanceof Entry.Option o) {
                    shown.add(o.option);
                }
            }
        }
        for (ShaderOption option : options.values()) {
            if (option.visible && !shown.contains(option)) {
                entries.add(new Entry.Option(option));
            }
        }
    }

    /** The profile the settings match now, or null (the player's own choice of settings). */
    public Profile profile() {
        for (Profile profile : profiles) {
            if (profile.matches(options)) {
                return profile;
            }
        }
        return null;
    }

    private void program(String key, String value) {
        String[] parts = key.split("\\.");
        if (parts.length < 2) {
            return;
        }
        String program = parts[1];
        boolean known = ProgramId.of(program.substring(program.lastIndexOf('/') + 1)) != null;
        List<String> words = words(value);
        boolean off = words.size() == 1 && (words.getFirst().equals("off") || words.getFirst().equals("false"));
        boolean valid = true;
        switch (parts[0]) {
            case "program" -> {
                if (parts.length == 3 && parts[2].equals("enabled")) {
                    condition(program, value);
                }
            }
            case "alphaTest" -> {
                if (off) {
                    alphaTests.put(program, new AlphaTest(null, 0));
                } else if (words.size() == 2 && ALPHA_FUNCTIONS.contains(words.get(0)) && Formats.parseFloat(words.get(1), -1) >= 0) {
                    alphaTests.put(program, new AlphaTest(words.get(0), Formats.parseFloat(words.get(1), -1)));
                } else {
                    valid = false;
                }
            }
            case "blend" -> {
                int buffer = parts.length == 3 ? ShaderDirectives.colorBuffer(parts[2]) : -1;
                Blend blend = null;
                if (off) {
                    blend = new Blend(null, null, null, null);
                } else if ((words.size() == 2 || words.size() == 4) && BLEND_FACTORS.containsAll(words)) {
                    blend = new Blend(words.get(0), words.get(1), words.get(words.size() - 2), words.getLast());
                }
                valid = blend != null && (parts.length == 2 || buffer >= 0);
                if (valid && parts.length == 2) {
                    blends.put(program, blend);
                } else if (valid) {
                    bufferBlends.computeIfAbsent(program, p -> new LinkedHashMap<>()).put(buffer, blend);
                }
            }
            case "scale" -> {
                float[] n = new float[3];
                valid = words.size() == 1 || words.size() == 3;
                for (int i = 0; valid && i < words.size(); i++) {
                    n[i] = Formats.parseFloat(words.get(i), -1);
                    valid = n[i] >= 0 && n[i] <= 1;
                }
                if (valid) {
                    scales.put(program, new Scale(n[0], n[1], n[2]));
                }
            }
            case "flip" -> {
                int buffer = parts.length == 3 ? ShaderDirectives.colorBuffer(parts[2]) : -1;
                valid = buffer >= 0 && (value.equals("true") || value.equals("false"));
                if (valid) {
                    flips.computeIfAbsent(program, p -> new LinkedHashMap<>()).put(buffer, value.equals("true"));
                }
            }
            default -> {
                return;
            }
        }
        if (!valid) {
            problems.add(key + ": " + value);
        } else if (!known) {
            problems.add(key + ": no program " + program);
        }
    }

    private void condition(String program, String value) {
        try {
            conditions.put(program, Expressions.parseBool(value, name -> {
                ShaderOption option = options.get(name);
                return option == null || !option.isSwitch() ? null : (Expressions.BoolExpr) () -> option.value().equals("true");
            }));
        } catch (Expressions.ParseException e) {
            problems.add("program." + program + ".enabled: " + e.getMessage());
        }
    }

    /** Whether a program runs ({@code composite1}, {@code world-1/composite1}), by its condition and the profile. */
    boolean enabled(String program) {
        Expressions.BoolExpr condition = conditions.get(program);
        if (condition != null && !condition.test()) {
            return false;
        }
        Profile profile = profile();
        return profile == null || !profile.disabledPrograms.contains(program);
    }

    /** A switch of the pack's ({@code sun}, {@code oldLighting}, {@code rain.depth}), or null where it leaves it to the game. */
    public Boolean flag(String key) {
        String value = values.get(key);
        return value == null ? null : value.equals("true") ? Boolean.TRUE : value.equals("false") ? Boolean.FALSE : null;
    }
}
