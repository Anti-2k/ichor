// Ichor: a Lich mod that draws Minecraft 1.7.10 and 1.8.9 with Vulkan.
// Lich comes from a Lich checkout through a composite build, never from a Maven repository: by default the one next
// to this project (../lich); -Plich.dir=<path> points at another, e.g. a git worktree of Lich with a
// change the mod needs (see AGENTS.md).
pluginManagement {
    // The dev.lich.mod plugin (Minecraft with MCP names to compile against, Mixin refmaps, reobfuscation to SRG).
    includeBuild(providers.gradleProperty("lich.dir").getOrElse("../lich") + "/mcdev")
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
        // Fabric's Mixin fork, which the dev.lich.mod plugin compiles Mixins with.
        maven("https://maven.fabricmc.net") {
            content { includeGroup("net.fabricmc") }
        }
    }
}

rootProject.name = "ichor"

// dev.lich:api, dev.lich:launchwrapper, dev.lich:compat-lwjgl2 and the per-version APIs resolve to the checkout's
// projects. Named "lich" whatever its folder, so its tasks are always :lich:... (./gradlew :lich:devlaunch:runGame).
includeBuild(providers.gradleProperty("lich.dir").getOrElse("../lich")) {
    name = "lich"
}
