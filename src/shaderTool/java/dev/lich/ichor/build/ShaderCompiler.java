package dev.lich.ichor.build;

import org.lwjgl.util.shaderc.Shaderc;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * Build tool: compiles every {@code .vert}, {@code .frag} and {@code .comp} in the first directory to SPIR-V 1.0 (what
 * Vulkan 1.0 takes) in the second, as {@code <name>.spv}. A line {@code // variant <name> <MACRO>} in a shader also
 * compiles it with {@code MACRO} defined, as {@code <name>.spv}. Run by the {@code compileShaders} task.
 */
public final class ShaderCompiler {
    private ShaderCompiler() {
    }

    public static void main(String[] args) throws IOException {
        Path sources = Path.of(args[0]);
        Path output = Path.of(args[1]);
        Files.createDirectories(output);
        List<Path> shaders;
        try (Stream<Path> files = Files.list(sources)) {
            shaders = files.filter(file -> file.toString().endsWith(".vert") || file.toString().endsWith(".frag")
                    || file.toString().endsWith(".comp")).sorted().toList();
        }
        long compiler = Shaderc.shaderc_compiler_initialize();
        long options = Shaderc.shaderc_compile_options_initialize();
        Shaderc.shaderc_compile_options_set_target_env(options, Shaderc.shaderc_target_env_vulkan, Shaderc.shaderc_env_version_vulkan_1_0);
        Shaderc.shaderc_compile_options_set_optimization_level(options, Shaderc.shaderc_optimization_level_performance);
        try {
            for (Path shader : shaders) {
                String name = shader.getFileName().toString();
                String source = Files.readString(shader);
                int kind = name.endsWith(".vert") ? Shaderc.shaderc_glsl_vertex_shader
                        : name.endsWith(".comp") ? Shaderc.shaderc_glsl_compute_shader : Shaderc.shaderc_glsl_fragment_shader;
                compile(compiler, options, source, kind, name, name, output);
                for (String line : source.lines().toList()) {
                    String[] variant = line.strip().split("\\s+");
                    if (variant.length == 4 && variant[0].equals("//") && variant[1].equals("variant")) {
                        long withMacro = Shaderc.shaderc_compile_options_clone(options);
                        try {
                            Shaderc.shaderc_compile_options_add_macro_definition(withMacro, variant[3], "1");
                            compile(compiler, withMacro, source, kind, name, variant[2], output);
                        } finally {
                            Shaderc.shaderc_compile_options_release(withMacro);
                        }
                    }
                }
            }
        } finally {
            Shaderc.shaderc_compile_options_release(options);
            Shaderc.shaderc_compiler_release(compiler);
        }
    }

    private static void compile(long compiler, long options, String source, int kind, String name, String target, Path output)
            throws IOException {
        long result = Shaderc.shaderc_compile_into_spv(compiler, source, kind, name, "main", options);
        try {
            if (Shaderc.shaderc_result_get_compilation_status(result) != Shaderc.shaderc_compilation_status_success) {
                throw new IllegalStateException(target + " doesn't compile:\n" + Shaderc.shaderc_result_get_error_message(result));
            }
            ByteBuffer spirv = Shaderc.shaderc_result_get_bytes(result);
            byte[] bytes = new byte[spirv.remaining()];
            spirv.get(bytes);
            Files.write(output.resolve(target + ".spv"), bytes);
            System.out.println(target + ": " + bytes.length + " bytes of SPIR-V");
        } finally {
            Shaderc.shaderc_result_release(result);
        }
    }
}
