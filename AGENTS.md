# AGENTS.md

Ichor is a client-side Lich mod for Minecraft 1.7.10 and 1.8.9. It has two halves that work independently:

- **The renderer** takes the game window from OpenGL and runs every OpenGL call the game and its mods make on its own
  implementation of OpenGL 1.x (plus some extensions) on Vulkan. Windows and Linux.
- **The game patches** (Mixins) make the game's render code faster and add video settings, OptiFine's resource pack
  formats and shader packs. They apply with OpenGL too; only shader packs, antialiasing and a few others need the renderer.

[README.md](README.md) is the player-facing overview, [docs/testing.md](docs/testing.md) the reference for running,
comparing and benchmarking. Most classes explain themselves in their Javadoc: read it before changing one.

## Rules

- **Never call real OpenGL.** With the renderer on there is no context, and LWJGL 3 aborts the JVM.
- **`gl/` and `vk/` run on the render thread only**, as everything with an OpenGL context would.
- **`src/main` names no game class.** It is compiled against both versions and must come out byte for byte the same; the
  build checks it. What touches the game goes in `src/mc1_7_10` or `src/mc1_8_9`.
- **A Mixin holds no logic**: it calls a helper (`patch.Settings`, or a class of its version). An enum `switch` in one, for
  example, adds a synthetic class that Mixin refuses.
- **Chunk builder threads share nothing mutable** with the main thread or each other.
- **OptiFine isn't supported.** `Ichor` detects it and leaves the game on OpenGL, and `patch.MixinPlugin` applies no
  patches. Don't write code for OptiFine's rendering paths. Its file formats are features of this mod.
- **macOS isn't supported**, and MoltenVK and `VK_KHR_portability_*` aren't wanted. The game stays on OpenGL there.
- **Client-side only**: nothing that changes the server, or what the client sends to it.
- **Nothing copyrighted by others in the repository**: no game, OptiFine or mod code, no jars but the
  Gradle wrapper's, no textures or shader packs. `build/` and `run/` are gitignored and hold such things locally.
- Don't commit unless asked.

## Layout

| Path | |
|---|---|
| `src/main/java/dev/lich/ichor` | Start (`Ichor`, `Backend`, `GlRedirect`), `Config` (JVM properties), `DebugWorld` (scripted test runs) |
| `.../gl` | OpenGL's state machine: entry points, state, geometry, textures, framebuffers, GLSL programs |
| `.../vk` | Vulkan: device, swapchain, renderer, memory, shader pack drawing |
| `.../options` | Every setting, and the layout and behavior of the settings and shader pack screens |
| `.../patch` | What the game patches of both versions share |
| `.../pack` | OptiFine's resource pack formats: reading them and choosing by their rules |
| `.../shaderpack` | Shader packs: reading them, uniforms, ids, the shadow camera |
| `src/main/glsl` | The renderer's own shaders, compiled to SPIR-V by the build |
| `src/mc1_7_10`, `src/mc1_8_9` | Each version's code, in `dev.lich.ichor.v1_7_10` and `v1_8_9`: `mixin`, `chunk`, `gui`, `pack`, helpers |
| `src/shaderTool` | The build tool that compiles `src/main/glsl` |
| `src/test` | Unit tests (no game needed) |
| `tools` | Comparison and benchmark scripts, their scenes, and scripts that write test packs |

The two versions' packages mirror each other: a feature usually has a shared class in `patch` or `pack` and a
same-purpose class in each version. When changing one version, check whether the other needs the same change.

## Build

JDK 25, installed by hand (toolchain download is off).

```
./gradlew modJar    # build/libs/ichor-<version>.jar, the jar to install
./gradlew test
```

- **Lich comes from a source checkout**, through a composite build named `lich`: `../lich` by default,
  `-Plich.dir=<path>` for another. It isn't taken from a Maven repository. The mod needs Lich's `WindowBackend`
  (0.4.1 or newer), and its descriptor what 0.5.0 added for the Mods screen.
- The build is the `dev.lich.mod` plugin's multi-version mode (`../lich/docs/modding/multi-version.md`).
  `lich.mod.json`'s `versions` block lists each version's Mixin config, access widener (`ichor.<v>.aw`), entrypoints and
  config screen by hand.
- The rest of `lich.mod.json` is the mod's page in Lich's Mods screen (`../lich/docs/modding/lich-mod-json.md`). Its icon,
  `assets/ichor/icon.png`, is the logo `docs/img/ichor.svg` at 64x64, one pixel for each of the logo's.
- `modJar` is the plugin's merged, reobfuscated jar plus: LWJGL's Vulkan and shaderc bindings, relocated to
  `dev.lich.ichor.lwjgl` (Lich ships neither, and LaunchClassLoader never loads `org.lwjgl.*` itself), shaderc's Windows
  and Linux libraries, and the renderer's shaders as SPIR-V.
- `lwjglVersion` in `build.gradle.kts` must match the LWJGL that Lich runs the game on
  (`../lich/gradle/libs.versions.toml`): the relocated bindings call Lich's `org.lwjgl.system`. When it changes, or
  another library goes into the jar, update `licenses/`, which the jar carries.
- The game's LWJGL 2 is filtered out of the compile classpath: the mod is written against LWJGL 3.
- Every Mixin config has `defaultRequire: 1`, so an injection that finds no target fails the launch. Vanilla's and
  Forge's bytecode differ: after changing an injection, start all four setups. A Mixin named `*ForgeMixin` applies only
  with Forge, `*VanillaMixin` only without.

### Changing Lich

A hook or fix the mod needs from Lich is made in Lich's own repository, described generically: nothing of this mod (code,
jars, name) goes there. Work in a git worktree of the checkout and point this build at it with `-Plich.dir`.
`../lich/AGENTS.md` has Lich's class loading rules and conventions.

## How it starts

1. `Ichor` (`preLaunch`) decides whether to draw with Vulkan. It stays on OpenGL, logging why, when `ichor.enabled` is
   false, on macOS, with OptiFine, without LWJGL 3, or when `Device.probe()` finds no usable Vulkan. 1.7.10's `PreLaunch`
   also registers the class transformers its chunk builder threads need.
2. Otherwise it registers `GlRedirect` and installs `Backend` as Lich's `WindowBackend`: Lich then hands the mod the
   window, the buffer swaps and the swap interval instead of making an OpenGL context.
3. `GlRedirect`, a class transformer that runs after Lich's LWJGL 2 compatibility pass, rewrites every call to an LWJGL
   OpenGL class to the method of `gl.GL` with the same name and descriptor. A function `GL` doesn't have becomes a call to
   `Unsupported` and a zero result.
4. Each version's `Client` entrypoint loads what the patches read from resource packs, and again on every reload.

`GlRedirect` leaves the mod's own classes alone except the game patches (`patch`, `v1_7_10`, `v1_8_9`), which call OpenGL
as game code does. Lich's compatibility pass skips every `dev.lich.` class, so patches may only call OpenGL functions that
are the same in LWJGL 2 and 3 (no buffer-typed overloads). On 1.8.9 they change state only through `GlStateManager`, whose
cache would otherwise go stale.

### What the game and mods are told

- OpenGL 1.4 plus a list of extensions (`GL.capabilities()`), among them `EXT_framebuffer_object` and the ARB shader
  extensions (GLSL 1.20). Reporting 2.0 would have mods call functions that aren't there.
- `OpenGlHelper` reads framebuffer support as false, so the game draws straight to the window. MSAA, FXAA and the
  swapchain depend on that. Mods still find the extension.
- The game's `shadersSupported` stays false, as its post-processing needs framebuffers for the whole frame. Mods' classes
  that don't name `ShaderGroup` read `Programs.supported()` instead.
- Forge's loading screen is turned off: it draws from a second thread.

## The renderer

### `gl/`: OpenGL

- `GL` has the entry points, `State` the fixed-function state with dirty flags, `MatrixStack` the matrices, `Textures` the
  textures and pixel transfer.
- `Geometry` turns glBegin/glEnd, client arrays, buffer objects and display lists into vertices of one format
  (`Vertices`), rewriting primitives Vulkan doesn't have. `Terrain` marks chunk sections' lists, whose quads are kept in a
  compact 20-byte format.
- `Framebuffers` is `EXT_framebuffer_object`. A framebuffer is a `Renderer.Target` with a single-sampled render pass of its
  own. Its image has the bottom row first, as OpenGL's textures do (`Renderer.targetUpright`); the window's images have
  the top row first. `HudTarget` is the target the cached HUD is drawn into, with premultiplied colors and the top row
  first, as it stands in for the window.
- `Programs` are mods' GLSL programs. `Glsl` translates GLSL 1.10-1.50 to Vulkan's 4.50, `vk.GlslCompiler` compiles it with
  shaderc, and `vk.Spirv` reads the uniform layout back. A missing stage is the fixed-function one. Errors go to the info
  logs, where mods look, and to the game's log. Not supported: generic vertex attributes, and `gl_FragData` past `[0]`.
- `SpriteFrames` keeps every frame of an atlas' animated sprites on the GPU, so an animation tick is a GPU copy.
  `AnimatedSprites` finds which of them were drawn, so only those are animated.

### `vk/`: Vulkan

- Requires Vulkan 1.0 and `VK_KHR_swapchain`. Everything else (`multiDrawIndirect`, compute, storage) is optional and has
  a fallback.
- `Renderer` draws a frame into images of its own in one render pass, broken for uploads and copies. `Swapchain` images
  are only copied to at the end. One to three frames are in flight.
- Memory: `Arena` (one growing buffer for all display lists), `Stream` (per-frame scratch), `ImageMemory`, `FreeList`.
- `SectionDraws`: chunk sections' draws are worked out by a compute shader (`sections.comp`) from a GPU table, with the
  face groups the camera can't see left out. `ichor.debug.cpuSections` does it on the CPU.
- `fixed.vert` and `fixed.frag` are the fixed-function pipeline.
- MSAA resolves at the end of each render pass. `Fxaa` runs when the frame is shown, so screenshots don't have it.

**The render thread is the bottleneck, not the GPU**, so a draw must cost as few driver calls as possible. Keep it that way:

- A draw's own data (modelview, color, lightmap coordinate) is instance attributes in the stream, not push constants.
- Vertex buffers stay bound; draws pick vertices by index.
- Draws in a row with the same state are batched into one indirect call. `flushDraws` must run before anything else is
  recorded into the command buffer.
- Consecutive immediate draws of the same state are merged (`Renderer.drawBuffer`), and short strips become triangles
  (`Geometry.emit`), which batches text and GUI quads.
- Display lists run matrix calls as data (`MatrixCommand`), not lambdas. Avoid allocating per draw or per frame.

Mapped stream memory is uncached: never read it back.

Differences from OpenGL's specification follow what drivers do. For example, a lit normal is never shorter than one,
because mods rely on it.

## Settings

`options.Options` declares every option, its tab and group, its performance impact and what a change needs. Values are
saved in `config/ichor.properties`; `-Dichor.option.<key>=<value>` overrides one for a run.

- Patches read an option when they run. An option whose change needs work (rebuild chunks, recreate the swapchain)
  registers `onChange`.
- `SettingsScreen` and `ShaderScreen` hold layout and behavior and draw through a `Canvas`. Each version's
  `gui.VideoScreen` and `gui.ShadersScreen` give them the game's drawing, mouse and keys. `VideoScreen` is also what the
  Config button in Lich's Mods screen opens.
- Changes are staged until Apply, Done or closing the screen, so their work happens once.
- The game's own options are `GameSetting`s, applied through the game's setters. Where the mod has an option for the same
  thing, the game's is merged into it and hidden (each version's `MergedOptions`).

Adding an option: put it on the tab and under the heading where a player would look for it, and in `NOT_ON_1_7_10` or
`NOT_ON_1_8_9` if it does nothing there. One option per thing. The label names the thing. The description is one to three
short, plain sentences in American spelling: what it does, what each value means, when to change it. Performance impact,
"Reloads chunks" and "Needs the Vulkan renderer" are shown separately, so leave them out.

## The game patches

### Chunk building

**1.7.10** (`v1_7_10.chunk`): `ChunkBuilder` replaces the game's main-thread building with worker threads.

- The game's block renderers use global state, so class transformers make it per thread: `TessellatorRedirect` for
  `Tessellator.instance`, `BoundsRedirect` for a block's bounds (`BlockBounds`).
- A worker copies the section and two blocks around it into flat arrays (`SectionCopy`) and reads only that.
- `CubeMesher` draws full cubes, bit for bit as the game does. Other shapes go through the game's renderers on the worker.
- Mods' render types run on workers only if `ModRenderers` lists their handler. Add one only after reading that it touches
  nothing another thread changes, and list it under Supported mods in the README. A handler that throws moves to the main
  thread for good.
- The rest (mods' renderers off the list, blocks with bounds or passes that depend on shared state, flower pots, the block
  the camera is in) is drawn on the main thread at upload.
- `RenderPasses` follows Forge's `canRenderInPass`: a block can draw in both passes.
- `BlockInfo` caches answers per block id for one generation of sections, as settings change them.

**1.8.9** (`v1_8_9.chunk`) keeps the game's builder threads. `SectionCopy` gives them a copied region with cached biome
colors, and without Forge `ModelMesher` replaces the game's model renderer, bit for bit.

**Both**, with Compact Terrain: builder threads group a section's opaque quads by the way they face (`gl.Terrain.group`), so
whole groups can be skipped when drawn. The translucent pass is sorted instead.

A change to a mesher must keep the vertices identical to the game's: `ichor.debug.checkMesher` checks 1.7.10's.

### Culling

- Chunk sections: a breadth-first walk from the camera through faces that see each other. 1.7.10's is the mod's
  (`chunk.Culling`, `chunk.Visibility`). 1.8.9's is the game's, run again only when its result can have changed
  (`Sections`).
- Entities, block entities and particles are drawn only in sections the walk reached (`Entities`, `Particles`).
- `patch.EntityCulling` traces lines of sight on a thread of its own to find entities and block entities behind blocks. A
  hidden entity's name tag is still drawn, as the game shows tags through walls.
- `patch.FogOcclusion` leaves out sections wholly in the fog.

### Cached drawing

| Feature | Shared | Per version |
|---|---|---|
| Fancy clouds as a cached mesh | `CloudMesh` | `Clouds` |
| HUD drawn into an image at a lower rate | `HudCache` | `Hud` |
| Closed chests in the chunk mesh | `ChestModels` | `BakedChests` |
| Sign text and item frames as display lists, maps in shared textures | `SignText`, `MapAtlas` | `Signs`, `ItemFrames` |
| Letters written straight into the stream | `Glyphs` | `FontRendererMixin` |
| Sprites decoded on threads, faster mipmaps | `SpriteImages`, `Mipmaps` | `SpriteLoads` |

HUD parts that blend with the colors under them (the crosshair, the vignette) can't be cached: they are drawn every frame.

### Frames

`patch.FrameLimit` limits the frame rate while the window is unfocused, idle or minimized. The game loop keeps running, so
ticks stay at 20 a second; only drawing is skipped. `patch.Frames` ends the renderer's frame while minimized, when the game
doesn't swap.

### Fixes to the game and Forge

`patch.IntCaches` gives each thread its own biome arrays (the game shares them between client and server).
`v1_8_9.SkyBlend` repairs Forge's sky color cache, and `v1_8_9.LeftWorld` drops packets for a world the player has left.

## Resource packs

The formats follow what packs made for OptiFine on 1.7.10 and 1.8.9 expect. Shared classes in `pack` read the files and
decide; each version's `pack` classes ask the game and apply. Files are read on every resource reload (or when the block
atlas is loaded). Most formats have a setting of their own.

| Format | Shared | Per version |
|---|---|---|
| Connected textures | `Ctm`, `CtmDefaults` | `ConnectedTextures`, `Panes` (1.7.10), `Overlays` and `PaneModels` (1.8.9) |
| Custom colors | `CustomColors` | `Colors` |
| Custom items (CIT) | `Cit` | `Items` |
| Custom sky | `patch.CustomSky` | `Sky` |
| Fonts | `HdFont` | `Fonts` |
| Random entities | `RandomEntities` | `RandomMobs` |
| Natural textures | `NaturalTextures` | `Natural` |
| Animations | `CustomAnimations` | `Animations` |
| GUIs, loading screens, panoramas | `CustomGuis`, `CustomLoadingScreens`, `CustomPanorama` | `Guis`, `Loading`, `Panorama` |
| Emissive textures, block layers, entity models (CEM) | `Expressions` | 1.8.9 only: `Emissive`, `Layers`, `Cem` |

- Every texture bind goes through `Binds`, which swaps it in a fixed order: random entities, custom GUIs, emissive.
- 1.7.10 swaps a face's icon in `RenderBlocks` and in `CubeMesher`; 1.8.9 wraps the block's model, one feature around the
  other. A block feature must work in the mod's meshers too.
- What builder threads read is immutable and replaced as a whole on reload.

## Shader packs

`shaderpack` reads packs as OptiFine does, with what Iris adds. It names no game class and works without the game
(`ShaderPackTest`).

- `ShaderFiles` (folder or zip), `ShaderOption` (settings found in the source), `ShaderProperties`, `ShaderDirectives` (buffer
  formats from constants and comments), `ProgramId` (programs and what stands in for a missing one) and `Environment` (the
  macros packs see) come together in `ShaderPack`. Its `world(dimension)` gives the programs' final sources.
- Each frame, the version's `ShaderPacks` fills a `WorldState` and tells `patch.ShaderWorld` what the game draws next,
  mostly by the profiler's section names. `PackUniforms` and `CustomUniforms` turn that into uniforms.
- `vk.PackDraws` holds the compiled programs and the images. Each color buffer is two images that swap after a full-screen
  pass, kept with OpenGL's row order; only the final pass turns the picture over.
- The shadow map: each version's `Shadows` draws what `ShadowCamera` and `patch.ShadowGrid` find can cast a shadow into view.
- Ids: `IdMap` reads the pack's `block`, `item` and `entity.properties`, and `ShaderIds` finds what they name. Builder
  threads stamp a block's state into its vertices, so turning a pack on or off rebuilds every section.
- `vk.MaterialMaps` loads normal and specular maps (`_n`, `_s`) when a program first asks for them.

Packs are told they run on Iris and on 1.8.9, on both versions. A uniform the mod doesn't know reads as 0 without a
warning: when a pack looks wrong, check its uniforms first.

## Living with other mods

- **Forge** replaces some of the classes the patches target (the HUD, the chunk and item render paths). Hook what both share,
  or write a `*ForgeMixin` and a `*VanillaMixin`.
- **LiteLoader** (1.7.10) transforms after the Mixins and looks for certain calls in `EntityRenderer`: the HUD's call in
  `updateCameraAndRender`, and the `frustrum` and `litParticles` profiler sections in `renderWorld`. Never wrap or redirect
  those, or its mods stop drawing. `HudCall` shows the way around it.
- **Mods' block renderers** may keep per-block state in static fields or in the shared block: assume they aren't thread-safe.
- The game patches run with OpenGL too, so comparing Vulkan with OpenGL doesn't show a fault in them. Compare with the
  option off instead.

## Testing

[docs/testing.md](docs/testing.md) has the details. In short, from PowerShell with `JAVA_HOME` set to JDK 25:

```
tools\compare.ps1                          # Vulkan against OpenGL, Forge 1.8.9 and 1.7.10: the check after a change
tools\compare.ps1 -Setups all              # plain Lich too: after changing a Mixin's target, ModelMesher or vanilla's HUD
tools\compare.ps1 -Scene compare,culling   # several scenes in one launch
tools\bench.ps1 -DryRun                    # frame rates: the plan and how long it takes
```

- Compare the screenshots, not only the numbers, and read the game logs next to them.
- Pick the scenes that show what changed (`tools/scenes`, each with a header that says what to look for), and bundle them
  in one run.
- Benchmarks need an idle machine: ask before starting one.
- Someone may be using the desktop: always pass `-Dlich.dev.noMouseGrab=true` (the scripts do), and never kill Java
  processes by name.
- Game files stay in this project's `run/`, never in the Lich checkout's.

## Conventions

- Java 25, 4-space indents, clean under `-Xlint:all`.
- Each class has a short Javadoc saying what it does. Comments explain *why*, usually what OpenGL or the game does and how
  this differs.
- Log through the logger `Ichor`. Messages for players start with `Ichor` and say what happens to the game.
- Documentation describes the mod as it is. History belongs in commits.
