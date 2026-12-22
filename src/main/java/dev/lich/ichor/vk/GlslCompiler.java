package dev.lich.ichor.vk;

import dev.lich.ichor.lwjgl.shaderc.Shaderc;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.system.Configuration;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;

/**
 * Compiles GLSL to SPIR-V while the game runs: mods' programs, which OpenGL would compile in its driver.
 * Uses shaderc, whose bindings and Windows and Linux libraries the mod jar carries; the library is copied out of the
 * jar once (LWJGL can't load it from the jar itself under the game's class loader, which never loads
 * {@code org.lwjgl.*}). Not thread-safe: one compiler per thread.
 */
public final class GlslCompiler implements AutoCloseable {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final Pattern DROPPED = Pattern.compile("^[ \\t]*#[ \\t]*(?:version|extension)\\b.*$", Pattern.MULTILINE);
    private static final Pattern VERSION = Pattern.compile("^[ \\t]*#[ \\t]*version\\b.*$", Pattern.MULTILINE);
    private static boolean loaded;

    private final long compiler;
    private final long options;

    /** The kinds of shader there are. */
    public enum Stage {
        VERTEX(Shaderc.shaderc_glsl_vertex_shader), FRAGMENT(Shaderc.shaderc_glsl_fragment_shader), COMPUTE(Shaderc.shaderc_glsl_compute_shader);

        private final int kind;

        Stage(int kind) {
            this.kind = kind;
        }
    }

    /** What shaderc said about a source it couldn't compile. */
    public static final class Failure extends Exception {
        private static final long serialVersionUID = 1L;

        public Failure(String message) {
            super(message);
        }
    }

    public GlslCompiler() {
        load();
        compiler = Shaderc.shaderc_compiler_initialize();
        options = Shaderc.shaderc_compile_options_initialize();
        if (compiler == 0 || options == 0) {
            throw new IllegalStateException("shaderc didn't start");
        }
        Shaderc.shaderc_compile_options_set_target_env(options, Shaderc.shaderc_target_env_vulkan, Shaderc.shaderc_env_version_vulkan_1_0);
        // The drivers optimize SPIR-V when they make pipelines; shaderc's own passes only cost time at a pack's load.
        Shaderc.shaderc_compile_options_set_optimization_level(options, Shaderc.shaderc_optimization_level_zero);
        // Loose uniforms, as OpenGL programs have them, gathered into a block (gl_DefaultUniformBlock) that vk.Spirv
        // reads the layout of; bindings and locations not given are handed out by shaderc, and set by vk.Spirv.
        Shaderc.shaderc_compile_options_set_vulkan_rules_relaxed(options, true);
        Shaderc.shaderc_compile_options_set_auto_bind_uniforms(options, true);
        Shaderc.shaderc_compile_options_set_auto_map_locations(options, true);
    }

    /**
     * SPIR-V of a vertex or fragment shader in Vulkan's GLSL, with {@code macros} defined (a null value defines the
     * name as nothing).
     */
    public byte[] compile(String source, boolean fragment, String name, Map<String, String> macros) throws Failure {
        return compile(source, fragment ? Stage.FRAGMENT : Stage.VERTEX, name, macros);
    }

    /** {@link #compile(String, boolean, String, Map)} for any kind of shader. */
    public byte[] compile(String source, Stage stage, String name, Map<String, String> macros) throws Failure {
        long withMacros = Shaderc.shaderc_compile_options_clone(options);
        try {
            for (Map.Entry<String, String> macro : macros.entrySet()) {
                Shaderc.shaderc_compile_options_add_macro_definition(withMacros, macro.getKey(), macro.getValue());
            }
            // Not the overload with strings: it puts the source on LWJGL's stack, which shader packs' are too long for.
            ByteBuffer sourceText = MemoryUtil.memUTF8(source, false);
            ByteBuffer nameText = MemoryUtil.memUTF8(name);
            ByteBuffer entry = MemoryUtil.memUTF8("main");
            long result;
            try {
                result = Shaderc.shaderc_compile_into_spv(compiler, sourceText, stage.kind, nameText, entry, withMacros);
            } finally {
                MemoryUtil.memFree(sourceText);
                MemoryUtil.memFree(nameText);
                MemoryUtil.memFree(entry);
            }
            try {
                if (Shaderc.shaderc_result_get_compilation_status(result) != Shaderc.shaderc_compilation_status_success) {
                    throw new Failure(Shaderc.shaderc_result_get_error_message(result));
                }
                ByteBuffer spirv = Shaderc.shaderc_result_get_bytes(result);
                byte[] bytes = new byte[spirv.remaining()];
                spirv.get(bytes);
                return bytes;
            } finally {
                Shaderc.shaderc_result_release(result);
            }
        } finally {
            Shaderc.shaderc_compile_options_release(withMacros);
        }
    }

    /**
     * A source with its preprocessor lines followed and macros expanded, for {@code gl.Glsl}, which takes declarations
     * as they stand: shader packs keep both stages in one file and declare varyings within {@code #if}s.
     * {@code #line}s stay, so errors still name the pack's lines, and so does {@code #version}, which the preprocessor
     * itself isn't shown, as it would hold the source to Vulkan's; {@code #extension}s go.
     */
    public String preprocess(String source, boolean fragment, String name) throws Failure {
        return preprocess(source, fragment ? Stage.FRAGMENT : Stage.VERTEX, name);
    }

    /** {@link #preprocess(String, boolean, String)} for any kind of shader. */
    public String preprocess(String source, Stage stage, String name) throws Failure {
        String text = "#version 450\n#line 1\n" + DROPPED.matcher(source).replaceAll("");
        ByteBuffer sourceText = MemoryUtil.memUTF8(text, false);
        ByteBuffer nameText = MemoryUtil.memUTF8(name);
        ByteBuffer entry = MemoryUtil.memUTF8("main");
        long result = 0;
        try {
            result = Shaderc.shaderc_compile_into_preprocessed_text(compiler, sourceText, stage.kind, nameText, entry, options);
            if (Shaderc.shaderc_result_get_compilation_status(result) != Shaderc.shaderc_compilation_status_success) {
                throw new Failure(Shaderc.shaderc_result_get_error_message(result));
            }
            String out = MemoryUtil.memUTF8(Shaderc.shaderc_result_get_bytes(result));
            Matcher version = VERSION.matcher(source);
            return (version.find() ? version.group().strip() : "") + "\n" + DROPPED.matcher(out).replaceAll("");
        } finally {
            if (result != 0) {
                Shaderc.shaderc_result_release(result);
            }
            MemoryUtil.memFree(sourceText);
            MemoryUtil.memFree(nameText);
            MemoryUtil.memFree(entry);
        }
    }

    @Override
    public void close() {
        Shaderc.shaderc_compile_options_release(options);
        Shaderc.shaderc_compiler_release(compiler);
    }

    /** Copies shaderc's library for this platform out of the mod jar and points LWJGL at it, once. */
    private static synchronized void load() {
        if (loaded) {
            return;
        }
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch");
        if (!arch.equals("amd64") && !arch.equals("x86_64")) {
            throw new IllegalStateException("The mod carries shaderc for x64 only, not " + arch);
        }
        String resource = os.contains("win") ? "windows/x64/org/lwjgl/shaderc/shaderc.dll"
                : os.contains("linux") ? "linux/x64/org/lwjgl/shaderc/libshaderc.so" : null;
        if (resource == null) {
            throw new IllegalStateException("The mod carries shaderc for Windows and Linux only, not " + os);
        }
        byte[] library;
        try (InputStream in = GlslCompiler.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("The mod jar has no " + resource);
            }
            library = in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("Can't read " + resource, e);
        }
        CRC32 crc = new CRC32();
        crc.update(library);
        String file = resource.substring(resource.lastIndexOf('/') + 1);
        Path target = Path.of(System.getProperty("java.io.tmpdir"), "ichor-shaderc-" + Long.toHexString(crc.getValue()), file);
        try {
            if (!Files.isRegularFile(target) || Files.size(target) != library.length) {
                Files.createDirectories(target.getParent());
                Path partial = Files.createTempFile(target.getParent(), file, ".part");
                Files.write(partial, library);
                Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Can't copy shaderc to " + target, e);
        }
        Configuration.SHADERC_LIBRARY_NAME.set(target.toAbsolutePath().toString());
        LOG.info("Ichor: mods' GLSL shaders are compiled with shaderc from {}", target);
        loaded = true;
    }
}
