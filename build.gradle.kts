// Ichor: the game's OpenGL calls, drawn with Vulkan, and the game's renderer patched for it. One jar for
// Minecraft 1.7.10 and 1.8.9, built with Lich's dev.lich.mod plugin in multi-version mode: src/main is the code both
// versions share (it never names a game class, and the build checks it compiles to the same bytes for both),
// src/mc1_7_10 and src/mc1_8_9 hold each version's Mixins and the code that touches the game.
//
// What goes into the jar besides the mod's own classes:
// - LWJGL's Vulkan bindings, moved to dev.lich.ichor.lwjgl.vulkan. LaunchClassLoader never loads
//   org.lwjgl.* itself (Lich's LWJGL 3 is on the class path), and Lich doesn't ship lwjgl-vulkan. The bindings
//   are plain Java on top of org.lwjgl.system, so a renamed copy works.
// - the fixed-function shaders as SPIR-V, compiled here with shaderc.
// - shaderc itself (its bindings moved to dev.lich.ichor.lwjgl.shaderc, and its Windows and Linux libraries), which
//   compiles shader packs' GLSL when the game runs.
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        classpath("org.ow2.asm:asm-commons:9.8")
    }
}

plugins {
    `java-library`
    id("dev.lich.mod")
}

// The LWJGL 3 Lich runs the game on (../lich/gradle/libs.versions.toml): the bindings must match its org.lwjgl.system.
val lwjglVersion = "3.3.6"

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

// Vanilla 1.7.10 and 1.8.9 with MCP names to compile each version's code against (no Forge: the mod runs with and
// without it), Mixin refmaps and access wideners, reobfuscated to SRG names by reobfJar.
lich {
    minecraft("1.7.10", "1.8.9")
    forMinecraft("1.7.10") {
        mixinRefmap("mixins.ichor.1_7_10.refmap.json")
        accessWidener("ichor.1_7_10.aw")
    }
    forMinecraft("1.8.9") {
        mixinRefmap("mixins.ichor.1_8_9.refmap.json")
        accessWidener("ichor.1_8_9.aw")
    }
}

val shaderTool: SourceSet = sourceSets.create("shaderTool")

val vulkanBindings = configurations.dependencyScope("vulkanBindings")
val vulkanBindingsJar = configurations.resolvable("vulkanBindingsJar") {
    extendsFrom(vulkanBindings.get())
    isTransitive = false
}

/** Copies a jar's classes with every {@code from} package prefix renamed to {@code to}; other entries are dropped. */
abstract class RelocateJar : DefaultTask() {
    @get:InputFiles
    abstract val input: ConfigurableFileCollection

    @get:Input
    abstract val from: Property<String>

    @get:Input
    abstract val to: Property<String>

    @get:OutputFile
    abstract val output: RegularFileProperty

    @TaskAction
    fun relocate() {
        val oldPrefix = from.get()
        val newPrefix = to.get()
        val remapper = object : Remapper() {
            override fun map(internalName: String): String =
                if (internalName.startsWith(oldPrefix)) newPrefix + internalName.substring(oldPrefix.length) else internalName
        }
        ZipOutputStream(output.get().asFile.outputStream().buffered()).use { out ->
            ZipFile(input.singleFile).use { zip ->
                for (entry in zip.entries().asSequence().sortedBy { it.name }) {
                    if (!entry.name.endsWith(".class") || !entry.name.startsWith(oldPrefix)) {
                        continue
                    }
                    val writer = ClassWriter(0)
                    zip.getInputStream(entry).use { ClassReader(it.readBytes()).accept(ClassRemapper(writer, remapper), 0) }
                    val renamed = ZipEntry(newPrefix + entry.name.substring(oldPrefix.length))
                    renamed.time = 0
                    out.putNextEntry(renamed)
                    out.write(writer.toByteArray())
                    out.closeEntry()
                }
            }
        }
    }
}

val relocateVulkan = tasks.register<RelocateJar>("relocateVulkan") {
    description = "LWJGL's Vulkan bindings under dev.lich.ichor.lwjgl.vulkan."
    input.from(vulkanBindingsJar)
    from = "org/lwjgl/vulkan/"
    to = "dev/lich/ichor/lwjgl/vulkan/"
    output = layout.buildDirectory.file("relocated/lwjgl-vulkan-$lwjglVersion-relocated.jar")
}

val shadercBindings = configurations.dependencyScope("shadercBindings")
val shadercBindingsJar = configurations.resolvable("shadercBindingsJar") {
    extendsFrom(shadercBindings.get())
    isTransitive = false
}
// shaderc's libraries for the platforms the mod runs on, at the resource paths LWJGL gives them
// (windows/x64/org/lwjgl/shaderc/shaderc.dll, ...): vk.GlslCompiler extracts the one it needs.
val shadercNatives = configurations.dependencyScope("shadercNatives")
val shadercNativesJars = configurations.resolvable("shadercNativesJars") {
    extendsFrom(shadercNatives.get())
    isTransitive = false
}

val relocateShaderc = tasks.register<RelocateJar>("relocateShaderc") {
    description = "LWJGL's shaderc bindings under dev.lich.ichor.lwjgl.shaderc."
    input.from(shadercBindingsJar)
    from = "org/lwjgl/util/shaderc/"
    to = "dev/lich/ichor/lwjgl/shaderc/"
    output = layout.buildDirectory.file("relocated/lwjgl-shaderc-$lwjglVersion-relocated.jar")
}

// The build machine's natives, for the shader compiler only.
val hostNatives = run {
    val os = System.getProperty("os.name").lowercase()
    val arm = System.getProperty("os.arch").let { it == "aarch64" || it == "arm64" }
    when {
        os.contains("win") -> if (arm) "natives-windows-arm64" else "natives-windows"
        os.contains("mac") -> if (arm) "natives-macos-arm64" else "natives-macos"
        else -> if (arm) "natives-linux-arm64" else "natives-linux"
    }
}

dependencies {
    // Provided by Lich at run time, never bundled; the composite build (settings.gradle.kts) resolves them to the
    // Lich checkout's projects.
    compileOnly("dev.lich:api")
    compileOnly("dev.lich:launchwrapper")
    compileOnly("dev.lich:compat-lwjgl2")
    compileOnly("org.lwjgl:lwjgl:$lwjglVersion")
    compileOnly("org.lwjgl:lwjgl-glfw:$lwjglVersion")
    compileOnly("org.lwjgl:lwjgl-opengl:$lwjglVersion")
    compileOnly("org.ow2.asm:asm:9.8")
    // The game's own log4j.
    compileOnly("org.apache.logging.log4j:log4j-api:2.0-beta9")
    compileOnly(files(relocateVulkan))
    compileOnly(files(relocateShaderc))
    "mc1_7_10CompileOnly"("dev.lich:v1_7_10-api")
    "mc1_8_9CompileOnly"("dev.lich:v1_8_9-api")

    vulkanBindings("org.lwjgl:lwjgl-vulkan:$lwjglVersion")
    shadercBindings("org.lwjgl:lwjgl-shaderc:$lwjglVersion")
    shadercNatives("org.lwjgl:lwjgl-shaderc:$lwjglVersion:natives-windows")
    shadercNatives("org.lwjgl:lwjgl-shaderc:$lwjglVersion:natives-linux")

    "shaderToolImplementation"("org.lwjgl:lwjgl:$lwjglVersion")
    "shaderToolImplementation"("org.lwjgl:lwjgl-shaderc:$lwjglVersion")
    "shaderToolRuntimeOnly"("org.lwjgl:lwjgl:$lwjglVersion:$hostNatives")
    "shaderToolRuntimeOnly"("org.lwjgl:lwjgl-shaderc:$lwjglVersion:$hostNatives")

    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.ow2.asm:asm:9.8")
    testImplementation("org.lwjgl:lwjgl:$lwjglVersion")
    testRuntimeOnly("org.lwjgl:lwjgl:$lwjglVersion:$hostNatives")
    testImplementation("dev.lich:launchwrapper")
    testImplementation(files(relocateVulkan))
    testImplementation(files(relocateShaderc))
    testImplementation("org.apache.logging.log4j:log4j-api:2.0-beta9")
    testRuntimeOnly("org.lwjgl:lwjgl-shaderc:$lwjglVersion:$hostNatives")
}

tasks.withType<JavaCompile>().configureEach {
    // The game's LWJGL 2 (on the Minecraft classpath) would shadow LWJGL 3, which the mod is written against: under
    // Lich the game runs on LWJGL 3, and the game patches only call OpenGL functions both have.
    classpath = classpath.filter { !(it.invariantSeparatorsPath.contains("lich-mcdev/libraries/org/lwjgl/")) }
    options.encoding = "UTF-8"
    options.release = 25
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-processing"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

val compileShaders = tasks.register<JavaExec>("compileShaders") {
    description = "Compiles src/main/glsl to SPIR-V."
    val sources = layout.projectDirectory.dir("src/main/glsl")
    val spirv = layout.buildDirectory.dir("shaders")
    inputs.dir(sources)
    outputs.dir(spirv)
    classpath = shaderTool.runtimeClasspath
    mainClass = "dev.lich.ichor.build.ShaderCompiler"
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(sources.asFile.absolutePath, spirv.get().asFile.absolutePath)
    })
}

tasks.processResources {
    val version = project.version.toString()
    inputs.property("version", version)
    filesMatching("lich.mod.json") {
        expand("version" to version)
    }
}

// The plugin's jars (the dev jar of src/main, and the merged SRG jar of both versions) stay in build/lich; the jar
// the game loads is that merged one plus the Vulkan bindings, the shaders and the licenses.
tasks.jar {
    manifest.attributes(
        "Implementation-Title" to "ichor",
        "Implementation-Version" to project.version.toString(),
    )
    destinationDirectory = layout.buildDirectory.dir("lich")
}
tasks.named<dev.lich.mcdev.MergeJars>("reobfJar") {
    output = layout.buildDirectory.file("lich/ichor-${project.version}-merged.jar")
}

val modJar = tasks.register<Jar>("modJar") {
    group = "build"
    description = "The jar the game loads: build/libs/ichor-<version>.jar."
    archiveBaseName = "ichor"
    destinationDirectory = layout.buildDirectory.dir("libs")
    duplicatesStrategy = DuplicatesStrategy.FAIL
    manifest.from(tasks.jar.get().manifest)
    from(tasks.named("reobfJar").map { zipTree(it.outputs.files.singleFile) }) {
        exclude("META-INF/MANIFEST.MF")
    }
    from(relocateVulkan.map { zipTree(it.output) })
    from(relocateShaderc.map { zipTree(it.output) })
    from(shadercNativesJars.map { jars -> jars.files.map { zipTree(it) } }) {
        include("windows/**", "linux/**")
    }
    from(compileShaders) {
        into("dev/lich/ichor/shaders")
    }
    from("LICENSE") {
        into("META-INF")
        rename { "LICENSE-ichor" }
    }
    // The licenses of the libraries above, which have to go with them.
    from("licenses") {
        into("META-INF/licenses")
    }
}
tasks.assemble {
    dependsOn(modJar)
}

// The game directories this project's devlaunch runs use (run/<profile>-<mc>, passed as -Plich.gameDir; see AGENTS.md).
// -Dlich.devMods also takes the jar directly.
tasks.register<Copy>("installDev") {
    group = "lich"
    description = "Copies the mod into the mods folders of the devlaunch game directories in run/, for 1.7.10 and 1.8.9."
    val run = layout.projectDirectory.dir("run")
    from(modJar)
    into(run.dir("lich-1.8.9/mods"))
    doLast {
        val jar = destinationDir.listFiles { file -> file.name.startsWith("ichor") }!!.single()
        for (profile in listOf("lich-forge-1.8.9", "lich-1.7.10", "lich-forge-1.7.10")) {
            val mods = run.dir("$profile/mods").asFile
            mods.mkdirs()
            jar.copyTo(mods.resolve(jar.name), overwrite = true)
        }
    }
}
