package dev.lich.ichor.shaderpack;

import dev.lich.ichor.gl.Glsl;
import dev.lich.ichor.vk.GlslCompiler;
import dev.lich.ichor.vk.Spirv;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Reading shader packs: a small one written here, and the real ones in build/testpacks/shaders when they're there. */
class ShaderPackTest {
    private static final Environment ENVIRONMENT = Environment.of(10809, 0x1002, true);
    private static final Path REAL_PACKS = Path.of("build/testpacks/shaders");

    @TempDir
    Path temp;

    private void file(String path, String text) throws IOException {
        Path file = temp.resolve("pack/shaders").resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private ShaderPack pack(Map<String, String> chosen) throws IOException {
        return new ShaderPack(ShaderFiles.open(temp.resolve("pack")), ENVIRONMENT, chosen);
    }

    private void write() throws IOException {
        file("final.fsh", """
                #version 120
                #include "/lib/settings.glsl"
                uniform sampler2D gcolor;
                uniform sampler2D colortex5;
                void main() { gl_FragColor = texture2D(gcolor, vec2(0.5)); }
                """);
        file("composite.fsh", """
                #version 120
                #include "lib/settings.glsl"
                /*
                const int colortex1Format = RGBA16F;
                const bool colortex2Clear = false;
                const vec4 colortex3ClearColor = vec4(0.5, 0.0, 1.0, 1.0);
                */
                const bool colortex0MipmapEnabled = true;
                #ifdef BLOOM
                /* DRAWBUFFERS:03 */
                #else
                /* DRAWBUFFERS:0 */
                #endif
                uniform sampler2D shadowtex1;
                void main() { gl_FragData[0] = vec4(QUALITY); }
                """);
        file("gbuffers_textured.fsh", "#version 120\nvoid main() { gl_FragColor = vec4(1.0); }\n");
        file("world-1/final.fsh", "#version 120\nvoid main() { gl_FragColor = vec4(1.0); }\n");
        file("lib/settings.glsl", """
                #define BLOOM // Light that bleeds
                //#define GODRAYS
                #define UNUSED
                #define QUALITY 2 // How good [1 2 3]
                const int shadowMapResolution = 2048; // [1024 2048 4096]
                const float other = 1.0; // [1.0 2.0]
                #if defined GODRAYS && QUALITY > 1
                #endif
                """);
        file("shaders.properties", """
                # if this were a directive, nothing below would count
                screen=<profile> BLOOM <empty> [MORE]
                screen.MORE=QUALITY *
                screen.MORE.columns=3
                sliders=QUALITY nothing
                profile.LOW=!BLOOM QUALITY=1 !program.composite
                profile.HIGH=profile.LOW BLOOM QUALITY:3 program.composite
                program.composite.enabled=BLOOM || GODRAYS
                #if MC_VERSION < 11300
                alphaTest.gbuffers_water=GREATER 0.1
                #else
                alphaTest.gbuffers_water=off
                #endif
                blend.gbuffers_water=SRC_ALPHA ONE_MINUS_SRC_ALPHA ONE ZERO
                scale.composite=0.5
                flip.composite.gaux4=false
                blend.gbuffers_hand=SRC_ALPHA NONSENSE
                sun=false
                """);
        file("lang/en_US.lang", "option.BLOOM=Bloom\n");
    }

    @Test
    void settingsAndProperties() throws IOException {
        write();
        try (ShaderPack pack = pack(Map.of("QUALITY", "3", "shadowMapResolution", "9"))) {
            assertEquals(Set.of("BLOOM", "GODRAYS", "QUALITY", "shadowMapResolution"), pack.options().keySet());
            ShaderOption quality = pack.options().get("QUALITY");
            assertEquals("3", quality.value());
            assertEquals("How good", quality.description());
            assertEquals("2048", pack.options().get("shadowMapResolution").value());
            ShaderProperties p = pack.properties();
            assertEquals("HIGH", p.profile().name());
            assertEquals(new ShaderProperties.AlphaTest("GREATER", 0.1F), p.alphaTests.get("gbuffers_water"));
            assertEquals("ZERO", p.blends.get("gbuffers_water").destinationAlpha());
            assertEquals(Map.of(7, false), p.flips.get("composite"));
            assertEquals(Boolean.FALSE, p.flag("sun"));
            assertNull(p.flag("moon"));
            assertEquals(List.of("sliders: no setting nothing", "blend.gbuffers_hand: SRC_ALPHA NONSENSE"), p.problems);
            assertEquals(4, p.screen("", true).entries().size());
            ShaderProperties.Screen more = p.screen("MORE", false);
            assertEquals(3, more.columns());
            // QUALITY, then what no screen has.
            assertEquals(3, more.entries().size());
            assertEquals("Bloom", pack.translate("de_DE", "option.BLOOM", "?"));

            pack.apply(p.profiles.getFirst());
            assertEquals("LOW", p.profile().name());
            assertFalse(pack.world(0).programs.containsKey(ProgramId.of("composite")));
            pack.saveSettings(temp);
        }
        assertEquals(Map.of("BLOOM", "false", "QUALITY", "1"), ShaderPack.loadSettings(temp, "pack"));
    }

    @Test
    void programsAndDirectives() throws IOException {
        write();
        try (ShaderPack pack = pack(Map.of("QUALITY", "1"))) {
            ShaderPack.World world = pack.world(0);
            PackProgram composite = world.programs.get(ProgramId.of("composite"));
            assertTrue(composite.fragment.contains("#define QUALITY 1\n"));
            assertTrue(composite.fragment.startsWith("#version 120\n#define MC_VERSION 10809\n"));
            assertArrayEquals(new int[]{0, 3}, composite.drawBuffers());
            assertEquals(1, composite.mipmaps());
            assertEquals(List.of("shaders/composite.fsh", "shaders/lib/settings.glsl"), composite.fragmentFiles);
            ShaderDirectives d = world.directives;
            assertEquals("RGBA16F", d.formats[1]);
            assertFalse(d.clear[2]);
            assertArrayEquals(new float[]{0.5F, 0, 1, 1}, d.clearColors[3]);
            assertEquals(6, d.colorBuffers);
            assertEquals(2, d.shadowDepthTextures);
            assertEquals(2048, d.shadowResolution);
            assertEquals(ProgramId.TEXTURED, world.program(ProgramId.TERRAIN_CUTOUT).id);
            assertNull(world.program(ProgramId.SKY_BASIC));
            // The Nether's own folder has only the final pass.
            assertEquals(Set.of(ProgramId.FINAL), pack.world(-1).programs.keySet());
        }
    }

    @Test
    void conditions() {
        Preprocessor p = new Preprocessor();
        p.define("A", "2");
        p.define("B", "A + 1");
        p.define("ON", "");
        assertTrue(p.evaluate("B * 2 == 6 && !defined(C)"));
        assertTrue(p.evaluate("defined ON && (C == 0 || 1 / 0)"));
        assertTrue(p.evaluate("7 / A == 3"));
        assertFalse(p.evaluate("A >= 3 || ("));
        assertTrue(p.evaluate("1.5 > 1.25"));
    }

    @Test
    void pathsStayInThePack() {
        assertEquals("shaders/lib/a.glsl", ShaderFiles.normalize("shaders/world0/../lib/./a.glsl"));
        assertNull(ShaderFiles.normalize("shaders/../../secret"));
    }

    private static String preprocessed(GlslCompiler compiler, String source, boolean fragment, String name) throws Exception {
        return source == null ? null : compiler.preprocess(source, fragment, name);
    }

    /** Failures that aren't the translator's: what each pack needs that this doesn't have yet, or gets wrong itself. */
    private static boolean known(String pack, String program, String errors) {
        // It uses fogColor in the End without declaring it before 1.18.2.
        return pack.startsWith("sildurs-vibrant") && program.equals("world1/deferred") && errors.contains("'fogColor' : undeclared");
    }

    @Test
    void pastedConditions() {
        String source = """
                #define PASTE_(a, b) a##b
                #define PASTE(a, b) PASTE_(a, b)
                #define WORLD WORLD0
                #define WORLD0_SUN 2
                #define OF(suffix) PASTE(WORLD, suffix)
                #define SUN OF(_SUN)
                #if SUN == 2
                int a;
                #elif SUN == 3
                int b;
                #endif
                #if OF(_MOON)
                #endif
                #if WORLD0_SUN
                #endif""";
        List<String> lines = Preprocessor.pasted(source).lines().toList();
        assertEquals(source.lines().count(), lines.size());
        assertEquals(List.of("#if 1", "#elif 0", "#if 0", "#if WORLD0_SUN"), lines.stream().filter(l -> l.startsWith("#if") || l.startsWith("#elif")).toList());
    }

    /** Every program of the real packs, in each dimension they know, translated and compiled. */
    @Test
    void realPacks() throws Exception {
        List<String> names = ShaderFiles.list(REAL_PACKS);
        assumeTrue(!names.isEmpty());
        List<String> failures = new ArrayList<>();
        try (GlslCompiler compiler = new GlslCompiler()) {
            for (String name : names) {
                // With coloured light on, for its images and compute shaders.
                try (ShaderPack pack = new ShaderPack(ShaderFiles.open(REAL_PACKS.resolve(name)), ENVIRONMENT,
                        Map.of("MULTICOLORED_BLOCKLIGHT", "true", "COLORED_LIGHTING", "128"))) {
                    int programs = 0;
                    int expected = 0;
                    Set<String> compiled = new HashSet<>();
                    for (int dimension : new int[]{0, -1, 1}) {
                        ShaderPack.World world = pack.world(dimension);
                        for (PackProgram program : world.programs.values()) {
                            if (!compiled.add(program.path)) {
                                continue;
                            }
                            programs++;
                            for (PackProgram.Compute c : program.computes) {
                                programs++;
                                try {
                                    String source = compiler.preprocess(c.source(), GlslCompiler.Stage.COMPUTE, c.path());
                                    Spirv code = new Spirv(compiler.compile(Glsl.compute(source, c.path()), GlslCompiler.Stage.COMPUTE, c.path(), Map.of()));
                                    assertFalse(code.images.isEmpty() && code.buffers.isEmpty(), c.path() + " writes nothing");
                                } catch (Glsl.Failure | GlslCompiler.Failure e) {
                                    failures.add(name + " " + c.path() + ".csh: " + e.getMessage());
                                }
                            }
                            if (program.vertex == null && program.fragment == null) {
                                continue;
                            }
                            try {
                                Glsl.Program glsl = Glsl.link(preprocessed(compiler, program.vertex, false, program.path),
                                        preprocessed(compiler, program.fragment, true, program.path), program.path);
                                compiler.compile(glsl.vertex, false, program.path + ".vsh", Map.of());
                                compiler.compile(glsl.fragment, true, program.path + ".fsh", Map.of());
                            } catch (Glsl.Failure | GlslCompiler.Failure e) {
                                String errors = e.getMessage().lines().filter(l -> !l.contains("warning:")).limit(3)
                                        .collect(java.util.stream.Collectors.joining(" | "));
                                if (known(name, program.path, errors)) {
                                    expected++;
                                } else {
                                    failures.add(name + " " + program.path + ": " + errors);
                                }
                            }
                        }
                    }
                    System.out.println(name + ": " + pack.options().size() + " settings, " + pack.properties().profiles.size() + " profiles, "
                            + programs + " programs, " + expected + " known failures; " + pack.properties().problems.size() + " properties not used");
                }
            }
        }
        assertTrue(failures.isEmpty(), failures.size() + " failures\n" + String.join("\n", failures));
    }
}
