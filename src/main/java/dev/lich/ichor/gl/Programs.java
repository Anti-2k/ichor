package dev.lich.ichor.gl;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.vk.GlslCompiler;
import dev.lich.ichor.vk.Spirv;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static dev.lich.ichor.gl.GLC.*;

/**
 * OpenGL 2's shader and program objects (ARB_shader_objects' are the same with other names) for mods' GLSL. A shader
 * keeps its source; linking translates the program's two stages ({@link Glsl}, a missing one being the
 * fixed-function stage) and compiles them to SPIR-V with shaderc, and the uniforms OpenGL sets by location are kept
 * in a block per stage as SPIR-V lays them out ({@link Spirv}), which the renderer copies into its uniform stream.
 * Which texture unit a sampler reads is a uniform in OpenGL and a literal in SPIR-V: the renderer asks for the
 * program's code with the units patched in ({@link #code}), a variant per combination.
 *
 * <p>Compile and link errors go to the objects' info logs, where mods look for them, and to the game's log; a mod
 * whose program doesn't link uses its own path without shaders, as on a graphics card without GLSL.
 */
public final class Programs {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    public static final int VERTEX = 0, FRAGMENT = 1;
    /** The most bytes of loose uniforms a stage can have: what the renderer's descriptor for them covers. */
    public static final int MAX_UNIFORM_BYTES = 4096;
    /** Texture units the renderer binds (fixed.frag's two). */
    private static final int UNITS = 2;
    private static final int GL_DELETE_STATUS = 0x8B80, GL_COMPILE_STATUS = 0x8B81, GL_LINK_STATUS = 0x8B82,
            GL_VALIDATE_STATUS = 0x8B83, GL_INFO_LOG_LENGTH = 0x8B84, GL_ATTACHED_SHADERS = 0x8B85,
            GL_ACTIVE_UNIFORMS = 0x8B86, GL_ACTIVE_UNIFORM_MAX_LENGTH = 0x8B87, GL_SHADER_SOURCE_LENGTH = 0x8B88,
            GL_ACTIVE_ATTRIBUTES = 0x8B89, GL_ACTIVE_ATTRIBUTE_MAX_LENGTH = 0x8B8A, GL_OBJECT_TYPE_ARB = 0x8B4E,
            GL_SHADER_TYPE = 0x8B4F, GL_PROGRAM_OBJECT_ARB = 0x8B40, GL_SHADER_OBJECT_ARB = 0x8B48;
    public static final int GL_FRAGMENT_SHADER = 0x8B30, GL_VERTEX_SHADER = 0x8B31;

    private static final Map<Integer, Object> objects = new HashMap<>();
    private static int nextId = 1;
    private static GlslCompiler compiler;
    private static Boolean available;

    private Programs() {
    }

    /** A shader object: its source, and whether it compiled (checked alone, with the other stage fixed-function). */
    static final class Shader {
        final int id;
        final int type;
        String source = "";
        boolean compiled;
        String log = "";
        boolean deleted;
        int attachments;

        Shader(int id, int type) {
            this.id = id;
            this.type = type;
        }
    }

    /** A uniform as OpenGL names it: where it is in each stage's block, or which sampler it is. */
    private record Uniform(String name, Spirv.Member[] members, int sampler) {
    }

    /** A program object and, once linked, its code and uniforms. */
    public static final class Program {
        final int id;
        final List<Shader> shaders = new ArrayList<>();
        final Map<String, Integer> boundAttributes = new HashMap<>();
        boolean linked;
        boolean deleted;
        String log = "";
        private List<Uniform> uniforms = List.of();
        private Map<String, Integer> locations = Map.of();
        /** Sampler names as SPIR-V has them, the stages that have each (bits), and the unit each reads. */
        private String[] samplers = new String[0];
        private int[] samplerStages = new int[0];
        private int[] units = new int[0];
        private Spirv[] info = new Spirv[2];
        private byte[] vertexCode;
        private byte[] fragmentCode;
        private Glsl.Program glsl;
        private byte[] compactCode;
        /** Each stage's loose uniforms as the renderer copies them (null for a stage without any). */
        private final ByteBuffer[] blocks = new ByteBuffer[2];
        private final int[] targetOffsets = {-1, -1};
        /** Changes with every uniform write: the renderer copies the blocks again. */
        public int version;
        /** Changes with every link: the renderer's variants are of the previous code. */
        public int generation;
        /** The renderer's variants of this program, by {@link #variantKey}. */
        public final Map<Integer, Integer> variants = new HashMap<>();

        Program(int id) {
            this.id = id;
        }

        public int id() {
            return id;
        }

        /** A stage's loose uniforms, or null; the renderer writes the target size into it first. */
        public ByteBuffer block(int stage) {
            return blocks[stage];
        }

        /** Where the target's size goes in a stage's block, or -1. */
        public int targetOffset(int stage) {
            return targetOffsets[stage];
        }

        /** Which of its variants a draw needs: compact vertices or not, and the unit each sampler reads. */
        public int variantKey(boolean compact) {
            int key = compact ? 1 : 0;
            for (int i = 0; i < units.length; i++) {
                key |= (units[i] == 1 ? 1 : 0) << (i + 1);
            }
            return key;
        }

        /**
         * The SPIR-V of a stage for {@link #variantKey}: the loose uniforms at set 3 (binding 0 vertex, 1 fragment), each
         * sampler at its unit's set (1 or 2). Null if the compact vertex stage doesn't compile (it always should).
         */
        public byte[] code(int stage, int variantKey) {
            byte[] code;
            Spirv spirv;
            if (stage == VERTEX && (variantKey & 1) != 0) {
                if (compactCode == null) {
                    try {
                        compactCode = compiler.compile(glsl.vertex, false, "program " + id, Map.of("ICHOR_COMPACT", "1"));
                    } catch (GlslCompiler.Failure e) {
                        LOG.warn("Ichor: program {} doesn't compile for chunk vertices: {}", id, e.getMessage());
                        return null;
                    }
                }
                code = compactCode;
                spirv = new Spirv(code);
            } else {
                code = stage == VERTEX ? vertexCode : fragmentCode;
                spirv = info[stage];
            }
            Map<String, int[]> bindings = new HashMap<>();
            bindings.put("", new int[]{3, stage});
            for (int i = 0; i < samplers.length; i++) {
                if ((samplerStages[i] & (1 << stage)) != 0) {
                    bindings.put(samplers[i], new int[]{1 + ((variantKey >> (i + 1)) & 1), 0});
                }
            }
            return spirv.withBindings(bindings);
        }
    }

    // ------------------------------------------------------------------------------------------------ availability

    /** Whether GLSL can be compiled: shaderc's library loads. Asked once. */
    public static synchronized boolean available() {
        if (available == null) {
            try {
                compiler = new GlslCompiler();
                available = true;
            } catch (Throwable t) {
                LOG.warn("Ichor: mods' GLSL shaders are off, as shaderc doesn't load: {}", t.toString());
                available = false;
            }
        }
        return available;
    }

    /**
     * What mods read as {@code OpenGlHelper.shadersSupported} ({@code GlRedirect}): GLSL compiles and the Mod
     * Shaders setting is on. The game's own flag stays false, as its post-processing shaders draw into framebuffers.
     */
    public static boolean supported() {
        return Options.MOD_SHADERS.on() && available();
    }

    // ------------------------------------------------------------------------------------------------ objects

    static int createShader(int type) {
        if (type != GL_VERTEX_SHADER && type != GL_FRAGMENT_SHADER) {
            return 0;
        }
        int id = nextId++;
        objects.put(id, new Shader(id, type));
        return id;
    }

    static int createProgram() {
        int id = nextId++;
        objects.put(id, new Program(id));
        return id;
    }

    static boolean isShader(int id) {
        return objects.get(id) instanceof Shader;
    }

    static boolean isProgram(int id) {
        return objects.get(id) instanceof Program;
    }

    static void shaderSource(int id, CharSequence... strings) {
        if (objects.get(id) instanceof Shader shader) {
            StringBuilder s = new StringBuilder();
            for (CharSequence string : strings) {
                s.append(string);
            }
            shader.source = s.toString();
        }
    }

    static void shaderSource(int id, ByteBuffer string) {
        byte[] bytes = new byte[string.remaining()];
        string.duplicate().get(bytes);
        int end = bytes.length;
        for (int i = 0; i < bytes.length; i++) {
            if (bytes[i] == 0) {
                end = i;
                break;
            }
        }
        shaderSource(id, new String(bytes, 0, end, java.nio.charset.StandardCharsets.UTF_8));
    }

    /** Checks that the shader translates and compiles, with the other stage fixed-function, for its status and log. */
    static void compileShader(int id) {
        if (!(objects.get(id) instanceof Shader shader)) {
            return;
        }
        boolean vertex = shader.type == GL_VERTEX_SHADER;
        String name = "shader " + id;
        try {
            if (!available()) {
                throw new GlslCompiler.Failure("GLSL isn't available: shaderc didn't load");
            }
            Glsl.Program program = vertex ? Glsl.link(shader.source, null, name, 1) : Glsl.link(null, shader.source, name, 1);
            compiler.compile(vertex ? program.vertex : program.fragment, !vertex, name, Map.of());
            shader.compiled = true;
            shader.log = "";
        } catch (Glsl.Failure | GlslCompiler.Failure e) {
            shader.compiled = false;
            shader.log = e.getMessage();
            LOG.warn("Ichor: a mod's {} shader doesn't compile for Vulkan: {}\n{}", vertex ? "vertex" : "fragment",
                    e.getMessage(), firstLines(shader.source));
        }
    }

    static void attach(int program, int shader) {
        if (objects.get(program) instanceof Program p && objects.get(shader) instanceof Shader s && !p.shaders.contains(s)) {
            p.shaders.add(s);
            s.attachments++;
        }
    }

    static void detach(int program, int shader) {
        if (objects.get(program) instanceof Program p && objects.get(shader) instanceof Shader s && p.shaders.remove(s)) {
            s.attachments--;
            if (s.deleted && s.attachments == 0) {
                objects.remove(s.id);
            }
        }
    }

    static void bindAttribLocation(int program, int index, CharSequence name) {
        if (objects.get(program) instanceof Program p) {
            p.boundAttributes.put(name.toString(), index);
        }
    }

    /** Generic vertex attributes aren't supported yet (a program that declares any doesn't link), so none has a location. */
    static int getAttribLocation(int program, CharSequence name) {
        return -1;
    }

    static void link(int id) {
        if (!(objects.get(id) instanceof Program p)) {
            return;
        }
        p.linked = false;
        p.generation++;
        p.variants.clear();
        p.compactCode = null;
        try {
            if (!available()) {
                throw new GlslCompiler.Failure("GLSL isn't available: shaderc didn't load");
            }
            String vertex = null;
            String fragment = null;
            for (Shader s : p.shaders) {
                if (!s.compiled) {
                    throw new GlslCompiler.Failure("shader " + s.id + " isn't compiled");
                }
                if (s.type == GL_VERTEX_SHADER) {
                    if (vertex != null) {
                        throw new GlslCompiler.Failure("more than one vertex shader isn't supported");
                    }
                    vertex = s.source;
                } else {
                    if (fragment != null) {
                        throw new GlslCompiler.Failure("more than one fragment shader isn't supported");
                    }
                    fragment = s.source;
                }
            }
            String name = "program " + id;
            Glsl.Program glsl = Glsl.link(vertex, fragment, name, 1);
            if (!glsl.attributes.isEmpty()) {
                throw new GlslCompiler.Failure("generic vertex attributes (" + String.join(", ", glsl.attributes.keySet())
                        + ") aren't supported yet");
            }
            if ((glsl.outputs & ~1) != 0) {
                throw new GlslCompiler.Failure("gl_FragData past [0] isn't supported: there is one colour attachment");
            }
            byte[] vertexCode = compiler.compile(glsl.vertex, false, name, Map.of());
            byte[] fragmentCode = compiler.compile(glsl.fragment, true, name, Map.of());
            Spirv[] info = {new Spirv(vertexCode), new Spirv(fragmentCode)};
            for (int stage = 0; stage < 2; stage++) {
                if (info[stage].uniformBlockSize > MAX_UNIFORM_BYTES) {
                    throw new GlslCompiler.Failure("more than " + MAX_UNIFORM_BYTES + " bytes of uniforms");
                }
            }
            linked(p, glsl, vertexCode, fragmentCode, info);
            p.log = "";
            LOG.info("Ichor: a mod's GLSL program ({} vertex, {} fragment shader) is translated for Vulkan as program {}:"
                            + " {} bytes of uniforms, samplers {}", vertex != null ? "its" : "the fixed", fragment != null ? "its" : "the fixed",
                    id, info[VERTEX].uniformBlockSize + info[FRAGMENT].uniformBlockSize, String.join(", ", p.samplers));
            dump(p, vertex, fragment);
        } catch (Glsl.Failure | GlslCompiler.Failure | RuntimeException e) {
            p.log = e.getMessage();
            LOG.warn("Ichor: a mod's GLSL program doesn't link for Vulkan (the mod draws without it): {}", e.getMessage());
        }
        if (GL.state.program == p) {
            GL.state.pipelineDirty = true;
        }
    }

    /** Takes the linked code and lays the uniforms out: OpenGL's names, a location each, their blocks zeroed. */
    private static void linked(Program p, Glsl.Program glsl, byte[] vertexCode, byte[] fragmentCode, Spirv[] info) {
        Map<String, String> original = new HashMap<>();
        glsl.renamed.forEach((name, renamed) -> original.put(renamed, name));
        Map<String, Uniform> byName = new java.util.LinkedHashMap<>();
        List<String> samplers = new ArrayList<>();
        List<Integer> samplerStages = new ArrayList<>();
        for (int stage = 0; stage < 2; stage++) {
            for (Spirv.Member member : info[stage].uniforms.values()) {
                String name = original.getOrDefault(member.name(), member.name());
                Uniform u = byName.computeIfAbsent(name, n -> new Uniform(n, new Spirv.Member[2], -1));
                u.members[stage] = member;
            }
            for (Spirv.Sampler sampler : info[stage].samplers) {
                int index = samplers.indexOf(sampler.name());
                if (index < 0) {
                    index = samplers.size();
                    samplers.add(sampler.name());
                    samplerStages.add(0);
                    byName.put(original.getOrDefault(sampler.name(), sampler.name()), new Uniform(sampler.name(), null, index));
                }
                samplerStages.set(index, samplerStages.get(index) | 1 << stage);
            }
        }
        if (samplers.size() > 30) {
            throw new IllegalStateException("more than 30 samplers");
        }
        p.uniforms = new ArrayList<>(byName.values());
        p.locations = new HashMap<>();
        int index = 0;
        for (String name : byName.keySet()) {
            p.locations.put(name, index++ << 10);
        }
        p.samplers = samplers.toArray(new String[0]);
        p.samplerStages = samplerStages.stream().mapToInt(Integer::intValue).toArray();
        p.units = new int[samplers.size()];
        for (int stage = 0; stage < 2; stage++) {
            int size = info[stage].uniformBlockSize;
            p.blocks[stage] = size == 0 ? null : ByteBuffer.allocateDirect(size).order(ByteOrder.LITTLE_ENDIAN);
            Spirv.Member target = info[stage].uniforms.get(Glsl.TARGET_SIZE);
            p.targetOffsets[stage] = target == null ? -1 : target.offset();
        }
        p.glsl = glsl;
        p.vertexCode = vertexCode;
        p.fragmentCode = fragmentCode;
        p.info = info;
        p.linked = true;
        p.version++;
    }

    /** {@code -Dichor.debug.dumpPrograms}: the sources, their translations and the SPIR-V, to look at. */
    private static void dump(Program p, String vertex, String fragment) {
        if (dev.lich.ichor.Config.DUMP_PROGRAMS == null) {
            return;
        }
        try {
            java.nio.file.Path dir = java.nio.file.Path.of(dev.lich.ichor.Config.DUMP_PROGRAMS);
            java.nio.file.Files.createDirectories(dir);
            String base = "program-" + p.id + "-" + p.generation;
            java.nio.file.Files.writeString(dir.resolve(base + ".vsh"), vertex != null ? vertex : "// fixed-function\n");
            java.nio.file.Files.writeString(dir.resolve(base + ".fsh"), fragment != null ? fragment : "// fixed-function\n");
            java.nio.file.Files.writeString(dir.resolve(base + ".vert"), p.glsl.vertex);
            java.nio.file.Files.writeString(dir.resolve(base + ".frag"), p.glsl.fragment);
            java.nio.file.Files.write(dir.resolve(base + ".vert.spv"), p.vertexCode);
            java.nio.file.Files.write(dir.resolve(base + ".frag.spv"), p.fragmentCode);
            java.nio.file.Files.write(dir.resolve(base + ".vert.bound.spv"), p.code(VERTEX, p.variantKey(false)));
            java.nio.file.Files.write(dir.resolve(base + ".frag.bound.spv"), p.code(FRAGMENT, p.variantKey(false)));
        } catch (java.io.IOException e) {
            LOG.warn("Ichor: can't write program {}: {}", p.id, e.toString());
        }
    }

    static void validate(int id) {
    }

    /** glUseProgram: 0 goes back to the fixed-function pipeline. A program that didn't link isn't used. */
    static void use(int id) {
        Program p = objects.get(id) instanceof Program program && program.linked ? program : null;
        State s = GL.state;
        if (s.program != p) {
            Program old = s.program;
            s.program = p;
            s.pipelineDirty = true;
            if (old != null && old.deleted) {
                delete(old.id);
            }
        }
    }

    static int current() {
        return GL.state.program == null ? 0 : GL.state.program.id;
    }

    static void delete(int id) {
        Object object = objects.get(id);
        if (object instanceof Shader s) {
            s.deleted = true;
            if (s.attachments == 0) {
                objects.remove(id);
            }
        } else if (object instanceof Program p) {
            p.deleted = true;
            if (GL.state.program != p) {
                objects.remove(id);
                for (Shader s : p.shaders) {
                    s.attachments--;
                    if (s.deleted && s.attachments == 0) {
                        objects.remove(s.id);
                    }
                }
                p.shaders.clear();
                if (GL.renderer != null) {
                    GL.renderer.programDeleted(p);
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ queries

    static int getParameter(int id, int name) {
        Object object = objects.get(id);
        if (object instanceof Shader s) {
            return switch (name) {
                case GL_COMPILE_STATUS -> s.compiled ? 1 : 0;
                case GL_DELETE_STATUS -> s.deleted ? 1 : 0;
                case GL_INFO_LOG_LENGTH -> s.log.isEmpty() ? 0 : s.log.length() + 1;
                case GL_SHADER_SOURCE_LENGTH -> s.source.isEmpty() ? 0 : s.source.length() + 1;
                case GL_OBJECT_TYPE_ARB -> GL_SHADER_OBJECT_ARB;
                case GL_SHADER_TYPE -> s.type;
                default -> 0;
            };
        }
        if (object instanceof Program p) {
            return switch (name) {
                case GL_LINK_STATUS -> p.linked ? 1 : 0;
                case GL_VALIDATE_STATUS -> p.linked ? 1 : 0;
                case GL_DELETE_STATUS -> p.deleted ? 1 : 0;
                case GL_INFO_LOG_LENGTH -> p.log.isEmpty() ? 0 : p.log.length() + 1;
                case GL_ATTACHED_SHADERS -> p.shaders.size();
                case GL_ACTIVE_UNIFORMS -> p.uniforms.size();
                case GL_ACTIVE_UNIFORM_MAX_LENGTH -> p.locations.keySet().stream().mapToInt(String::length).max().orElse(0) + 1;
                case GL_ACTIVE_ATTRIBUTES, GL_ACTIVE_ATTRIBUTE_MAX_LENGTH -> 0;
                case GL_OBJECT_TYPE_ARB -> GL_PROGRAM_OBJECT_ARB;
                default -> 0;
            };
        }
        return 0;
    }

    static String infoLog(int id, int maxLength) {
        Object object = objects.get(id);
        String log = object instanceof Shader s ? s.log : object instanceof Program p ? p.log : "";
        return maxLength >= 0 && log.length() > maxLength ? log.substring(0, maxLength) : log;
    }

    static int getUniformLocation(int program, CharSequence name) {
        if (!(objects.get(program) instanceof Program p) || !p.linked) {
            return -1;
        }
        String n = name.toString();
        int element = 0;
        int open = n.indexOf('[');
        if (open > 0 && n.endsWith("]")) {
            try {
                element = Integer.parseInt(n.substring(open + 1, n.length() - 1).strip());
            } catch (NumberFormatException e) {
                return -1;
            }
            n = n.substring(0, open);
        }
        Integer base = p.locations.get(n);
        if (base == null || element < 0 || element >= 1024) {
            return -1;
        }
        Uniform u = p.uniforms.get(base >> 10);
        int length = u.members == null ? 1 : Math.max(1, length(u));
        return element < length ? base + element : -1;
    }

    static int getUniformLocation(int program, ByteBuffer name) {
        byte[] bytes = new byte[name.remaining()];
        name.duplicate().get(bytes);
        int end = bytes.length;
        for (int i = 0; i < bytes.length; i++) {
            if (bytes[i] == 0) {
                end = i;
                break;
            }
        }
        return getUniformLocation(program, new String(bytes, 0, end, java.nio.charset.StandardCharsets.US_ASCII));
    }

    private static int length(Uniform u) {
        for (Spirv.Member m : u.members) {
            if (m != null) {
                return m.arrayLength();
            }
        }
        return 0;
    }

    // ------------------------------------------------------------------------------------------------ uniforms

    /** glUniform{1-4}f(v): {@code count} elements of {@code size} components from {@code values}. */
    static void uniformFloats(int location, int size, float[] values, int count) {
        Program p = GL.state.program;
        Uniform u = uniform(p, location);
        if (u == null || u.members == null) {
            return;
        }
        boolean written = false;
        for (int stage = 0; stage < 2; stage++) {
            Spirv.Member m = u.members[stage];
            if (m == null || m.columns() > 1 || m.components() != size || m.type() == Spirv.INT || m.type() == Spirv.UINT) {
                continue;
            }
            int elements = Math.min(count, Math.max(1, m.arrayLength()) - (location & 1023));
            for (int e = 0; e < elements; e++) {
                int at = m.offset() + ((location & 1023) + e) * m.arrayStride();
                for (int c = 0; c < size; c++) {
                    float v = values[e * size + c];
                    if (m.type() == Spirv.BOOL) {
                        p.blocks[stage].putInt(at + c * 4, v != 0f ? 1 : 0);
                    } else {
                        p.blocks[stage].putFloat(at + c * 4, v);
                    }
                }
            }
            written = true;
        }
        if (written) {
            p.version++;
        }
    }

    /** glUniform{1-4}i(v); for a sampler, the texture unit it reads. */
    static void uniformInts(int location, int size, int[] values, int count) {
        Program p = GL.state.program;
        Uniform u = uniform(p, location);
        if (u == null) {
            return;
        }
        if (u.members == null) {
            if (size == 1 && count >= 1) {
                int unit = values[0];
                if (unit < 0 || unit >= UNITS) {
                    LOG.warn("Ichor: program {} reads texture unit {} with sampler {}; only units 0 and 1 are drawn", p.id, unit, u.name);
                    unit = 0;
                }
                if (p.units[u.sampler] != unit) {
                    p.units[u.sampler] = unit;
                    GL.state.pipelineDirty = true;
                }
            }
            return;
        }
        boolean written = false;
        for (int stage = 0; stage < 2; stage++) {
            Spirv.Member m = u.members[stage];
            if (m == null || m.columns() > 1 || m.components() != size || m.type() == Spirv.FLOAT) {
                continue;
            }
            int elements = Math.min(count, Math.max(1, m.arrayLength()) - (location & 1023));
            for (int e = 0; e < elements; e++) {
                int at = m.offset() + ((location & 1023) + e) * m.arrayStride();
                for (int c = 0; c < size; c++) {
                    int v = values[e * size + c];
                    p.blocks[stage].putInt(at + c * 4, m.type() == Spirv.BOOL ? (v != 0 ? 1 : 0) : v);
                }
            }
            written = true;
        }
        if (written) {
            p.version++;
        }
    }

    /** glUniformMatrix{2-4}fv: {@code count} {@code n}x{@code n} matrices, column after column unless transposed. */
    static void uniformMatrix(int location, int n, boolean transpose, float[] values, int count) {
        Program p = GL.state.program;
        Uniform u = uniform(p, location);
        if (u == null || u.members == null) {
            return;
        }
        boolean written = false;
        for (int stage = 0; stage < 2; stage++) {
            Spirv.Member m = u.members[stage];
            if (m == null || m.columns() != n || m.components() != n || m.type() != Spirv.FLOAT) {
                continue;
            }
            int elements = Math.min(count, Math.max(1, m.arrayLength()) - (location & 1023));
            for (int e = 0; e < elements; e++) {
                int at = m.offset() + ((location & 1023) + e) * m.arrayStride();
                for (int column = 0; column < n; column++) {
                    for (int row = 0; row < n; row++) {
                        float v = transpose ? values[e * n * n + row * n + column] : values[e * n * n + column * n + row];
                        p.blocks[stage].putFloat(at + column * m.matrixStride() + row * 4, v);
                    }
                }
            }
            written = true;
        }
        if (written) {
            p.version++;
        }
    }

    static void uniformFloats(int location, int size, FloatBuffer buffer) {
        float[] values = new float[buffer.remaining()];
        buffer.duplicate().get(values);
        uniformFloats(location, size, values, values.length / size);
    }

    static void uniformInts(int location, int size, IntBuffer buffer) {
        int[] values = new int[buffer.remaining()];
        buffer.duplicate().get(values);
        uniformInts(location, size, values, values.length / size);
    }

    static void uniformMatrix(int location, int n, boolean transpose, FloatBuffer buffer) {
        float[] values = new float[buffer.remaining()];
        buffer.duplicate().get(values);
        uniformMatrix(location, n, transpose, values, values.length / (n * n));
    }

    private static Uniform uniform(Program p, int location) {
        if (p == null || location < 0 || (location >> 10) >= p.uniforms.size()) {
            return null;
        }
        return p.uniforms.get(location >> 10);
    }

    private static String firstLines(String source) {
        String[] lines = source.split("\n", 9);
        return String.join("\n", java.util.Arrays.copyOf(lines, Math.min(lines.length, 8)));
    }
}
