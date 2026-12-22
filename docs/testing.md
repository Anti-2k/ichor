# Testing Ichor

How to run the game from this repository, compare the renderer with OpenGL, and measure frame rates. The scripts in
`tools` need Windows PowerShell and a JDK 25 (`JAVA_HOME`, or `-JavaHome`); comparing also needs Python with Pillow.

## Unit tests

`./gradlew test` runs without the game. Two tests do more when files are there: `ShaderPackTest` compiles every shader pack
zip in `build/testpacks/shaders`, and `GlslTest` translates the shaders of the mods in the Blightfall game directory.

## Running the game

Lich's `devlaunch` downloads the game and starts it offline. From this directory, in PowerShell (quote every `-P`):

```
.\gradlew.bat modJar
.\gradlew.bat :lich:devlaunch:runGame "-Plich.profile=lich-forge" "-Plich.mc=1.8.9" "-Plich.gameJavaHome=<JDK 25>" "-Plich.gameDir=$PWD\run\lich-forge-1.8.9" "-Plich.args=--jvm-arg -Dlich.dev.noMouseGrab=true --jvm-arg -Dlich.devMods=<path to the jar>"
```

- A setup is a profile, `lich` or `lich-forge`, with a version, `1.7.10` or `1.8.9`: four in all.
- Always pass `-Plich.gameDir`: the game directory is `run/<profile>-<mc>` here, its log `logs/latest.log` in it. Without
  it the game's files land in the Lich checkout.
- Keep other mods out of these four directories. `./gradlew installDev` copies the jar into their `mods` folders instead of
  passing `-Dlich.devMods`; don't do both, or the mod loads twice.
- `-Plich.args` is split on spaces: put values with spaces in a file (`@<file>`).
- `-Dlich.dev.noMouseGrab=true` keeps the game from taking the mouse.

## Debug properties

Passed as `-D<property>=<value>`.

| Property | |
|---|---|
| `ichor.enabled=false` | Real OpenGL, for comparison |
| `ichor.option.<key>=<value>` | Sets a video setting for this run (keys as in `config/ichor.properties`) |
| `ichor.debug.world=<save>` | Opens a singleplayer world by itself, creating it if needed (creative, cheats, seed 1) |
| `ichor.debug.commands=@<file>` | Then runs the file's lines, one every half second (see below) |
| `ichor.debug.commandsAfter=<s>` | Seconds to wait before the first command (5) |
| `ichor.debug.statsEvery=<n>` | Logs frame statistics every n frames: draws, batches, uploads, CPU time and waits; on 1.7.10 also chunk build times |
| `ichor.debug.traceFrame=<n>` | Logs every draw, clear and copy of frame n with its state |
| `ichor.debug.traceUnsupported=true` | Adds a stack trace to each report of an unsupported OpenGL function |
| `ichor.debug.dump=<dir>`, `ichor.debug.dumpEvery=<n>` | Writes every n-th frame (300) as a PNG |
| `ichor.debug.exitAfterFrames=<n>` | Quits after n frames |
| `ichor.debug.checkMesher=true` | 1.7.10: checks `CubeMesher` and the section copies against the game, and logs differences. Turn Natural Textures off for it |
| `ichor.debug.cpuSections=true` | Works chunk sections' draws out on the CPU instead of in a compute shader |
| `ichor.debug.vanillaClouds=true` | The game's clouds instead of the cached mesh |
| `ichor.debug.serialSprites=true` | Sprite images read one after the other, to compare loading times |
| `ichor.debug.dumpPrograms=<dir>` | Writes each mod GLSL program's sources, translation and SPIR-V |
| `ichor.debug.shaderPack=<name or path>` | Draws with this shader pack, whatever the screen says |
| `ichor.debug.shaderBuffer=<n>` | Shows the pack's `colortex<n>` instead of its final pass; values that aren't numbers are magenta |
| `ichor.debug.shaderPasses=<n>` | Runs only the first n deferred and composite passes: with `shaderBuffer`, finds the one that goes wrong |

### Debug commands

A line of the commands file is a chat command (cut at 100 characters) or one of these. `#` starts a comment, and
`1.7.10:` or `1.8.9:` before a line runs it on that version only.

| Command | |
|---|---|
| `scene <name>` | Starts a scene: names its screenshots, and from the second scene on resets the settings and opens a fresh world |
| `wait <s>`, `title`, `exit` | Waits; leaves for the title screen; quits |
| `screenshot`, `fps`, `trace` | As F2; logs F3's frame rate; logs every draw of the next frame |
| `look <yaw> <pitch>`, `fly`, `land`, `view <0\|1\|2>`, `f3` | Camera, flying, F5's camera, F3 |
| `option <key> <value>`, `renderDistance <chunks>` | Changes a setting |
| `video`, `click <x> <y> [button]`, `type <text>`, `scroll <rows>`, `close` | Opens Video Settings, and works the open screen (GUI coordinates; `type <back>` is Backspace) |
| `key <code> down\|up` | Holds a key (LWJGL 2 codes) |
| `use <x> <y> <z>` | Right-clicks a block's top with an empty hand |
| `resize <w> <h>`, `maximize`, `minimize`, `fullscreen`, `window` | The window; `window` logs its place and size |
| `frameLimit <auto\|focused\|unfocused\|idle\|minimized>` | What the frame limits take the window for (focused by default here) |
| `culled`, `blockEntities` | Logs what entity culling hid; logs the world's block entities |
| `repeat <ni> <nj> <command>`, `maps <n>` | Sends a command for each cell of a grid (`{i}`, `{j}`, `{n}`); makes n maps |

## Comparing with OpenGL

`tools\compare.ps1` is the main check. It builds the jar, plays a scene in a fresh world once with Vulkan and once with
OpenGL, and diffs the screenshots (`tools/diff.py`). Screenshots, diffs and logs land in
`build/compare/<scene>/<profile>-<mc>-<mode>/`.

```
tools\compare.ps1                                          # Forge 1.8.9 and 1.7.10, two games at once
tools\compare.ps1 -Setups all                              # all four setups
tools\compare.ps1 -Setups "lich 1.8.9" -Modes vk            # one setup, Vulkan only
tools\compare.ps1 -Scene compare,culling,shapes            # several scenes in one launch
tools\compare.ps1 -Scene culling -Modes vk -Label off -Extra "--jvm-arg -Dichor.option.occlusionCulling=false"
```

- A mean difference of about 0.1 to 2 per pixel is normal (clouds move); up to about 5 with F3 open.
- **The game patches run in both modes**, so this doesn't show their faults. Run the scene twice with `-Modes vk`, once with the
  option off and a `-Label`, and diff the two directories with `tools/diff.py`.
- `-ResourcePacks <zip>` turns packs on, `-GameSuffix <suffix>` uses `run/<profile>-<mc><suffix>` (a directory with OptiFine or a
  modpack), `-WorldTemplate <save>` starts from a copy of a save, `-LichDir <path>` uses another Lich checkout.
- With `powershell -File`, give lists as one argument with commas.

### Scenes

Each file in `tools/scenes` starts with what it shows and how to run it.

| Scenes | For |
|---|---|
| `compare`, `places` | The main check; rain, a resized window, the Nether and the End |
| `shapes`, `sorting`, `blocks`, `chests` | Chunk building: every block shape, translucent sorting, better grass and snow, baked chests |
| `culling`, `entities`, `entityculling`, `particles`, `distance` | What culling leaves out |
| `clouds`, `details`, `biomes`, `lights`, `phase6`, `zoom`, `animations` | Detail and quality settings |
| `hudcache`, `inventory`, `signlooks`, `settings` | HUD, GUI, signs and item frames, the settings screen |
| `framelimit`, `minimized`, `borderless` | The window. `minimized` goes last; `borderless` takes over the screen for about 30 s |
| `ctm`, `colors`, `sky`, `phase5` | Resource pack formats, with the packs that `tools/*_pack.py` write |
| `optifine`, `ctmdefault` | Resource pack features against OptiFine (`-GameSuffix -optifine -Modes gl`) |
| `shaders`, `packscreen`, `shaderids`, `shadermaps`, `shadervoxels` | Shader packs (`-Modes vk`, judged by eye) |
| `blightfall`, `bftour`, `glsl`, `voxelmap` | A modpack: needs a Blightfall game directory and a copy of its map |
| `bench`, `hud`, `move`, `signs` | Frame rates and profiles |

Vanilla's worlds and random particles differ a little between runs, and animated textures aren't in step: judge those by
eye.

## Measuring frame rates

`tools\bench.ps1` plays scenes with no frame limit, one game at a time, several runs per variant in alternating order.
`build/bench/<date>-<time>/summary.md` has the medians, the spread between runs and the machine.

```
tools\bench.ps1 -DryRun                                                     # what it would run, and how long it takes
tools\bench.ps1 -Scene bench,hud,move -Modes vk,gl
tools\bench.ps1 -Variants "on=;off=--jvm-arg -Dichor.option.faceCulling=false"
tools\bench.ps1 -Variants "new=;old=jar:<path>"                             # against a saved build
tools\bench.ps1 -Jfr                                                        # with a JFR profile of every run
```

The numbers only mean something on an idle machine, and a difference within the spread is noise. The render thread is
`main` in a profile.
