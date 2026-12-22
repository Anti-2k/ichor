package dev.lich.ichor.shaderpack;

import dev.lich.ichor.pack.Formats;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A shader pack in OptiFine's format, read but not compiled: its settings, properties, language files, and for each
 * dimension its programs' sources with includes, settings and macros in place ({@link #world}). Names no game class and
 * needs no GPU.
 */
public final class ShaderPack implements AutoCloseable {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final Pattern VERSION = Pattern.compile("^\\s*#\\s*version\\s.*");
    private static final Pattern INCLUDE = Pattern.compile("^\\s*#\\s*include\\s+\"([^\"]+)\".*");
    private static final String PROPERTIES = "shaders/shaders.properties";
    /** The dimensions a pack can have a folder of programs for. */
    private static final int MAX_DIMENSION = 128;

    private final ShaderFiles files;
    private final Environment environment;
    /** Files as lines, by path: a pack's programs include the same ones over and over. */
    private final Map<String, List<String>> lines = new HashMap<>();
    private final Map<String, ShaderOption> options = new TreeMap<>(String.CASE_INSENSITIVE_ORDER.thenComparing(String::compareTo));
    private final Set<Integer> dimensions = new HashSet<>();
    private final Map<String, Map<String, String>> languages = new HashMap<>();
    private ShaderProperties properties;

    /** What a pack is in one dimension. */
    public static final class World {
        /** The programs the pack has there and that are on, by id; {@link #program} finds the one that stands in for another. */
        public final Map<ProgramId, PackProgram> programs = new LinkedHashMap<>();
        public final ShaderDirectives directives = new ShaderDirectives();

        /** The program that draws what {@code id} would, or null for none. */
        public PackProgram program(ProgramId id) {
            for (ProgramId i = id; i != null; i = i.fallback()) {
                PackProgram program = programs.get(i);
                if (program != null) {
                    return program;
                }
            }
            return null;
        }
    }

    /** Reads a pack; {@code chosen} are the player's settings ({@link #loadSettings}), by name. */
    public ShaderPack(ShaderFiles files, Environment environment, Map<String, String> chosen) throws IOException {
        this.files = files;
        this.environment = environment;
        for (int d = -MAX_DIMENSION; d <= MAX_DIMENSION; d++) {
            if (files.hasFolder("shaders/world" + d)) {
                dimensions.add(d);
            }
        }
        findOptions();
        chosen.forEach((name, value) -> {
            ShaderOption option = options.get(name);
            if (option != null && !option.set(value)) {
                LOG.warn("Ichor: shader pack {}: {} can't be {}", files.name, name, value);
            }
        });
        update();
        for (String problem : properties.problems) {
            LOG.debug("Ichor: shader pack {}: not used: {}", files.name, problem);
        }
    }

    /** Reads the properties again after settings were changed, as they may depend on them. */
    public void update() throws IOException {
        properties = new ShaderProperties(files.text(PROPERTIES), options, environment);
    }

    public String name() {
        return files.name;
    }

    public ShaderProperties properties() {
        return properties;
    }

    /** The pack's settings by name, in alphabetical order. */
    public Map<String, ShaderOption> options() {
        return Collections.unmodifiableMap(options);
    }

    /** A file of the pack (a texture), or null; {@code path} is within its {@code shaders} folder. */
    public byte[] file(String path) throws IOException {
        return files.read("shaders/" + path);
    }

    /** The pack's numbers for blocks, items or entities ({@code kind}: block, item, entity), in its file's order. */
    public List<IdMap.Entry> ids(String kind) {
        try {
            String text = files.text("shaders/" + kind + ".properties");
            return text == null ? List.of() : IdMap.read(ShaderProperties.preprocess(text, options, environment), kind);
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn("Ichor: shader pack {}: can't read its {}.properties: {}", files.name, kind, e.toString());
            return List.of();
        }
    }

    // ---- Settings.

    private void findOptions() throws IOException {
        Deque<String> queue = new ArrayDeque<>();
        List<String> folders = new ArrayList<>();
        folders.add("shaders/");
        dimensions.stream().sorted().forEach(d -> folders.add("shaders/world" + d + "/"));
        for (String folder : folders) {
            for (ProgramId id : ProgramId.all()) {
                queue.add(folder + id.name() + ".vsh");
                queue.add(folder + id.name() + ".fsh");
                for (String compute = folder + id.name() + ".csh"; lines(compute) != null; compute = nextCompute(compute)) {
                    queue.add(compute);
                }
            }
        }
        Set<String> seen = new HashSet<>();
        Set<String> used = new HashSet<>();
        while (!queue.isEmpty()) {
            String path = queue.poll();
            List<String> file = seen.add(path) ? lines(path) : null;
            if (file == null) {
                continue;
            }
            for (String line : file) {
                Matcher include = line.contains("include") ? INCLUDE.matcher(line) : null;
                if (include != null && include.matches()) {
                    String included = resolve(path, include.group(1));
                    if (included != null) {
                        queue.add(included);
                    }
                    continue;
                }
                ShaderOption.collectUses(line, used);
                ShaderOption option = ShaderOption.parse(line);
                // MC_ names are the mod's own macros.
                if (option == null || option.name.startsWith("MC_")) {
                    continue;
                }
                ShaderOption known = options.putIfAbsent(option.name, option);
                if (known != null) {
                    if (!known.defaultValue.equals(option.defaultValue)) {
                        known.enabled = false;
                    }
                    if (known.description.isEmpty()) {
                        known.description = option.description;
                    }
                }
            }
        }
        // A switch nothing asks for isn't a setting.
        options.values().removeIf(o -> o.kind == ShaderOption.Kind.DEFINE_SWITCH && !used.contains(o.name));
    }

    /**
     * What the programs get for a block or item the pack's files don't name: the game's own number, as in OptiFine. A pack
     * that writes images is written for Iris, which gives -1: it takes any number for one of its own, a lamp's say.
     */
    public int unnamed(int gameId) {
        return properties().images.isEmpty() ? gameId : -1;
    }

    /** The player's settings for a pack, as OptiFine keeps them: {@code shaderpacks/<pack>.txt}. */
    public static Map<String, String> loadSettings(Path directory, String pack) {
        Map<String, String> chosen = new HashMap<>();
        Path file = directory.resolve(pack + ".txt");
        if (Files.isRegularFile(file)) {
            Properties saved = new Properties();
            try (Reader in = Files.newBufferedReader(file)) {
                saved.load(in);
                saved.stringPropertyNames().forEach(name -> chosen.put(name, saved.getProperty(name)));
            } catch (IOException | IllegalArgumentException e) {
                LOG.warn("Ichor: can't read the shader pack's settings in {}: {}", file, e.toString());
            }
        }
        return chosen;
    }

    /** Writes the settings that aren't at their defaults to {@link #loadSettings}' file, or deletes it if all are. */
    public void saveSettings(Path directory) throws IOException {
        Properties changed = new Properties();
        for (ShaderOption option : options.values()) {
            if (option.changed() && option.enabled) {
                changed.setProperty(option.name, option.value());
            }
        }
        Path file = directory.resolve(files.name + ".txt");
        if (changed.isEmpty()) {
            Files.deleteIfExists(file);
            return;
        }
        try (Writer out = Files.newBufferedWriter(file)) {
            changed.store(out, null);
        }
    }

    /** Sets the settings a profile has; the others stay as they are. */
    public void apply(ShaderProperties.Profile profile) {
        profile.values().forEach((name, value) -> options.get(name).set(value));
    }

    /**
     * A text of the pack's language files ({@code option.NAME}, {@code value.NAME.VALUE}, {@code screen.NAME}, ...), in
     * the game's language ({@code en_US}) or else English, or {@code fallback}.
     */
    public String translate(String language, String key, String fallback) {
        String text = language(language).get(key);
        if (text == null) {
            text = language("en_US").get(key);
        }
        return text == null ? fallback : text;
    }

    private Map<String, String> language(String code) {
        return languages.computeIfAbsent(code, c -> {
            Map<String, String> texts = new HashMap<>();
            try {
                String text = files.text("shaders/lang/" + c + ".lang");
                if (text == null) {
                    // Newer packs' names, as newer versions of the game have them.
                    text = files.text("shaders/lang/" + c.toLowerCase(java.util.Locale.ROOT) + ".lang");
                }
                if (text != null) {
                    for (String line : text.split("\\R")) {
                        int equals = line.indexOf('=');
                        if (equals > 0 && !line.startsWith("#")) {
                            texts.put(line.substring(0, equals).trim(), line.substring(equals + 1).trim());
                        }
                    }
                }
            } catch (IOException e) {
                LOG.warn("Ichor: shader pack {}: can't read its language file {}: {}", files.name, c, e.toString());
            }
            return texts;
        });
    }

    // ---- Programs.

    /** The pack's programs in a dimension, with the settings as they are now; its own folder of programs, if it has one. */
    public World world(int dimension) throws IOException {
        World world = new World();
        String folder = dimensions.contains(dimension) ? "world" + dimension + "/" : "";
        for (ProgramId id : ProgramId.all()) {
            String path = folder + id.name();
            if (!properties.enabled(path)) {
                continue;
            }
            List<String> vertexFiles = new ArrayList<>();
            List<String> fragmentFiles = new ArrayList<>();
            String vertex = source("shaders/" + path + ".vsh", vertexFiles);
            String fragment = source("shaders/" + path + ".fsh", fragmentFiles);
            List<PackProgram.Compute> computes = new ArrayList<>();
            for (String file = "shaders/" + path + ".csh"; lines(file) != null; file = nextCompute(file)) {
                List<String> computeFiles = new ArrayList<>();
                computes.add(new PackProgram.Compute(file.substring("shaders/".length(), file.length() - ".csh".length()), source(file, computeFiles), computeFiles));
            }
            if (vertex == null && fragment == null && computes.isEmpty()) {
                continue;
            }
            PackProgram program = new PackProgram(id, path, vertex, vertexFiles, fragment, fragmentFiles, List.copyOf(computes));
            world.programs.put(id, program);
            if (fragment != null) {
                directives(world, fragment, program);
            }
            for (PackProgram.Compute compute : computes) {
                directives(world, compute.source(), program);
            }
        }
        if (world.directives.shadowDepthTextures == 0 && !properties.images.isEmpty() && world.program(ProgramId.SHADOW) != null) {
            // Nothing reads the map, but drawing it is how packs note the blocks around the camera in an image.
            world.directives.shadowDepthTextures = 1;
        }
        return world;
    }

    private static void directives(World world, String source, PackProgram program) {
        Preprocessor preprocessor = new Preprocessor();
        for (String line : (Iterable<String>) source.lines()::iterator) {
            if (preprocessor.line(line)) {
                world.directives.line(line, program);
            }
        }
    }

    /** The compute shader after one: {@code final_a.csh} after {@code final.csh}, then {@code final_b.csh}, ... */
    private static String nextCompute(String path) {
        String name = path.substring(0, path.length() - ".csh".length());
        boolean first = name.length() < 2 || name.charAt(name.length() - 2) != '_';
        return first ? name + "_a.csh" : name.substring(0, name.length() - 1) + (char) (name.charAt(name.length() - 1) + 1) + ".csh";
    }

    private List<String> lines(String path) throws IOException {
        if (!lines.containsKey(path)) {
            String text = files.text(path);
            lines.put(path, text == null ? null : List.of(text.split("\\R", -1)));
        }
        return lines.get(path);
    }

    /** The path an include means: from the shaders folder with a leading '/', else beside the file it's in. */
    private static String resolve(String from, String include) {
        return ShaderFiles.normalize(include.startsWith("/") ? "shaders" + include : from.substring(0, from.lastIndexOf('/') + 1) + include);
    }

    private String source(String path, List<String> sourceFiles) throws IOException {
        List<String> file = lines(path);
        if (file == null) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        Deque<String> including = new ArrayDeque<>();
        append(path, file, out, sourceFiles, including);
        StringBuilder macros = new StringBuilder();
        environment.macros().forEach((name, value) -> macros.append("#define ").append(name).append(' ').append(value).append('\n'));
        for (String feature : properties.features) {
            macros.append("#define IRIS_FEATURE_").append(feature).append('\n');
        }
        // The macros go right after #version, which has to stay the first statement.
        Matcher version = Pattern.compile("^[ \\t]*#[ \\t]*version[^\\n]*\\n", Pattern.MULTILINE).matcher(out);
        int at = version.find() ? version.end() : 0;
        long line = 1 + out.substring(0, at).chars().filter(c -> c == '\n').count();
        // A #version inside an include has #line lines of its own around it.
        macros.append("#line ").append(line).append(" 0\n");
        out.insert(at, macros);
        return Preprocessor.pasted(out.toString());
    }

    /** Appends a file with its includes in place and the changed settings' lines replaced, keeping track of line numbers. */
    private void append(String path, List<String> file, StringBuilder out, List<String> sourceFiles, Deque<String> including) throws IOException {
        if (!sourceFiles.contains(path)) {
            sourceFiles.add(path);
        }
        int number = sourceFiles.indexOf(path);
        including.push(path);
        for (int i = 0; i < file.size(); i++) {
            String line = file.get(i);
            Matcher include = line.contains("include") ? INCLUDE.matcher(line) : null;
            if (include == null || !include.matches()) {
                out.append(option(line)).append('\n');
                continue;
            }
            String included = resolve(path, include.group(1));
            List<String> content = included == null || including.contains(included) ? null : lines(included);
            if (content == null) {
                // Only wrong if the line is in effect, which the compiler finds out.
                out.append("#error ").append(included != null && including.contains(included) ? "File includes itself: " : "File not found: ")
                        .append(include.group(1)).append('\n');
                continue;
            }
            if (!VERSION.matcher(content.getFirst()).matches()) {
                out.append("#line 1 ").append(sourceFiles.contains(included) ? sourceFiles.indexOf(included) : sourceFiles.size()).append('\n');
            }
            append(included, content, out, sourceFiles, including);
            out.append("#line ").append(i + 2).append(' ').append(number).append('\n');
        }
        including.pop();
    }

    /** A line, or the one that sets the chosen value if it declares a setting that was changed. */
    private String option(String line) {
        ShaderOption declared = ShaderOption.parse(line);
        if (declared == null) {
            return line;
        }
        ShaderOption option = options.get(declared.name);
        return option != null && option.kind == declared.kind && option.enabled && option.changed() ? option.line() : line;
    }

    @Override
    public void close() throws IOException {
        files.close();
    }
}
