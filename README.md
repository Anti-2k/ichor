<div align="center">

<img src="docs/img/ichor.svg" alt="Ichor's logo, a golden drop in pixel art" width="160">

# Ichor

**Vulkan rendering, video settings and shader packs for Minecraft 1.7.10 and 1.8.9.**

[Download](https://github.com/Anti-2k/ichor/releases/latest) ·
[Install](#installation) ·
[Features](#features) ·
[Performance](#performance) ·
[Compatibility](#compatibility)

</div>

Ichor is a client-side mod for [Lich](https://github.com/Anti-2k/lich) that draws Minecraft with Vulkan instead of
OpenGL. It also makes the game's own render code faster and adds what players use OptiFine for: detailed video settings,
resource pack features and shader packs. One jar works on both game versions, with or without Forge.

> Tested on Windows x64 only. Linux is supported but untested.

## Features

- **Vulkan renderer.** The game's OpenGL calls go to a Vulkan implementation that reproduces what OpenGL would have
  drawn. Where Vulkan isn't available, the game stays on OpenGL and keeps the other features, except those marked
  *Vulkan only*.
- **Faster rendering.** Chunks built on worker threads, culling of chunks, entities and block entities you can't see,
  cached clouds, signs, item frames and HUD, chests baked into the chunk mesh, and faster texture loading.
- **Video settings.** A new Video Settings screen with tabs, search and a description of every option: details, fog,
  clouds, particles, animations, dynamic lights, better grass and snow, zoom, borderless fullscreen, frame rate limits
  while unfocused or idle, antialiasing (*Vulkan only*) and more.
- **Resource packs in OptiFine's format.** Connected textures, custom skies, colors, items (CIT), fonts, GUIs,
  animations, random entities and natural textures; on 1.8.9 also emissive textures and custom entity models (CEM).
- **Shader packs** (*Vulkan only*). Packs in OptiFine's and Iris' format, with their own settings screen. Tried with BSL,
  Complementary Reimagined, MakeUp Ultra Fast, Potato, Sildur's Vibrant and Super Duper Vanilla.

## Performance

Median frame rates with no frame limit, on Forge at 1600x900 (Core i7-10700K, Radeon RX 9060 XT, Windows 10):

| Scene | 1.7.10 OpenGL | 1.7.10 Vulkan | 1.8.9 OpenGL | 1.8.9 Vulkan |
|---|---:|---:|---:|---:|
| Standing in a forest | 1465 | **1971** | 1426 | **1949** |
| F3 and the creative inventory open | 902 | **1958** | 1261 | **1923** |
| Flying over new terrain | 767 | **2537** | 2292 | **2662** |
| Many particles | 1288 | **1666** | **1100** | 1053 |

Ichor's other speed-ups are on in both columns, so this compares the renderers, not Ichor with the unmodified game.
Measured on a development build with `tools/bench.ps1`; results vary with hardware, drivers and settings.

## Compatibility

| | |
|---|---|
| Minecraft 1.7.10 and 1.8.9, with or without Forge | Supported |
| Windows x64 | Tested |
| Linux x64 | Untested |
| macOS | No Vulkan: the game stays on OpenGL |
| OptiFine | Not supported: with OptiFine installed, Ichor turns itself off |
| Other mods | Mods that draw with OpenGL 1.x, GLSL programs or `EXT_framebuffer_object` can work. The Blightfall modpack (1.7.10) runs; few others have been tried |

See [Supported mods](#supported-mods) for the mods Ichor has special support for.

Known differences from OpenGL:

- The game is told it runs on OpenGL 1.4, so its full-screen effects (such as 1.8.9's "Super Secret Settings") are off.
- Mod shaders with vertex attributes of their own don't load; the mod then draws without them.
- Fog is measured along the view axis. NVIDIA's OpenGL measures it radially, so fog in the corners of the screen can look
  slightly lighter there.
- Forge's animated loading screen is off.
- OpenGL functions Ichor doesn't implement do nothing. Each is logged once.

## Supported mods

Everything a mod draws goes through the Vulkan renderer. For the mods below, Ichor does more than that. All of them are for
1.7.10 with Forge; 1.8.9 has no mod-specific support yet. The versions are the ones it was made with, and others may differ.

### Blocks built on worker threads

These blocks join the chunk mesh on Ichor's worker threads instead of the main thread, which means less stutter
(**Performance > Threaded Mod Blocks**):

| Mod | Blocks |
|---|---|
| Chisel 1.5.7 | Connected textures, stairs |
| MineFactory Reloaded 2.8.1 | Stained glass and panes |
| Natura 2.2.0 | Crops |
| Thaumcraft 4.2.3.5 | Taint fibres |
| Underground Biomes Constructs 0.8 | Ores |
| Any mod with Forge fluids | Fluids that use Forge's own fluid renderer |

Most mod blocks that use a vanilla block shape are built there too, whatever the mod. All other mod blocks are still drawn,
but built on the main thread. Examples are Forge Multipart, Thermal Dynamics ducts, Tinkers' Construct tanks, MineFactory
Reloaded cables, and Chisel's pillars and panes.

### Shaders

Ichor translates mods' own shaders for Vulkan (**Quality > Mod Shaders**):

| Mod | Status |
|---|---|
| Botania | Mana pools and pylons look as they do with OpenGL |
| Blood Magic, Schematica, Thermal Foundation | Shaders compile; not checked in the game |
| Thaumcraft | Shaders compile, not checked in the game. The full-screen warp effects don't work |

### Interface

| Mod | Status |
|---|---|
| VoxelMap (LiteLoader) | Minimap, mob icons and waypoints work, also with the HUD Frame Rate setting |
| Not Enough Items | Item lists are lit as with OpenGL |

## Installation

You need:

- [Lich](https://github.com/Anti-2k/lich/releases) 0.5.0 or newer, which runs the game on Java 25
- a GPU and driver with Vulkan 1.0 or newer

1. Install Lich into a Prism Launcher instance, as [its README](https://github.com/Anti-2k/lich#installing) describes.
2. Download `ichor-<version>.jar` from the [releases page](../../releases).
3. Put it in the instance's `mods` folder. Remove OptiFine if it's there.
4. Start the game. The log says `Ichor: the game will draw with Vulkan`, or why it doesn't.

## Configuration

Open **Options > Video Settings**, or press Config on Ichor's page in Lich's Mods screen. Type to search, right-click an
option to step back, and press Apply or Done to apply your changes. Zoom is on `C` by default and can be changed in
Controls. Settings are saved in `config/ichor.properties`.

For **shader packs**, put the zips in the game's `shaderpacks` folder and open the Shader Packs screen from Video
Settings.

A few switches are JVM arguments:

| Argument | |
|---|---|
| `-Dichor.enabled=false` | Stays on OpenGL without removing the jar |
| `-Dichor.device=<index or name>` | Picks the GPU: its index in Vulkan's list, or part of its name. By default a discrete GPU is preferred |
| `-Dichor.vulkanLibrary=<path>` | Loads this Vulkan library instead of the system's |

## Building

You need JDK 25 and a checkout of Lich next to this one, as the build takes Lich from source:

```sh
git clone https://github.com/Anti-2k/lich.git
git clone <this repository> ichor
cd ichor
./gradlew modJar    # build/libs/ichor-<version>.jar
./gradlew test
```

`-Plich.dir=<path>` uses a Lich checkout somewhere else.

## Contributing

Bug reports are welcome. Please include the game's `logs/latest.log`, your GPU and driver version, the Minecraft version
and your mod list, and say whether it also happens with `-Dichor.enabled=false`.

For code changes, [AGENTS.md](AGENTS.md) explains how the mod works and its conventions, and
[docs/testing.md](docs/testing.md) how to run the game from the build and compare it with OpenGL.

## Acknowledgements

Ichor's features are modelled on the work of others, among them OptiFine, MCPatcher, Sodium, Sodium Extra, Reese's Sodium
Options, Iris, ImmediatelyFast, Entity Culling, Enhanced Block Entities, More Culling, Exordium and Dynamic FPS. It uses
[LWJGL](https://www.lwjgl.org/) and [shaderc](https://github.com/google/shaderc).

Ichor is not affiliated with Mojang, Microsoft, or any of these projects.

## License

[MIT](LICENSE). The jar includes LWJGL's bindings and shaderc, under [their own licenses](licenses/README.md).
