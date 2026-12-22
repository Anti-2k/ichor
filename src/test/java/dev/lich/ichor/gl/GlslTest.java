package dev.lich.ichor.gl;

import dev.lich.ichor.vk.GlslCompiler;
import dev.lich.ichor.vk.Spirv;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Programs written as OptiFine-era shader packs write them, translated and compiled to SPIR-V. */
class GlslTest {
    private static GlslCompiler compiler;

    @BeforeAll
    static void start() {
        compiler = new GlslCompiler();
    }

    @AfterAll
    static void stop() {
        compiler.close();
    }

    private static Spirv[] compile(String vertex, String fragment) throws Exception {
        Glsl.Program program = Glsl.link(vertex, fragment, "test");
        try {
            byte[] v = compiler.compile(program.vertex, false, "test.vsh", Map.of());
            byte[] vc = compiler.compile(program.vertex, false, "test.vsh", Map.of("ICHOR_COMPACT", "1"));
            byte[] f = compiler.compile(program.fragment, true, "test.fsh", Map.of());
            assertTrue(vc.length > 0);
            return new Spirv[]{new Spirv(v), new Spirv(f)};
        } catch (GlslCompiler.Failure e) {
            fail(e.getMessage() + "\n--- vertex\n" + numbered(program.vertex) + "\n--- fragment\n" + numbered(program.fragment));
            return null;
        }
    }

    private static String numbered(String s) {
        StringBuilder out = new StringBuilder();
        int n = 1;
        for (String line : s.split("\n", -1)) {
            out.append(n++).append(": ").append(line).append('\n');
        }
        return out.toString();
    }

    @Test
    void gbuffersTexturedLit() throws Exception {
        String vsh = """
                #version 120
                varying vec4 color;
                varying vec4 texcoord;
                varying vec4 lmcoord;
                varying vec3 normal;
                attribute vec4 mc_Entity;
                uniform int worldTime;
                uniform vec3 cameraPosition;
                uniform mat4 gbufferModelViewInverse;
                void main() {
                    vec4 position = gbufferModelViewInverse * (gl_ModelViewMatrix * gl_Vertex);
                    if (mc_Entity.x == 18.0) position.y += sin(float(worldTime) + position.x + cameraPosition.x) * 0.05;
                    gl_Position = gl_ProjectionMatrix * gl_ModelViewMatrix * gl_Vertex;
                    color = gl_Color;
                    texcoord = gl_TextureMatrix[0] * gl_MultiTexCoord0;
                    lmcoord = gl_TextureMatrix[1] * gl_MultiTexCoord1;
                    normal = normalize(gl_NormalMatrix * gl_Normal);
                    gl_FogFragCoord = gl_Position.z;
                }
                """;
        String fsh = """
                #version 120
                /* DRAWBUFFERS:024 */
                uniform sampler2D texture;
                uniform sampler2D lightmap;
                uniform int fogMode;
                varying vec4 color;
                varying vec4 texcoord;
                varying vec4 lmcoord;
                varying vec3 normal;
                const int GL_LINEAR = 9729;
                void main() {
                    vec4 c = texture2D(texture, texcoord.st) * texture2D(lightmap, lmcoord.st) * color;
                    if (fogMode == GL_LINEAR) c.rgb = mix(c.rgb, gl_Fog.color.rgb, clamp((gl_FogFragCoord - gl_Fog.start) * gl_Fog.scale, 0.0, 1.0));
                    gl_FragData[0] = c;
                    gl_FragData[1] = vec4(normal * 0.5 + 0.5, 1.0);
                    gl_FragData[2] = vec4(lmcoord.st / 16.0, 0.0, 1.0);
                }
                """;
        Spirv[] s = compile(vsh, fsh);
        assertTrue(s[0].uniforms.containsKey("worldTime"));
        assertEquals(Spirv.INT, s[0].uniforms.get("worldTime").type());
        assertEquals(4, s[0].uniforms.get("gbufferModelViewInverse").columns());
        assertTrue(s[1].uniforms.containsKey("fogMode"));
        assertEquals(2, s[1].samplers.size());
        assertTrue(s[1].samplers.stream().anyMatch(x -> x.name().equals("ichor_texture")));
    }

    @Test
    void compositeWithOptionsAndShadows() throws Exception {
        String vsh = """
                #version 120
                varying vec2 texcoord;
                varying vec3 lightVector;
                uniform vec3 sunPosition;
                uniform int worldTime;
                void main() {
                    gl_Position = ftransform();
                    texcoord = gl_MultiTexCoord0.xy;
                    lightVector = normalize(worldTime < 12700 || worldTime > 23250 ? sunPosition : -sunPosition);
                }
                """;
        String fsh = """
                #version 120
                #extension GL_EXT_gpu_shader4 : enable
                #define SHADOWS // [SHADOWS]
                #define SHADOW_SAMPLES 4 // [1 4 9]
                const int shadowMapResolution = 2048; // [1024 2048 4096]
                const float sunPathRotation = -40.0;
                const int RGBA16 = 1;
                const int gnormalFormat = RGBA16;
                #ifdef SHADOWS
                uniform sampler2DShadow shadow;
                uniform mat4 shadowModelView;
                uniform mat4 shadowProjection;
                #else
                const float shadowStrength = 0.0;
                #endif
                uniform sampler2D gcolor;
                uniform sampler2D gnormal;
                uniform sampler2D depthtex0;
                uniform sampler2D noisetex;
                uniform mat4 gbufferProjectionInverse;
                uniform mat4 gbufferModelViewInverse;
                uniform float viewWidth, viewHeight;
                uniform vec3 shadowLightPosition;
                uniform float rainStrength;
                uniform ivec2 eyeBrightnessSmooth;
                uniform float weights[4];
                varying vec2 texcoord;
                varying vec3 lightVector;
                float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
                void main() {
                    vec3 color = texture2D(gcolor, texcoord).rgb;
                    float depth = texture2D(depthtex0, texcoord).x;
                    vec4 fragpos = gbufferProjectionInverse * (vec4(texcoord, depth, 1.0) * 2.0 - 1.0);
                    fragpos /= fragpos.w;
                    float shading = 1.0;
                #ifdef SHADOWS
                    vec4 world = gbufferModelViewInverse * fragpos;
                    vec4 sp = shadowProjection * (shadowModelView * world);
                    sp = sp * 0.5 + 0.5;
                    shading = shadow2D(shadow, sp.xyz).x;
                #endif
                    int i = int(gl_FragCoord.x) % 4;
                    color *= mix(1.0, shading, 1.0 - rainStrength) * weights[i] * (float(eyeBrightnessSmooth.y) / 240.0);
                    color += texture2D(noisetex, texcoord * vec2(viewWidth, viewHeight) / 64.0).rgb * 0.01 * luma(color);
                /* DRAWBUFFERS:0 */
                    gl_FragData[0] = vec4(color, 1.0);
                }
                """;
        Spirv[] s = compile(vsh, fsh);
        Spirv.Member weights = s[1].uniforms.get("weights");
        assertEquals(4, weights.arrayLength());
        assertTrue(s[1].samplers.stream().anyMatch(x -> x.name().equals("shadow") && x.shadow()));
        assertEquals(5, s[1].samplers.size());
        byte[] patched = s[1].withBindings(Map.of("shadow", new int[]{4, 7}, "", new int[]{3, 1}));
        assertEquals(s[1].samplers.size(), new Spirv(patched).samplers.size());
    }

    /**
     * Every GLSL program the Blightfall test game's mods ship (Botania, Thermal Foundation, Blood Magic, Schematica,
     * Thaumcraft), a fragment shader alone with the fixed-function vertex stage, as the mods link most of them.
     * Skipped without that game directory. Vanilla's post-processing programs (shaders/program) need framebuffers.
     */
    @Test
    void blightfallModShaders() throws Exception {
        Path mods = Path.of("run/lich-forge-1.7.10-blightfall/mods");
        assumeTrue(Files.isDirectory(mods));
        Map<String, String> sources = new TreeMap<>();
        List<Path> jars;
        try (Stream<Path> files = Files.list(mods)) {
            jars = files.filter(p -> p.toString().endsWith(".jar")).toList();
        }
        for (Path jar : jars) {
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                for (ZipEntry e : java.util.Collections.list(zip.entries())) {
                    String n = e.getName();
                    if ((n.endsWith(".frag") || n.endsWith(".vert")) && n.contains("shader") && !n.contains("shaders/program")) {
                        sources.put(n, new String(zip.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8));
                    }
                }
            }
        }
        assertFalse(sources.isEmpty());
        List<String> failures = new ArrayList<>();
        for (Map.Entry<String, String> entry : sources.entrySet()) {
            String name = entry.getKey();
            String base = name.substring(0, name.lastIndexOf('.'));
            if (name.endsWith(".vert") && sources.containsKey(base + ".frag")) {
                continue;
            }
            String vertex = name.endsWith(".vert") ? entry.getValue() : sources.get(base + ".vert");
            String fragment = name.endsWith(".frag") ? entry.getValue() : null;
            try {
                Glsl.Program program = Glsl.link(vertex, fragment, name);
                compiler.compile(program.vertex, false, name, Map.of());
                compiler.compile(program.fragment, true, name, Map.of());
            } catch (Glsl.Failure | GlslCompiler.Failure e) {
                failures.add(name + ": " + e.getMessage());
            }
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    /** Built-ins are filled before the program's own globals, whose initializers may read them (Complementary's do). */
    @Test
    void builtinsInGlobals() throws Exception {
        String vertex = """
                #version 130
                vec4 start = gl_Vertex;
                void main() {
                    gl_Position = gl_ModelViewProjectionMatrix * start;
                }
                """;
        String fragment = """
                #version 130
                ivec2 texel = ivec2(gl_FragCoord.xy);
                uniform sampler2D colortex0;
                void main() {
                    gl_FragData[0] = texelFetch(colortex0, texel, 0);
                }
                """;
        Glsl.Program program = Glsl.link(vertex, fragment, "builtinsInGlobals");
        compiler.compile(program.vertex, false, "builtinsInGlobals", Map.of());
        compiler.compile(program.fragment, true, "builtinsInGlobals", Map.of());
        for (String stage : new String[]{program.vertex, program.fragment}) {
            int filled = stage.indexOf("ichor_prepared = ichor_prepare()");
            int read = stage.indexOf(stage == program.vertex ? "vec4 start =" : "ivec2 texel =");
            assertTrue(filled >= 0 && filled < read, "the built-ins are filled after a global reads them");
        }
    }

    /** A program with only a vertex shader gets the fixed-function fragment stage. */
    @Test
    void vertexOnly() throws Exception {
        String vertex = """
                uniform float time;
                void main() {
                    gl_Position = ftransform() + vec4(sin(time), 0.0, 0.0, 0.0);
                    gl_FrontColor = gl_Color;
                    gl_TexCoord[0] = gl_MultiTexCoord0;
                }
                """;
        Glsl.Program program = Glsl.link(vertex, null, "vertexOnly");
        compiler.compile(program.vertex, false, "vertexOnly", Map.of());
        compiler.compile(program.fragment, true, "vertexOnly", Map.of());
    }

    @Test
    void finalWithFragColorAndTexCoordArray() throws Exception {
        String vsh = """
                #version 120
                void main() {
                    gl_Position = ftransform();
                    gl_TexCoord[0] = gl_MultiTexCoord0;
                    gl_FrontColor = gl_Color;
                }
                """;
        String fsh = """
                #version 120
                uniform sampler2D gcolor;
                uniform float sample;
                void main() {
                    gl_FragColor = texture2D(gcolor, gl_TexCoord[0].st) * gl_Color * sample;
                }
                """;
        Glsl.Program program = Glsl.link(vsh, fsh, "final");
        assertTrue(program.broadcast);
        assertEquals("ichor_sample", program.renamed.get("sample"));
        compile(vsh, fsh);
    }
}
