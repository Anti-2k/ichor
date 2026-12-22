package dev.lich.ichor.gl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Translates a program's GLSL as OpenGL 2 compiles it (GLSL 1.10 to 1.50 with the compatibility profile:
 * {@code gl_Vertex}, {@code gl_ModelViewMatrix}, {@code gl_FragData}, {@code texture2D}, {@code varying}, ...) into
 * GLSL 4.50 for Vulkan, which has none of those. Shaderc compiles the result with Vulkan's relaxed rules, so a
 * program's loose uniforms stay where they are declared (inside the pack's {@code #ifdef}s too) and are gathered into a
 * uniform block whose layout {@code vk.Spirv} reads back from the SPIR-V.
 * <p>
 * The translation works on tokens, not a parse: identifiers are renamed (built-ins to this class' globals, which are
 * filled from the renderer's vertex inputs and uniform block before the program's own globals are initialized), and only declarations at file scope with {@code attribute}, {@code varying}, {@code in} or
 * {@code out} are rewritten, since Vulkan needs each varying at a location both stages agree on. The source's line
 * numbers are kept, so compile errors point at the program's own lines.
 */
public final class Glsl {
    /** Vertex attributes the renderer supplies at these locations; the others read OpenGL's default (0, 0, 0, 1). */
    public static final int FIRST_GENERIC_LOCATION = 12;
    /** The fragment outputs a program can have: OpenGL's draw buffers. */
    public static final int MAX_OUTPUTS = 8;

    private static final int IDENT = 0, NUMBER = 1, PUNCT = 2, SPACE = 3, DIRECTIVE = 4;
    /** Marks where a rewritten declaration goes in a stage's code until both stages' locations are known. */
    private static final char MARK = 1;

    private record Token(int kind, String text) {
    }

    /** A varying (or a fragment output, or an attribute) as a program declares it. */
    private record Varying(String name, String type, String qualifiers, int slots, String arraySuffix) {
    }

    /** What a program's two stages translate to. */
    public static final class Program {
        /** Vulkan GLSL; the vertex stage reads the compact terrain format when {@code ICHOR_COMPACT} is defined. */
        public final String vertex;
        public final String fragment;
        /** Generic vertex attributes the vertex stage declares, by name, with their locations. */
        public final Map<String, Integer> attributes;
        /** Which of the fragment outputs (draw buffers) the program writes, a bit each. */
        public final int outputs;
        /** Whether it writes {@code gl_FragColor}, which OpenGL sends to every draw buffer. */
        public final boolean broadcast;
        /** Names renamed because GLSL 4.50 reserves them: the program's name to the compiled one. */
        public final Map<String, String> renamed;

        Program(String vertex, String fragment, Map<String, Integer> attributes, int outputs, boolean broadcast,
                Map<String, String> renamed) {
            this.vertex = vertex;
            this.fragment = fragment;
            this.attributes = attributes;
            this.outputs = outputs;
            this.broadcast = broadcast;
            this.renamed = renamed;
        }
    }

    /** A program the translation can't take: what it found wrong, and where. */
    public static final class Failure extends Exception {
        private static final long serialVersionUID = 1L;

        public Failure(String message) {
            super(message);
        }
    }

    // Built-ins of the compatibility profile, and what they become. The globals are filled by the generated main.
    private static final Map<String, String> BOTH = new HashMap<>();
    private static final Map<String, String> VERTEX_ONLY = new HashMap<>();
    private static final Map<String, String> FRAGMENT_ONLY = new HashMap<>();
    /** Texture lookups of GLSL 1.x and their 4.50 names, or this class' helpers where the result type differs. */
    private static final Map<String, String> FUNCTIONS = new HashMap<>();
    /** Words GLSL 1.20 lets a program use as names and 4.50 reserves; renamed in programs older than 1.30. */
    private static final Set<String> RESERVED = Set.of("texture", "sample", "smooth", "patch", "subroutine", "common",
            "partition", "active", "resource", "precise", "buffer", "shared", "coherent", "readonly", "writeonly",
            "restrict", "noperspective");
    /** Words only Vulkan's GLSL reserves, so a program of any version may use them as names. */
    private static final Set<String> RESERVED_BY_VULKAN = Set.of("sampler", "samplerShadow", "subpassInput", "subpassInputMS");
    /** The built-ins of the fragment stage that are the modelview matrix, which the vertex stage passes on. */
    private static final Set<String> MODELVIEW_BUILTINS = Set.of("gl_ModelViewMatrix", "gl_ModelViewProjectionMatrix",
            "gl_NormalMatrix", "gl_ModelViewMatrixInverse", "gl_ModelViewProjectionMatrixInverse",
            "gl_ModelViewMatrixTranspose", "gl_ModelViewMatrixInverseTranspose",
            "gl_ModelViewProjectionMatrixTranspose", "gl_ModelViewProjectionMatrixInverseTranspose");
    private static final Set<String> QUALIFIERS = Set.of("uniform", "attribute", "varying", "in", "out", "centroid",
            "flat", "smooth", "noperspective", "invariant", "highp", "mediump", "lowp", "const", "layout");

    static {
        for (String matrix : List.of("ModelViewMatrix", "ProjectionMatrix", "ModelViewProjectionMatrix", "TextureMatrix")) {
            for (String suffix : List.of("", "Inverse", "Transpose", "InverseTranspose")) {
                BOTH.put("gl_" + matrix + suffix, "ichor_" + matrix + suffix);
            }
        }
        BOTH.put("gl_NormalMatrix", "ichor_NormalMatrix");
        BOTH.put("gl_Fog", "ichor_Fog");
        VERTEX_ONLY.put("gl_Vertex", "ichor_Vertex");
        VERTEX_ONLY.put("gl_Color", "ichor_Color");
        VERTEX_ONLY.put("gl_SecondaryColor", "ichor_SecondaryColor");
        VERTEX_ONLY.put("gl_Normal", "ichor_Normal");
        VERTEX_ONLY.put("gl_FogCoord", "ichor_FogCoord");
        for (int i = 0; i < 8; i++) {
            VERTEX_ONLY.put("gl_MultiTexCoord" + i, "ichor_MultiTexCoord" + i);
        }
        VERTEX_ONLY.put("gl_FrontColor", "ichor_FrontColor");
        VERTEX_ONLY.put("gl_BackColor", "ichor_FrontColor");
        VERTEX_ONLY.put("gl_FrontSecondaryColor", "ichor_FrontSecondaryColor");
        VERTEX_ONLY.put("gl_BackSecondaryColor", "ichor_FrontSecondaryColor");
        VERTEX_ONLY.put("gl_TexCoord", "ichor_TexCoord");
        VERTEX_ONLY.put("gl_FogFragCoord", "ichor_FogFragCoord");
        VERTEX_ONLY.put("gl_ClipVertex", "ichor_ClipVertex");
        VERTEX_ONLY.put("ftransform", "ichor_ftransform");
        // Vulkan counts them from the draw's first, which chunk sections' quads need.
        VERTEX_ONLY.put("gl_VertexID", "gl_VertexIndex");
        VERTEX_ONLY.put("gl_InstanceID", "0");
        FRAGMENT_ONLY.put("gl_Color", "ichor_FrontColor");
        FRAGMENT_ONLY.put("gl_SecondaryColor", "ichor_FrontSecondaryColor");
        FRAGMENT_ONLY.put("gl_TexCoord", "ichor_TexCoord");
        FRAGMENT_ONLY.put("gl_FogFragCoord", "ichor_FogFragCoord");
        FRAGMENT_ONLY.put("gl_FragCoord", "ichor_FragCoord");
        for (String dim : List.of("1D", "2D", "3D", "Cube")) {
            FUNCTIONS.put("texture" + dim, "texture");
            FUNCTIONS.put("texture" + dim + "Lod", "textureLod");
            FUNCTIONS.put("texture" + dim + "Proj", "textureProj");
            FUNCTIONS.put("texture" + dim + "ProjLod", "textureProjLod");
            FUNCTIONS.put("texture" + dim + "Grad", "textureGrad");
            FUNCTIONS.put("texture" + dim + "GradARB", "textureGrad");
            FUNCTIONS.put("texture" + dim + "LodARB", "textureLod");
            FUNCTIONS.put("texture" + dim + "ProjGrad", "textureProjGrad");
            FUNCTIONS.put("texture" + dim + "ProjGradARB", "textureProjGrad");
            FUNCTIONS.put("texture" + dim + "ProjLodARB", "textureProjLod");
            FUNCTIONS.put("texelFetch" + dim, "texelFetch");
            FUNCTIONS.put("textureSize" + dim, "textureSize");
        }
        for (String name : List.of("shadow2D", "shadow2DLod", "shadow2DProj", "shadow2DProjLod", "shadow2DGradARB")) {
            FUNCTIONS.put(name, "ichor_" + name);
        }
    }

    private Glsl() {
    }

    /** In set 3, the compact vertices a shader pack's vertex stage reads its quad's corners from. */
    public static final int PACK_VERTICES_BINDING = 2;

    /** The loose uniform the renderer sets to the size of what a draw goes to (width, height). */
    public static final String TARGET_SIZE = "ichor_targetSize";

    /**
     * What OpenGL's fixed-function vertex stage does, for a program with only a fragment shader (most of mods'
     * programs): as fixed.vert, without texture coordinate generation.
     */
    public static final String FIXED_VERTEX = """
            #version 130
            void main() {
                vec4 eye = gl_ModelViewMatrix * gl_Vertex;
                gl_Position = gl_ProjectionMatrix * eye;
                vec4 color = gl_Color;
                int features = ichor_u.flags.x;
                if ((features & 1) != 0) {
                    vec3 n = gl_NormalMatrix * gl_Normal;
                    float scaled = length(n);
                    if (scaled > 0.0) {
                        n *= (ichor_u.normal.w == 0.0 ? 1.0 : ichor_u.normal.w == 1.0 ? length(gl_Normal) : max(scaled, 1.0)) / scaled;
                    }
                    bool tracks = (features & 8) != 0;
                    vec4 ambient = tracks ? color : ichor_u.materialAmbient;
                    vec4 diffuse = tracks ? color : ichor_u.materialDiffuse;
                    vec3 lit = ichor_u.materialEmission.rgb + ambient.rgb * ichor_u.lightModelAmbient.rgb;
                    for (int i = 0; i < 2; i++) {
                        if ((features & (2 << i)) == 0) {
                            continue;
                        }
                        vec4 position = ichor_u.lightPosition[i];
                        vec3 direction = position.w == 0.0 ? normalize(position.xyz) : normalize(position.xyz - eye.xyz * position.w);
                        lit += ambient.rgb * ichor_u.lightAmbient[i].rgb + max(dot(n, direction), 0.0) * diffuse.rgb * ichor_u.lightDiffuse[i].rgb;
                    }
                    color = vec4(clamp(lit, 0.0, 1.0), diffuse.a);
                }
                gl_FrontColor = color;
                gl_TexCoord[0] = gl_TextureMatrix[0] * gl_MultiTexCoord0;
                gl_TexCoord[1] = gl_TextureMatrix[1] * gl_MultiTexCoord1;
                gl_FogFragCoord = (features & 64) != 0 ? length(eye.xyz) : abs(eye.z);
            }
            """;

    /**
     * What OpenGL's fixed-function fragment stage does, for a program with only a vertex shader: texture unit 0
     * modulated with the colour (the usual environment; fixed.frag has them all) and fog.
     */
    public static final String FIXED_FRAGMENT = """
            #version 130
            uniform sampler2D ichor_texture0;
            void main() {
                vec4 color = gl_Color;
                if ((ichor_u.env[0].w & 1) != 0) {
                    color *= texture2D(ichor_texture0, gl_TexCoord[0].st / gl_TexCoord[0].q);
                }
                int mode = int(ichor_u.fog.x);
                if (mode != 0) {
                    float d = gl_FogFragCoord;
                    float f = mode == 1 ? (ichor_u.fog.w - d) / (ichor_u.fog.w - ichor_u.fog.z)
                            : mode == 2 ? exp(-ichor_u.fog.y * d) : exp(-(ichor_u.fog.y * d) * (ichor_u.fog.y * d));
                    color.rgb = mix(ichor_u.fogColor.rgb, color.rgb, clamp(f, 0.0, 1.0));
                }
                gl_FragColor = color;
            }
            """;

    /**
     * Translates a vertex and a fragment shader into one program; {@code name} is for messages. A null source is
     * the fixed-function stage ({@link #FIXED_VERTEX}, {@link #FIXED_FRAGMENT}), as in OpenGL.
     */
    public static Program link(String vertexSource, String fragmentSource, String name) throws Failure {
        return link(vertexSource, fragmentSource, name, MAX_OUTPUTS);
    }

    /** {@link #link(String, String, String)} for a target with this many draw buffers, which gl_FragColor goes to. */
    public static Program link(String vertexSource, String fragmentSource, String name, int drawBuffers) throws Failure {
        return link(vertexSource, fragmentSource, name, drawBuffers, false);
    }

    /**
     * {@link #link(String, String, String, int)}; with {@code pack}, for a shader pack's program: OptiFine's vertex
     * attributes ({@code mc_Entity}, {@code mc_midTexCoord}, {@code at_tangent}) are worked out in the vertex stage,
     * which reads a compact quad's other corners from the vertex buffer ({@link #PACK_VERTICES_BINDING}), and the alpha
     * test applies to the outputs a program declares itself too.
     */
    public static Program link(String vertexSource, String fragmentSource, String name, int drawBuffers, boolean pack) throws Failure {
        Stage vertex = new Stage(true, vertexSource != null ? vertexSource : FIXED_VERTEX, name + " (vertex)");
        Stage fragment = new Stage(false, fragmentSource != null ? fragmentSource : FIXED_FRAGMENT, name + " (fragment)");
        fragment.drawBuffers = drawBuffers;
        vertex.pack = fragment.pack = pack;
        vertex.translate();
        fragment.translate();

        // Varyings: one location each, the vertex stage's order first, then those only the fragment stage declares.
        Map<String, Varying> varyings = new LinkedHashMap<>(vertex.varyings);
        for (Varying v : fragment.varyings.values()) {
            varyings.putIfAbsent(v.name, v);
        }
        Map<String, Integer> locations = new HashMap<>();
        int next = 0;
        // OpenGL's built-in varyings the fragment stage reads.
        List<String> builtinVaryings = new ArrayList<>();
        for (String b : List.of("ichor_FrontColor", "ichor_FrontSecondaryColor", "ichor_FogFragCoord")) {
            if (fragment.used.contains(b)) {
                builtinVaryings.add(b);
                locations.put(b, next++);
            }
        }
        boolean passModelview = false;
        for (String b : MODELVIEW_BUILTINS) {
            passModelview |= fragment.usedBuiltins.contains(b);
        }
        int texCoords = fragment.used.contains("ichor_TexCoord") ? 8 : 0;
        if (texCoords > 0) {
            locations.put("ichor_TexCoord", next);
            next += texCoords;
        }
        if (passModelview) {
            locations.put("ichor_vModelView", next);
            next += 4;
        }
        for (Varying v : varyings.values()) {
            locations.put(v.name, next);
            next += v.slots;
        }

        Map<String, Integer> attributes = new LinkedHashMap<>();
        int attributeLocation = FIRST_GENERIC_LOCATION;
        for (Varying a : vertex.attributes.values()) {
            attributes.put(a.name, attributeLocation);
            attributeLocation += a.slots;
        }
        Map<String, String> renamed = new HashMap<>(vertex.renamed);
        renamed.putAll(fragment.renamed);

        String vertexOut = vertex.assemble(locations, builtinVaryings, texCoords, passModelview, attributes, varyings);
        String fragmentOut = fragment.assemble(locations, builtinVaryings, texCoords, passModelview, attributes, varyings);
        return new Program(vertexOut, fragmentOut, attributes, fragment.outputs, fragment.broadcast, renamed);
    }

    /**
     * Translates a shader pack's compute shader: GLSL 4.30 and later already, so only what Vulkan's GLSL has other names
     * for. It has none of the game's state, only the pack's uniforms, textures, images and buffers.
     */
    public static String compute(String source, String name) throws Failure {
        Stage stage = new Stage(false, source, name + " (compute)");
        stage.compute = true;
        stage.translate();
        return "#version 450\n#define ICHOR_COMPUTE\n" + SHADOW_LOOKUPS + "#line 1\n" + stage.body + '\n';
    }

    /** One stage's source, tokenized and translated. */
    private static final class Stage {
        final boolean isVertex;
        final String source;
        final String name;
        int version = 110;
        final StringBuilder body = new StringBuilder();
        final Map<String, Varying> varyings = new LinkedHashMap<>();
        final Map<String, Varying> attributes = new LinkedHashMap<>();
        /** Fragment outputs the program declares itself (GLSL 1.30 and later). */
        final Map<String, Varying> userOutputs = new LinkedHashMap<>();
        /** The globals of this class the source uses after renaming, and the built-ins it named. */
        final Set<String> used = new TreeSet<>();
        final Set<String> usedBuiltins = new TreeSet<>();
        final Map<String, String> renamed = new HashMap<>();
        int outputs;
        boolean broadcast;
        /** How many outputs gl_FragColor is written to. */
        int drawBuffers = MAX_OUTPUTS;
        boolean pack;
        boolean compute;

        Stage(boolean isVertex, String source, String name) {
            this.isVertex = isVertex;
            this.source = source;
            this.name = name;
        }

        void translate() throws Failure {
            List<Token> tokens = tokenize(source);
            for (Token t : tokens) {
                if (t.kind == DIRECTIVE) {
                    String[] words = t.text.substring(1).strip().split("\\s+");
                    if (words.length >= 2 && words[0].equals("version")) {
                        try {
                            version = Integer.parseInt(words[1]);
                        } catch (NumberFormatException e) {
                            throw new Failure(name + ": #version " + words[1]);
                        }
                    }
                }
            }
            int depth = 0;
            boolean statementStart = true;
            for (int i = 0; i < tokens.size(); i++) {
                Token t = tokens.get(i);
                if (t.kind == SPACE) {
                    body.append(t.text);
                    continue;
                }
                if (t.kind == DIRECTIVE) {
                    body.append(directive(t.text));
                    statementStart = true;
                    continue;
                }
                if (depth == 0 && statementStart && t.kind == IDENT && QUALIFIERS.contains(t.text)) {
                    int end = declarationEnd(tokens, i);
                    if (end >= 0 && declaration(tokens, i, end)) {
                        i = end;
                        continue;
                    }
                }
                statementStart = false;
                if (t.kind == PUNCT) {
                    switch (t.text) {
                        case "{" -> {
                            depth++;
                            statementStart = true;
                        }
                        case "}" -> {
                            depth--;
                            statementStart = true;
                        }
                        case ";" -> statementStart = true;
                        default -> {
                        }
                    }
                    body.append(t.text);
                    continue;
                }
                if (t.kind == IDENT) {
                    i = identifier(tokens, i, body);
                    continue;
                }
                body.append(t.text);
            }
        }

        /**
         * Where a declaration starting at {@code start} ends (its ';'), or -1 if the statement is something else: a
         * function, a block, or one a directive interrupts.
         */
        private static int declarationEnd(List<Token> tokens, int start) {
            int parens = 0;
            for (int i = start; i < tokens.size(); i++) {
                Token t = tokens.get(i);
                if (t.kind == DIRECTIVE) {
                    return -1;
                }
                if (t.kind != PUNCT) {
                    continue;
                }
                switch (t.text) {
                    case "(" -> parens++;
                    case ")" -> parens--;
                    case "{" -> {
                        return -1;
                    }
                    case ";" -> {
                        if (parens == 0) {
                            return i;
                        }
                    }
                    default -> {
                    }
                }
            }
            return -1;
        }

        /**
         * Rewrites a declaration with a storage qualifier, from {@code start} to its ';' at {@code end}, or returns false
         * to leave it to the token loop (uniforms, constants).
         */
        private boolean declaration(List<Token> tokens, int start, int end) throws Failure {
            if (compute) {
                return false;
            }
            List<Token> words = new ArrayList<>();
            for (int i = start; i <= end; i++) {
                if (tokens.get(i).kind != SPACE) {
                    words.add(tokens.get(i));
                }
            }
            StringBuilder qualifiers = new StringBuilder();
            String storage = null;
            int w = 0;
            while (w < words.size() && words.get(w).kind == IDENT && QUALIFIERS.contains(words.get(w).text)) {
                String q = words.get(w).text;
                if (q.equals("layout")) {
                    // layout(...): kept as the program wrote it.
                    int close = w + 1;
                    while (close < words.size() && !words.get(close).text.equals(")")) {
                        close++;
                    }
                    for (int k = w; k <= close && k < words.size(); k++) {
                        qualifiers.append(words.get(k).text);
                    }
                    qualifiers.append(' ');
                    w = close + 1;
                    continue;
                }
                switch (q) {
                    case "uniform", "attribute", "varying", "in", "out" -> storage = q;
                    case "const", "highp", "mediump", "lowp" -> {
                    }
                    default -> qualifiers.append(q).append(' ');
                }
                w++;
            }
            if (storage == null || storage.equals("uniform")) {
                return false;
            }
            if (w >= words.size() || words.get(w).kind != IDENT) {
                throw new Failure(name + ": a " + storage + " declaration without a type");
            }
            String type = words.get(w++).text;
            // A varying is the fragment stage's input.
            boolean input = storage.equals("attribute") || storage.equals("in") || !isVertex && storage.equals("varying");
            List<Varying> declared = new ArrayList<>();
            while (w < words.size()) {
                Token nameToken = words.get(w++);
                if (nameToken.kind != IDENT) {
                    throw new Failure(name + ": can't read the " + storage + " declaration of type " + type);
                }
                String array = "";
                int count = 1;
                if (w < words.size() && words.get(w).text.equals("[")) {
                    StringBuilder size = new StringBuilder();
                    w++;
                    while (w < words.size() && !words.get(w).text.equals("]")) {
                        size.append(words.get(w++).text);
                    }
                    w++;
                    array = "[" + size + "]";
                    try {
                        count = Integer.parseInt(size.toString());
                    } catch (NumberFormatException e) {
                        // A macro: varying arrays are short; give it room for eight.
                        count = 8;
                    }
                }
                declared.add(new Varying(rename(nameToken.text), type, qualifiers.toString(), slots(type) * count, array));
                // Skip an initializer (not allowed on varyings) up to the next declarator.
                while (w < words.size() && !words.get(w).text.equals(",") && !words.get(w).text.equals(";")) {
                    w++;
                }
                w++;
            }
            for (Varying v : declared) {
                if (isVertex && input) {
                    attributes.put(v.name, v);
                } else if (!isVertex && !input) {
                    userOutputs.put(v.name, v);
                } else {
                    varyings.put(v.name, v);
                }
            }
            // The declaration's lines are kept, so later lines keep their numbers.
            int newlines = 0;
            for (int i = start; i <= end; i++) {
                newlines += (int) tokens.get(i).text.chars().filter(c -> c == '\n').count();
            }
            for (Varying v : declared) {
                if (!isVertex && !input) {
                    continue;
                }
                body.append(MARK).append(isVertex && input ? 'A' : 'V').append(v.name).append(MARK);
            }
            body.append("\n".repeat(newlines));
            return true;
        }

        /** Appends an identifier (and for gl_FragData, its index) translated; returns the last token used. */
        private int identifier(List<Token> tokens, int i, StringBuilder out) throws Failure {
            String id = tokens.get(i).text;
            if (!isVertex && !compute && (id.equals("gl_FragData") || id.equals("gl_FragColor"))) {
                if (id.equals("gl_FragColor")) {
                    broadcast = true;
                    outputs |= 1;
                    out.append("ichor_FragData0");
                    return i;
                }
                int j = next(tokens, i);
                int index = j < 0 ? -1 : next(tokens, j);
                int close = index < 0 ? -1 : next(tokens, index);
                if (j < 0 || !tokens.get(j).text.equals("[") || index < 0 || tokens.get(index).kind != NUMBER
                        || close < 0 || !tokens.get(close).text.equals("]")) {
                    throw new Failure(name + ": gl_FragData with an index that isn't a number");
                }
                int n;
                try {
                    n = Integer.decode(tokens.get(index).text.replaceAll("[uU]$", ""));
                } catch (NumberFormatException e) {
                    throw new Failure(name + ": gl_FragData[" + tokens.get(index).text + "]");
                }
                if (n < 0 || n >= MAX_OUTPUTS) {
                    throw new Failure(name + ": gl_FragData[" + n + "]");
                }
                outputs |= 1 << n;
                out.append("ichor_FragData").append(n);
                return close;
            }
            out.append(rename(id));
            return i;
        }

        private String rename(String id) {
            if (!compute && id.equals("main")) {
                return "ichor_main";
            }
            String builtin = compute ? null : (isVertex ? VERTEX_ONLY : FRAGMENT_ONLY).get(id);
            if (builtin == null && !compute) {
                builtin = BOTH.get(id);
            }
            if (builtin != null) {
                usedBuiltins.add(id);
                used.add(builtin);
                return builtin;
            }
            String function = FUNCTIONS.get(id);
            if (function != null) {
                return function;
            }
            if (version < 130 && RESERVED.contains(id) || RESERVED_BY_VULKAN.contains(id)) {
                renamed.put(id, "ichor_" + id);
                return "ichor_" + id;
            }
            return id;
        }

        /** A preprocessor line, its identifiers renamed as the code's are; #version and #extension go. */
        private String directive(String text) throws Failure {
            String inner = text.substring(1).stripLeading();
            if (inner.startsWith("version") || inner.startsWith("extension")) {
                return "";
            }
            if (inner.startsWith("include")) {
                throw new Failure(name + ": #include left in the source");
            }
            if (inner.startsWith("line") || inner.startsWith("pragma")) {
                return text;
            }
            List<Token> tokens = tokenize(text.substring(1));
            StringBuilder out = new StringBuilder("#");
            // The directive's own word stays; the rest is renamed as code is (a #define of 'texture' too, as its uses).
            boolean first = true;
            for (int i = 0; i < tokens.size(); i++) {
                Token t = tokens.get(i);
                if (t.kind == IDENT && !first) {
                    i = identifier(tokens, i, out);
                } else {
                    out.append(t.text);
                }
                if (t.kind == IDENT) {
                    first = false;
                }
            }
            return out.toString();
        }

        /** The translated stage: the prelude, the program's code (lines kept), and the main that wraps the program's. */
        String assemble(Map<String, Integer> locations, List<String> builtinVaryings, int texCoords, boolean passModelview,
                        Map<String, Integer> attributeLocations, Map<String, Varying> allVaryings) {
            StringBuilder s = new StringBuilder();
            s.append("#version 450\n");
            s.append("#define ICHOR_GLSL_VERSION ").append(version).append('\n');
            if (isVertex) {
                s.append("#define ICHOR_VERTEX\n");
            }
            s.append(PRELUDE_COMMON);
            if (isVertex) {
                s.append(PRELUDE_VERTEX);
            } else {
                s.append("vec4 ichor_FragCoord;\n");
            }
            String direction = isVertex ? "out" : "in";
            for (String b : builtinVaryings) {
                String type = b.equals("ichor_FogFragCoord") ? "float" : "vec4";
                s.append("layout(location = ").append(locations.get(b)).append(") ").append(direction).append(' ')
                        .append(type).append(' ').append(b).append(";\n");
            }
            if (isVertex) {
                for (String b : List.of("ichor_FrontColor", "ichor_FrontSecondaryColor", "ichor_FogFragCoord")) {
                    if (!builtinVaryings.contains(b)) {
                        s.append(b.equals("ichor_FogFragCoord") ? "float " : "vec4 ").append(b).append(";\n");
                    }
                }
            }
            if (texCoords > 0) {
                s.append("layout(location = ").append(locations.get("ichor_TexCoord")).append(") ").append(direction)
                        .append(" vec4 ichor_TexCoord[8];\n");
            } else if (isVertex) {
                s.append("vec4 ichor_TexCoord[8];\n");
            }
            if (passModelview) {
                s.append("layout(location = ").append(locations.get("ichor_vModelView")).append(") flat ").append(direction)
                        .append(" mat4 ichor_vModelView;\n");
            }
            if (isVertex) {
                if (pack) {
                    s.append(PACK_ATTRIBUTES);
                }
                for (Varying a : attributes.values()) {
                    if (pack) {
                        if (!PACK_ATTRIBUTE_NAMES.contains(a.name)) {
                            s.append("const vec4 ichor_attribute_").append(a.name).append(" = vec4(0.0, 0.0, 0.0, 1.0);\n");
                        }
                        continue;
                    }
                    s.append("layout(location = ").append(attributeLocations.get(a.name)).append(") in vec4 ichor_attribute_")
                            .append(a.name).append(";\n");
                }
            } else {
                for (int n = 0; n < MAX_OUTPUTS; n++) {
                    if ((outputs & (1 << n)) != 0 || broadcast && n < drawBuffers) {
                        s.append("layout(location = ").append(n).append(") out vec4 ichor_FragData").append(n).append(";\n");
                    }
                }
                int location = 0;
                for (Varying o : userOutputs.values()) {
                    int given = givenLocation(o);
                    if (given >= 0) {
                        location = given;
                        s.append(o.qualifiers).append("out ").append(o.type).append(' ').append(o.name).append(o.arraySuffix).append(";\n");
                    } else {
                        s.append("layout(location = ").append(location).append(") out ").append(o.type).append(' ')
                                .append(o.name).append(o.arraySuffix).append(";\n");
                    }
                    outputs |= 1 << location;
                    location += Math.max(1, o.slots);
                }
            }
            if (isVertex) {
                s.append(HELPERS_VERTEX);
            }
            s.append(HELPERS_COMMON).append(SHADOW_LOOKUPS);
            if (isVertex && pack) {
                s.append(PACK_SETUP);
            }
            s.append(prepare(passModelview));
            s.append("#line 1\n");
            String code = body.toString();
            int at = 0;
            while (true) {
                int open = code.indexOf(MARK, at);
                if (open < 0) {
                    s.append(code, at, code.length());
                    break;
                }
                int close = code.indexOf(MARK, open + 1);
                s.append(code, at, open);
                char kind = code.charAt(open + 1);
                String varName = code.substring(open + 2, close);
                if (kind == 'V') {
                    Varying v = allVaryings.get(varName);
                    String qualifiers = v.qualifiers;
                    // Integer varyings must be flat in Vulkan's GLSL, as from GLSL 1.30 on.
                    if (!qualifiers.contains("flat") && (v.type.startsWith("int") || v.type.startsWith("uint")
                            || v.type.startsWith("ivec") || v.type.startsWith("uvec"))) {
                        qualifiers = "flat " + qualifiers;
                    }
                    s.append("layout(location = ").append(locations.get(varName)).append(") ").append(qualifiers)
                            .append(direction).append(' ').append(v.type).append(' ').append(varName).append(v.arraySuffix).append("; ");
                } else {
                    Varying a = attributes.get(varName);
                    s.append(a.type).append(' ').append(varName).append(a.arraySuffix);
                    if (a.arraySuffix.isEmpty() && slots(a.type) == 1) {
                        s.append(" = ").append(a.type).append("(ichor_attribute_").append(varName).append(')');
                    }
                    s.append("; ");
                }
                at = close + 1;
            }
            s.append('\n');
            s.append(isVertex ? mainVertex() : mainFragment());
            return s.toString();
        }

        /**
         * Fills OpenGL's built-in variables, from the initializer of a global ahead of the program's own: a program may
         * read them in its globals' initializers ({@code ivec2 texel = ivec2(gl_FragCoord.xy);}), which run before main.
         */
        private String prepare(boolean passModelview) {
            StringBuilder m = new StringBuilder("bool ichor_prepare() {\n    ichor_setup();\n");
            if (isVertex && pack) {
                m.append("    ichor_packSetup();\n");
            }
            if (isVertex && passModelview) {
                m.append("    ichor_vModelView = ichor_ModelViewMatrix;\n");
            }
            if (!isVertex && usedBuiltins.stream().anyMatch(MODELVIEW_BUILTINS::contains)) {
                m.append("    ichor_setModelView(ichor_vModelView);\n");
            }
            return m.append("    return true;\n}\nbool ichor_prepared = ichor_prepare();\n").toString();
        }

        private String mainVertex() {
            StringBuilder m = new StringBuilder();
            m.append("""
                    void main() {
                        ichor_main();
                        // OpenGL's clip space has depth in [-w, w], Vulkan's in [0, w]; drawn into the window, y points down.
                        gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5;
                        if (ICHOR_FLIP) {
                            gl_Position.y = -gl_Position.y;
                        }
                    }
                    """);
            return m.toString();
        }

        private String mainFragment() {
            StringBuilder m = new StringBuilder();
            m.append("void main() {\n    ichor_main();\n");
            if (broadcast) {
                for (int n = 1; n < drawBuffers; n++) {
                    m.append("    ichor_FragData").append(n).append(" = ichor_FragData0;\n");
                }
            }
            if ((outputs & 1) != 0 && userOutputs.isEmpty()) {
                // The fixed-function alpha test runs after the program, on the first draw buffer's alpha.
                m.append("    if (!ichor_alphaPasses(ichor_FragData0.a)) {\n        discard;\n    }\n");
            } else if (pack) {
                int location = 0;
                for (Varying o : userOutputs.values()) {
                    int given = givenLocation(o);
                    location = given >= 0 ? given : location;
                    if (location == 0 && o.type.equals("vec4") && o.arraySuffix.isEmpty()) {
                        m.append("    if (!ichor_alphaPasses(").append(o.name).append(".a)) {\n        discard;\n    }\n");
                        break;
                    }
                    location += Math.max(1, o.slots);
                }
            }
            m.append("}\n");
            return m.toString();
        }
    }

    private static final Pattern LOCATION = Pattern.compile("\\blocation\\s*=\\s*(\\d+)");

    /** The location an output's layout gives it, or -1. */
    private static int givenLocation(Varying output) {
        Matcher m = LOCATION.matcher(output.qualifiers);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    private static int next(List<Token> tokens, int i) {
        for (int j = i + 1; j < tokens.size(); j++) {
            if (tokens.get(j).kind != SPACE) {
                return j;
            }
        }
        return -1;
    }

    /** Locations a varying or attribute of this type takes. */
    private static int slots(String type) {
        return switch (type) {
            case "mat2", "mat2x2", "mat2x3", "mat2x4" -> 2;
            case "mat3", "mat3x2", "mat3x3", "mat3x4" -> 3;
            case "mat4", "mat4x2", "mat4x3", "mat4x4" -> 4;
            default -> 1;
        };
    }

    /** Splits GLSL into identifiers, numbers, punctuation, space with comments, and whole preprocessor lines. */
    private static List<Token> tokenize(String s) {
        List<Token> tokens = new ArrayList<>();
        int n = s.length();
        int i = 0;
        boolean lineStart = true;
        while (i < n) {
            char c = s.charAt(i);
            int start = i;
            if (c == '#' && lineStart) {
                // To the end of the line, with backslash continuations and block comments.
                while (i < n && s.charAt(i) != '\n') {
                    if (s.charAt(i) == '\\' && i + 1 < n && s.charAt(i + 1) == '\n') {
                        i += 2;
                        continue;
                    }
                    if (s.charAt(i) == '\\' && i + 2 < n && s.charAt(i + 1) == '\r' && s.charAt(i + 2) == '\n') {
                        i += 3;
                        continue;
                    }
                    if (s.charAt(i) == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                        int close = s.indexOf("*/", i + 2);
                        i = close < 0 ? n : close + 2;
                        continue;
                    }
                    i++;
                }
                tokens.add(new Token(DIRECTIVE, s.substring(start, i)));
                lineStart = false;
                continue;
            }
            if (Character.isWhitespace(c) || (c == '/' && i + 1 < n && (s.charAt(i + 1) == '/' || s.charAt(i + 1) == '*'))) {
                while (i < n) {
                    char d = s.charAt(i);
                    if (d == '\n') {
                        lineStart = true;
                        i++;
                    } else if (Character.isWhitespace(d)) {
                        i++;
                    } else if (d == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                        while (i < n && s.charAt(i) != '\n') {
                            i++;
                        }
                    } else if (d == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                        int close = s.indexOf("*/", i + 2);
                        i = close < 0 ? n : close + 2;
                    } else {
                        break;
                    }
                }
                tokens.add(new Token(SPACE, s.substring(start, i)));
                continue;
            }
            lineStart = false;
            if (Character.isLetter(c) || c == '_') {
                while (i < n && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_')) {
                    i++;
                }
                tokens.add(new Token(IDENT, s.substring(start, i)));
            } else if (Character.isDigit(c) || (c == '.' && i + 1 < n && Character.isDigit(s.charAt(i + 1)))) {
                boolean hex = c == '0' && i + 1 < n && (s.charAt(i + 1) == 'x' || s.charAt(i + 1) == 'X');
                i++;
                while (i < n) {
                    char d = s.charAt(i);
                    if (Character.isLetterOrDigit(d) || d == '.') {
                        i++;
                    } else if ((d == '+' || d == '-') && !hex && (s.charAt(i - 1) == 'e' || s.charAt(i - 1) == 'E')) {
                        i++;
                    } else {
                        break;
                    }
                }
                tokens.add(new Token(NUMBER, s.substring(start, i)));
            } else {
                i++;
                tokens.add(new Token(PUNCT, s.substring(start, i)));
            }
        }
        return tokens;
    }

    // ------------------------------------------------------------------------------------------------ the preludes

    /**
     * What both stages declare: the fixed-function uniform block (as fixed.vert has it, see vk.Uniforms), OpenGL's
     * built-in uniforms as globals, and the specialization constant that says whether the draw goes to the window.
     */
    private static final String PRELUDE_COMMON = """
            layout(constant_id = 0) const bool ICHOR_FLIP = true;
            // The size of what the draw goes to, for gl_FragCoord (a loose uniform the renderer fills; see TARGET_SIZE).
            uniform vec2 ichor_targetSize;
            layout(std140, set = 0, binding = 0) uniform IchorFixed {
                mat4 projection;
                mat4 textureMatrix[2];
                vec4 normal;
                vec4 texCoord[2];
                vec4 fogColor;
                vec4 fog;
                vec4 lightModelAmbient;
                vec4 lightPosition[2];
                vec4 lightDiffuse[2];
                vec4 lightAmbient[2];
                vec4 materialAmbient;
                vec4 materialDiffuse;
                vec4 materialEmission;
                vec4 envColor[2];
                vec4 scale[2];
                ivec4 env[2];
                ivec4 sourceRgb[2];
                ivec4 sourceAlpha[2];
                ivec4 flags;
                vec4 alphaRef;
                vec4 objectPlane[4];
                vec4 eyePlane[4];
            } ichor_u;
            struct ichor_FogParameters {
                vec4 color;
                float density;
                float start;
                float end;
                float scale;
            };
            ichor_FogParameters ichor_Fog;
            mat4 ichor_ModelViewMatrix;
            mat4 ichor_ProjectionMatrix;
            mat4 ichor_ModelViewProjectionMatrix;
            mat4 ichor_TextureMatrix[8];
            mat3 ichor_NormalMatrix;
            mat4 ichor_ModelViewMatrixInverse;
            mat4 ichor_ProjectionMatrixInverse;
            mat4 ichor_ModelViewProjectionMatrixInverse;
            mat4 ichor_TextureMatrixInverse[8];
            mat4 ichor_ModelViewMatrixTranspose;
            mat4 ichor_ProjectionMatrixTranspose;
            mat4 ichor_ModelViewProjectionMatrixTranspose;
            mat4 ichor_TextureMatrixTranspose[8];
            mat4 ichor_ModelViewMatrixInverseTranspose;
            mat4 ichor_ProjectionMatrixInverseTranspose;
            mat4 ichor_ModelViewProjectionMatrixInverseTranspose;
            mat4 ichor_TextureMatrixInverseTranspose[8];
            """;

    /** The vertex stage's inputs: the renderer's two vertex formats and each draw's own data (see fixed.vert). */
    private static final String PRELUDE_VERTEX = """
            #ifdef ICHOR_COMPACT
            layout(location = 0) in uvec4 ichor_aPacked;
            layout(location = 1) in vec4 ichor_aColor;
            #ifdef ICHOR_PACK_BLOCKS
            layout(location = 2) in uvec2 ichor_aAtlas;
            #define ichor_aTexCoord0 (vec2(ichor_aAtlas) * (1.0 / 65536.0))
            #else
            layout(location = 2) in vec2 ichor_aTexCoord0;
            #endif
            #else
            layout(location = 0) in vec3 ichor_aPosition;
            layout(location = 1) in vec4 ichor_aColor;
            layout(location = 2) in vec2 ichor_aTexCoord0;
            layout(location = 3) in vec2 ichor_aTexCoord1;
            layout(location = 4) in vec3 ichor_aNormal;
            #endif
            layout(location = 5) in mat4 ichor_iModelview;
            layout(location = 9) in vec4 ichor_iColor;
            layout(location = 10) in vec2 ichor_iTexCoord1;
            layout(location = 11) in int ichor_iAttributes;
            vec4 ichor_Vertex;
            vec4 ichor_Color;
            vec4 ichor_SecondaryColor;
            vec3 ichor_Normal;
            float ichor_FogCoord;
            vec4 ichor_MultiTexCoord0;
            vec4 ichor_MultiTexCoord1;
            vec4 ichor_MultiTexCoord2;
            vec4 ichor_MultiTexCoord3;
            vec4 ichor_MultiTexCoord4;
            vec4 ichor_MultiTexCoord5;
            vec4 ichor_MultiTexCoord6;
            vec4 ichor_MultiTexCoord7;
            vec4 ichor_ClipVertex;
            """;

    /** The vertex attributes of OptiFine's {@link #PACK_SETUP} fills; another reads OpenGL's default. */
    private static final Set<String> PACK_ATTRIBUTE_NAMES = Set.of("mc_Entity", "mc_midTexCoord", "at_tangent", "at_midBlock");

    private static final String PACK_ATTRIBUTES = """
            #ifdef ICHOR_COMPACT
            // gl.Terrain's compact vertices, 20 bytes each.
            struct ichor_Packed {
                uint xy;
                uint zLight;
                uint color;
                uint texCoord;
                uint block;
            };
            layout(std430, set = 3, binding = 2) readonly buffer IchorVertices {
                ichor_Packed ichor_vertices[];
            };
            #endif
            vec4 ichor_attribute_mc_Entity;
            vec4 ichor_attribute_mc_midTexCoord;
            vec4 ichor_attribute_at_tangent;
            vec4 ichor_attribute_at_midBlock;
            """;

    /**
     * A compact vertex has no normal, and neither format has OptiFine's other attributes, so a chunk quad's are worked
     * out from its corners: sections hold whole quads from a vertex index that is a multiple of four.
     */
    private static final String PACK_SETUP = """
            #ifdef ICHOR_COMPACT
            vec3 ichor_corner(int i) {
                ichor_Packed p = ichor_vertices[i];
                return vec3(float(p.xy & 0xffffu), float(p.xy >> 16), float(p.zLight & 0xffffu)) * (1.0 / 2048.0);
            }
            vec2 ichor_cornerTexCoord(int i) {
                uint t = ichor_vertices[i].texCoord;
                return vec2(float(t & 0xffffu), float(t >> 16)) * (1.0 / 65536.0);
            }
            #endif
            void ichor_packSetup() {
                ichor_attribute_mc_Entity = vec4(0.0, 0.0, 0.0, 1.0);
                ichor_attribute_mc_midTexCoord = ichor_MultiTexCoord0;
                ichor_attribute_at_tangent = vec4(1.0, 0.0, 0.0, 1.0);
                ichor_attribute_at_midBlock = vec4(0.0);
            #ifdef ICHOR_COMPACT
                int first = gl_VertexIndex & ~3;
                // gl.Terrain.blocks: the pack's id, the render type and the metadata.
                int block = int(ichor_vertices[first].block);
                ichor_attribute_mc_Entity = vec4(float(bitfieldExtract(block, 0, 16)), float(bitfieldExtract(block, 16, 12)),
                        float(block >> 28 & 15), 1.0);
                vec3 p0 = ichor_corner(first);
                vec3 p1 = ichor_corner(first + 1);
                vec3 p2 = ichor_corner(first + 2);
                vec3 p3 = ichor_corner(first + 3);
                vec3 normal = cross(p2 - p0, p3 - p1);
                float size = length(normal);
                if (size > 0.0) {
                    ichor_Normal = normal / size;
                }
                // Iris': from the vertex to the middle of its block, in 64ths. The block is the one just behind the quad's
                // middle, or for a liquid (render type 4 on 1.7.10, 1 on 1.8.9) the one it's in: its sides are a thousandth
                // within it, and drawn from both sides.
                float within = ichor_attribute_mc_Entity.y == 1.0 || ichor_attribute_mc_Entity.y == 4.0 ? 1.0 / 4096.0 : 0.01;
                vec3 middle = (p0 + p1 + p2 + p3) * 0.25 - ichor_Normal * within - 8.0;
                ichor_attribute_at_midBlock = vec4((floor(middle) + 0.5 - ichor_Vertex.xyz) * 64.0, 0.0);
                vec2 t0 = ichor_cornerTexCoord(first);
                vec2 t1 = ichor_cornerTexCoord(first + 1);
                vec2 t2 = ichor_cornerTexCoord(first + 2);
                vec2 t3 = ichor_cornerTexCoord(first + 3);
                ichor_attribute_mc_midTexCoord = vec4((t0 + t1 + t2 + t3) * 0.25, 0.0, 1.0);
                vec3 e1 = p1 - p0;
                vec3 e2 = p2 - p0;
                vec2 d1 = t1 - t0;
                vec2 d2 = t2 - t0;
                float area = d1.x * d2.y - d2.x * d1.y;
                if (area != 0.0) {
                    vec3 tangent = (e1 * d2.y - e2 * d1.y) / area;
                    vec3 bitangent = (e2 * d1.x - e1 * d2.x) / area;
                    tangent -= ichor_Normal * dot(ichor_Normal, tangent);
                    float tangentSize = length(tangent);
                    if (tangentSize > 0.0) {
                        tangent /= tangentSize;
                        ichor_attribute_at_tangent = vec4(tangent, dot(bitangent, cross(tangent, ichor_Normal)) < 0.0 ? -1.0 : 1.0);
                    }
                }
            #endif
            }
            """;

    private static final String HELPERS_VERTEX = """
            vec4 ichor_ftransform() {
                return ichor_ProjectionMatrix * (ichor_ModelViewMatrix * ichor_Vertex);
            }
            """;

    /** GLSL 1.x' shadow lookups, whose results 4.50's have another type for. */
    private static final String SHADOW_LOOKUPS = """
            vec4 ichor_shadow2D(sampler2DShadow s, vec3 c) {
                return vec4(texture(s, c));
            }
            #if !defined(ICHOR_VERTEX) && !defined(ICHOR_COMPUTE)
            vec4 ichor_shadow2D(sampler2DShadow s, vec3 c, float bias) {
                return vec4(texture(s, c, bias));
            }
            #endif
            vec4 ichor_shadow2D(sampler2D s, vec3 c) {
                return vec4(step(c.z, texture(s, c.xy).r));
            }
            vec4 ichor_shadow2DLod(sampler2DShadow s, vec3 c, float lod) {
                return vec4(textureLod(s, c, lod));
            }
            vec4 ichor_shadow2DLod(sampler2D s, vec3 c, float lod) {
                return vec4(step(c.z, textureLod(s, c.xy, lod).r));
            }
            vec4 ichor_shadow2DProj(sampler2DShadow s, vec4 c) {
                return vec4(textureProj(s, c));
            }
            vec4 ichor_shadow2DProjLod(sampler2DShadow s, vec4 c, float lod) {
                return vec4(textureProjLod(s, c, lod));
            }
            vec4 ichor_shadow2DGradARB(sampler2DShadow s, vec3 c, vec2 dx, vec2 dy) {
                return vec4(textureGrad(s, c, dx, dy));
            }
            """;

    private static final String HELPERS_COMMON = """
            void ichor_setModelView(mat4 modelView) {
                ichor_ModelViewMatrix = modelView;
                ichor_ModelViewProjectionMatrix = ichor_ProjectionMatrix * modelView;
                ichor_NormalMatrix = transpose(inverse(mat3(modelView)));
                ichor_ModelViewMatrixInverse = inverse(modelView);
                ichor_ModelViewProjectionMatrixInverse = inverse(ichor_ModelViewProjectionMatrix);
                ichor_ModelViewMatrixTranspose = transpose(modelView);
                ichor_ModelViewProjectionMatrixTranspose = transpose(ichor_ModelViewProjectionMatrix);
                ichor_ModelViewMatrixInverseTranspose = transpose(ichor_ModelViewMatrixInverse);
                ichor_ModelViewProjectionMatrixInverseTranspose = transpose(ichor_ModelViewProjectionMatrixInverse);
            }
            void ichor_setup() {
                ichor_Fog.color = ichor_u.fogColor;
                ichor_Fog.density = ichor_u.fog.y;
                ichor_Fog.start = ichor_u.fog.z;
                ichor_Fog.end = ichor_u.fog.w;
                ichor_Fog.scale = 1.0 / (ichor_u.fog.w - ichor_u.fog.z);
                ichor_ProjectionMatrix = ichor_u.projection;
                ichor_ProjectionMatrixInverse = inverse(ichor_u.projection);
                ichor_ProjectionMatrixTranspose = transpose(ichor_u.projection);
                ichor_ProjectionMatrixInverseTranspose = transpose(ichor_ProjectionMatrixInverse);
                for (int i = 0; i < 8; i++) {
                    ichor_TextureMatrix[i] = i < 2 ? ichor_u.textureMatrix[i] : mat4(1.0);
                    ichor_TextureMatrixInverse[i] = inverse(ichor_TextureMatrix[i]);
                    ichor_TextureMatrixTranspose[i] = transpose(ichor_TextureMatrix[i]);
                    ichor_TextureMatrixInverseTranspose[i] = transpose(ichor_TextureMatrixInverse[i]);
                }
            #ifdef ICHOR_VERTEX
            #ifdef ICHOR_COMPACT
                ichor_Vertex = vec4(vec3(ichor_aPacked.xyz) * (1.0 / 2048.0) - 8.0, 1.0);
                ichor_MultiTexCoord1 = vec4(float(ichor_aPacked.w & 255u), float(ichor_aPacked.w >> 8), 0.0, 1.0);
                ichor_Normal = ichor_u.normal.xyz;
            #else
                ichor_Vertex = vec4(ichor_aPosition, 1.0);
                ichor_MultiTexCoord1 = vec4((ichor_iAttributes & 4) != 0 ? ichor_aTexCoord1 : ichor_iTexCoord1, 0.0, 1.0);
                ichor_Normal = (ichor_iAttributes & 8) != 0 ? ichor_aNormal : ichor_u.normal.xyz;
            #endif
                ichor_Color = (ichor_iAttributes & 1) != 0 ? ichor_aColor : ichor_iColor;
                ichor_MultiTexCoord0 = (ichor_iAttributes & 2) != 0 ? vec4(ichor_aTexCoord0, 0.0, 1.0) : ichor_u.texCoord[0];
                ichor_MultiTexCoord2 = vec4(0.0, 0.0, 0.0, 1.0);
                ichor_MultiTexCoord3 = ichor_MultiTexCoord2;
                ichor_MultiTexCoord4 = ichor_MultiTexCoord2;
                ichor_MultiTexCoord5 = ichor_MultiTexCoord2;
                ichor_MultiTexCoord6 = ichor_MultiTexCoord2;
                ichor_MultiTexCoord7 = ichor_MultiTexCoord2;
                ichor_SecondaryColor = vec4(0.0);
                ichor_FogCoord = 0.0;
                ichor_FrontColor = ichor_Color;
                ichor_FrontSecondaryColor = vec4(0.0);
                ichor_setModelView(ichor_iModelview);
            #else
                // OpenGL's window coordinates start at the bottom left, Vulkan's at the top left.
                ichor_FragCoord = gl_FragCoord;
                if (ICHOR_FLIP) {
                    ichor_FragCoord.y = ichor_targetSize.y - gl_FragCoord.y;
                }
            #endif
            }
            bool ichor_alphaPasses(float alpha) {
            #ifdef ICHOR_ALPHA_FUNC
                // A shader pack's own alpha test for the program.
                float reference = ICHOR_ALPHA_REF;
                switch (ICHOR_ALPHA_FUNC) {
            #else
                float reference = ichor_u.alphaRef.x;
                switch (ichor_u.flags.y) {
            #endif
                    case 1: return false;
                    case 2: return alpha < reference;
                    case 3: return alpha == reference;
                    case 4: return alpha <= reference;
                    case 5: return alpha > reference;
                    case 6: return alpha != reference;
                    case 7: return alpha >= reference;
                    default: return true;
                }
            }
            """;
}
