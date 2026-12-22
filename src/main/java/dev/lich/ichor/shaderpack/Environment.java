package dev.lich.ichor.shaderpack;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What shader packs are told they run on, as OptiFine's macros ({@code MC_VERSION}, {@code MC_GL_VENDOR_*}, ...).
 *
 * @param minecraft  the game's version as a number: 10710, 10809
 * @param vendor     the GPU's vendor as {@code MC_GL_VENDOR_} names it, and its {@code MC_GL_RENDERER_} name
 * @param extensions the OpenGL extensions a shader can use, each a macro with {@code MC_} before it
 * @param storage    whether programs can write images and buffers, and there are compute shaders
 */
public record Environment(int minecraft, String vendor, String renderer, List<String> extensions, boolean storage) {
    /** What the translator takes (gl.Glsl) in OpenGL's terms. */
    private static final int GL_VERSION = 330;
    private static final int IRIS_VERSION = 11103;
    /** Extensions of GLSL 1.x whose functions are part of the GLSL the programs are translated to. */
    private static final List<String> EXTENSIONS = List.of("GL_ARB_shader_texture_lod", "GL_EXT_gpu_shader4",
            "GL_ARB_gpu_shader5", "GL_ARB_texture_gather", "GL_ARB_shading_language_packing", "GL_ARB_shader_bit_encoding");

    /**
     * What the {@code renderStage} uniform says is being drawn: {@code MC_RENDER_STAGE_} and these names, each worth its
     * place here.
     */
    static final List<String> RENDER_STAGES = List.of("NONE", "SKY", "SUNSET", "CUSTOM_SKY", "SUN", "MOON", "STARS", "VOID",
            "TERRAIN_SOLID", "TERRAIN_CUTOUT_MIPPED", "TERRAIN_CUTOUT", "ENTITIES", "BLOCK_ENTITIES", "DESTROY", "OUTLINE",
            "DEBUG", "HAND_SOLID", "TERRAIN_TRANSLUCENT", "TRIPWIRE", "PARTICLES", "CLOUDS", "RAIN_SNOW", "WORLD_BORDER",
            "HAND_TRANSLUCENT");

    /** The {@code renderStage} uniform's value for a stage ({@code TERRAIN_SOLID}). */
    public static int renderStage(String name) {
        return Math.max(0, RENDER_STAGES.indexOf(name));
    }

    /** The environment on a Vulkan device, by its PCI vendor. */
    public static Environment of(int minecraft, int vendorId, boolean storage) {
        return switch (vendorId) {
            case 0x1002 -> new Environment(minecraft, "ATI", "RADEON", EXTENSIONS, storage);
            case 0x10DE -> new Environment(minecraft, "NVIDIA", "GEFORCE", EXTENSIONS, storage);
            case 0x8086 -> new Environment(minecraft, "INTEL", "INTEL", EXTENSIONS, storage);
            default -> new Environment(minecraft, "OTHER", "OTHER", EXTENSIONS, storage);
        };
    }

    /** The macros, by name; "" for those only defined. */
    Map<String, String> macros() {
        Map<String, String> macros = new LinkedHashMap<>();
        macros.put("MC_VERSION", String.valueOf(minecraft));
        macros.put("MC_GL_VERSION", String.valueOf(GL_VERSION));
        macros.put("MC_GLSL_VERSION", String.valueOf(GL_VERSION));
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        macros.put(os.contains("win") ? "MC_OS_WINDOWS" : os.contains("linux") ? "MC_OS_LINUX" : "MC_OS_OTHER", "");
        macros.put("MC_GL_VENDOR_" + vendor, "");
        macros.put("MC_GL_RENDERER_" + renderer, "");
        // Iris' features are the mod's too, and many packs ask only for its name. Its version is one whose behaviour this
        // has: newer packs warn about older ones.
        macros.put("IS_IRIS", "");
        macros.put("IRIS_VERSION", String.valueOf(IRIS_VERSION));
        // Translucent terrain is sorted, and the mod draws connected textures.
        macros.put("IRIS_HAS_TRANSLUCENCY_SORTING", "");
        macros.put("IRIS_HAS_CONNECTED_TEXTURES", "");
        // OptiFine's own shader settings, at their defaults.
        macros.put("MC_RENDER_QUALITY", "1.0");
        macros.put("MC_SHADOW_QUALITY", "1.0");
        macros.put("MC_HAND_DEPTH", "0.125");
        macros.put("MC_NORMAL_MAP", "");
        macros.put("MC_SPECULAR_MAP", "");
        for (int i = 0; i < RENDER_STAGES.size(); i++) {
            macros.put("MC_RENDER_STAGE_" + RENDER_STAGES.get(i), String.valueOf(i));
        }
        for (String extension : extensions) {
            macros.put("MC_" + extension, "");
        }
        return macros;
    }
}
