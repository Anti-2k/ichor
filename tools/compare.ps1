# Plays the same scripted scene with Ichor (Vulkan) and with real OpenGL (-Dichor.enabled=false) in each given
# devlaunch profile, and compares the screenshots pairwise (tools/diff.py). devlaunch runs from the Lich checkout the
# build uses (../lich, or -LichDir: a worktree), through the composite build; the game directories are this project's
# run\<profile>-<mc>.
#
#   tools\compare.ps1                                   # lich-forge 1.8.9 and 1.7.10, two games at once
#   tools\compare.ps1 -Setups all                       # all four: lich and lich-forge, 1.8.9 and 1.7.10 (after a change
#                                                       # to a Mixin's target, 1.8.9's ModelMesher or vanilla's HUD, and
#                                                       # before a release)
#   tools\compare.ps1 -Setups "lich 1.8.9" -Modes vk     # one profile, Vulkan only
#   tools\compare.ps1 -Scene tools\scenes\places.txt     # another scene
#   tools\compare.ps1 -Scene compare,shapes,sorting      # several scenes in one launch of the game per profile and
#                                                       # mode (a name is a file in tools\scenes; with powershell
#                                                       # -File, one argument with commas)
#   tools\compare.ps1 -Setups "lich-forge 1.8.9" -Modes gl -GameSuffix "-optifine" -ResourcePacks <zip>
#                                                       # a game directory of its own (one with OptiFine in its mods,
#                                                       # say), with a resource pack on
# Frame rates: tools\bench.ps1 (it runs this script with -Uncapped, one game at a time).
#
# The jar is built once and a copy of it tested (-Jar tests a given one, -NoBuild skips the build), so building again
# while a run goes on changes nothing. Setups run -Parallel at a time (2 by default, fewer when memory is short), each in
# a job of its own; a setup's modes share its game directory, so they run one after the other. A job's output is
# printed when it ends.
# Screenshots land in build\compare\<scene>\<profile>-<mc>-<mode>\shot-<n>.png (-OutDir: another root), the game logs
# next to them. The scenes are played one after the other in one launch (the debug command "scene" before each: it
# puts back the settings the scene before changed and opens a fresh world of its own), which saves starting the game
# for each. minimized.txt minimizes the window for good, so it goes last.
param(
    # "<profile> <mc>", or "all" for the four.
    [string[]]$Setups = @("lich-forge 1.8.9", "lich-forge 1.7.10"),
    [string[]]$Modes = @("vk", "gl"),
    [string[]]$Scene = @("$PSScriptRoot\scenes\compare.txt"),
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$LichDir = "",
    [string]$Extra = "",
    # Appended to the result directories' names, to keep runs with different -Extra apart.
    [string]$Label = "",
    # Appended to the game directory's name (run\<profile>-<mc><suffix>) and to the results': a game directory with
    # other mods in it than the four test ones, which must stay free of them.
    [string]$GameSuffix = "",
    # Resource packs (zips or folders) copied into the game directory and turned on, in this order (the last on top).
    [string[]]$ResourcePacks = @(),
    # A save copied as each scene's world before the game starts, so every run starts from the same world (a modpack's
    # map, such as Blightfall's: DebugWorld opens it as it is, so the scene's chat commands need cheats on in it).
    [string]$WorldTemplate = "",
    [switch]$Uncapped,
    # Games at once, a setup each (-Uncapped: always one).
    [int]$Parallel = 2,
    # The jar to test. Without it build\libs' jar is built (unless -NoBuild) and a copy of it tested.
    [string]$Jar = "",
    [switch]$NoBuild,
    # The results' root (default build\compare).
    [string]$OutDir = "",
    # Set for the -Parallel jobs: the profiles are installed once before they start, as devlaunch's install copies the
    # libraries into run/cache again before every game, which fails while another game holds them open.
    [switch]$SkipInstall
)
$ErrorActionPreference = "Continue"
$project = Split-Path $PSScriptRoot -Parent
# "a,b" is two setups (powershell -File passes one string).
$Setups = @($Setups | ForEach-Object { $_.Split(",") } | ForEach-Object { $_.Trim() } | Where-Object { $_ })
if ($Setups -contains "all") { $Setups = @("lich-forge 1.8.9", "lich-forge 1.7.10", "lich 1.8.9", "lich 1.7.10") }
$Modes = @($Modes | ForEach-Object { $_.Split(",") } | ForEach-Object { $_.Trim() } | Where-Object { $_ })
# The scenes, as files: a bare name is tools\scenes\<name>.txt; "a,b" is two (powershell -File passes one string).
$sceneFiles = @()
foreach ($entry in $Scene) {
    foreach ($name in $entry.Split(",")) {
        $name = $name.Trim()
        if (-not $name) { continue }
        if (-not (Test-Path $name) -and (Test-Path "$PSScriptRoot\scenes\$name.txt")) { $name = "$PSScriptRoot\scenes\$name.txt" }
        $sceneFiles += (Resolve-Path $name -ErrorAction Stop).Path
    }
}
$sceneNames = @($sceneFiles | ForEach-Object { [IO.Path]::GetFileNameWithoutExtension($_) })
# One commands file for the game (an absolute path: the game reads it from its own directory): "scene <name>" before
# each scene's lines, their "exit"s left out but the last.
# Paths made absolute here: the jobs (-Parallel) start in another directory.
if (-not $OutDir) { $OutDir = "$project\build\compare" }
elseif (-not [IO.Path]::IsPathRooted($OutDir)) { $OutDir = Join-Path (Get-Location).Path $OutDir }
New-Item -ItemType Directory -Force "$project\build\compare", $OutDir | Out-Null
$bundle = "$project\build\compare\scenes-$PID.txt"
$lines = @()
for ($s = 0; $s -lt $sceneFiles.Count; $s++) {
    $lines += "scene $($sceneNames[$s])"
    $lines += @(Get-Content $sceneFiles[$s] -Encoding UTF8 | Where-Object { $_.Trim() -ne "exit" })
}
$lines += "exit"
[IO.File]::WriteAllLines($bundle, [string[]]$lines) # UTF-8 without a byte order mark, as the game reads it
if (-not $JavaHome) { throw "Set JAVA_HOME or -JavaHome to a JDK 25" }
$env:JAVA_HOME = $JavaHome
$lichProperty = @()
if ($LichDir) {
    $LichDir = (Resolve-Path $LichDir -ErrorAction Stop).Path
    $lichProperty = @("-Plich.dir=$LichDir")
}
$ResourcePacks = @($ResourcePacks | ForEach-Object { (Resolve-Path -LiteralPath $_ -ErrorAction Stop).Path })

# The jar: a copy of the build's, so that building again during a run doesn't change what the games load.
$jarCopy = $false
if ($Jar) {
    $Jar = (Resolve-Path -LiteralPath $Jar -ErrorAction Stop).Path
} else {
    if (-not $NoBuild) {
        Push-Location $project
        .\gradlew.bat modJar @lichProperty --console=plain -q 2>&1 | Where-Object { $_ -notmatch "WARNING|SPIR-V|^Note: " }
        Pop-Location
    }
    $built = Get-ChildItem "$project\build\libs\ichor-*.jar" | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (-not $built) { throw "No jar in build\libs" }
    New-Item -ItemType Directory -Force "$project\build\compare\jars" | Out-Null
    $Jar = "$project\build\compare\jars\ichor-$PID.jar"
    Copy-Item $built.FullName $Jar
    $jarCopy = $true
}

# Several setups at once: each in a job running this script for that setup alone, with the same jar.
if ($Uncapped) { $Parallel = 1 }
if ($Parallel -gt 1 -and $Setups.Count -gt 1) {
    # About 3 GB a game (-Xmx2G and the JVM's own) and its Gradle client.
    $freeGb = (Get-CimInstance Win32_OperatingSystem).FreePhysicalMemory / 1MB
    $fit = [Math]::Max(1, [Math]::Floor($freeGb / 3))
    if ($fit -lt $Parallel) {
        "{0:N1} GB of memory free: {1} game(s) at once" -f $freeGb, $fit
        $Parallel = $fit
    }
}
if ($Parallel -gt 1 -and $Setups.Count -gt 1) {
    Push-Location $project
    foreach ($mc in @($Setups | ForEach-Object { $_.Split(" ")[1] } | Select-Object -Unique)) {
        .\gradlew.bat ":lich:installer:installDevProfile_$($mc.Replace('.', '_'))" @lichProperty --console=plain -q 2>&1 |
            Where-Object { $_ -notmatch "WARNING|^Note: " }
    }
    Pop-Location
    $common = @{ Modes = $Modes; Scene = $sceneFiles; JavaHome = $JavaHome; LichDir = $LichDir; Extra = $Extra;
        Label = $Label; GameSuffix = $GameSuffix; ResourcePacks = $ResourcePacks; Parallel = 1; Jar = $Jar; OutDir = $OutDir;
        SkipInstall = $true }
    $jobs = @()
    $next = 0
    while ($next -lt $Setups.Count -or $jobs.Count -gt 0) {
        while ($next -lt $Setups.Count -and $jobs.Count -lt $Parallel) {
            # Not two Gradle starts at once.
            if ($next -gt 0) { Start-Sleep -Seconds 10 }
            $params = $common.Clone()
            $params.Setups = @($Setups[$next])
            "===== started $($Setups[$next])"
            $jobs += Start-Job -Name $Setups[$next] -ArgumentList $PSCommandPath, $params -ScriptBlock {
                param($script, $params)
                & $script @params
            }
            $next++
        }
        $done = Wait-Job -Job $jobs -Any
        "===== finished $($done.Name)"
        Receive-Job $done
        Remove-Job $done
        $jobs = @($jobs | Where-Object { $_.Id -ne $done.Id })
    }
    if ($jarCopy) { Remove-Item $Jar -ErrorAction SilentlyContinue }
    Remove-Item $bundle -ErrorAction SilentlyContinue
    return
}

# Options both runs need, whatever the profile had: the test window never has focus, and a game that pauses on lost
# focus sits in its pause menu; sound is off so test runs stay quiet; the window is never fullscreen, which would take
# over the screen of whoever uses the desktop (a modpack's options.txt may have it on). The frame rate is the game's default (120, vsync)
# unless -Uncapped (260 is the slider's "Unlimited").
function Set-TestOptions([string]$game) {
    $file = "$game\options.txt"
    $wanted = [ordered]@{ "pauseOnLostFocus" = "false"; "soundCategory_master" = "0.0"; "fullscreen" = "false";
        "maxFps" = $(if ($Uncapped) { "260" } else { "120" }); "enableVsync" = $(if ($Uncapped) { "false" } else { "true" }) }
    # No packs but the game's own unless given (a pack from an earlier run would stay on otherwise).
    $wanted["resourcePacks"] = "[]"
    if ($ResourcePacks.Count -gt 0) {
        $packDir = "$game\resourcepacks"
        New-Item -ItemType Directory -Force $packDir | Out-Null
        $names = @()
        foreach ($pack in $ResourcePacks) {
            $item = Get-Item -LiteralPath $pack -ErrorAction Stop
            Copy-Item -LiteralPath $item.FullName -Destination $packDir -Recurse -Force
            $names += '"' + $item.Name + '"'
        }
        # The game lists the top pack first.
        [array]::Reverse($names)
        $wanted["resourcePacks"] = "[" + ($names -join ",") + "]"
    }
    $lines = @()
    if (Test-Path $file) { $lines = @(Get-Content $file | Where-Object { $wanted.Keys -notcontains $_.Split(":")[0] }) }
    foreach ($key in $wanted.Keys) { $lines += "${key}:$($wanted[$key])" }
    New-Item -ItemType Directory -Force $game | Out-Null
    Set-Content -Path $file -Value $lines -Encoding ascii
}

foreach ($setup in $Setups) {
    $prof, $mc = $setup.Split(" ")
    $game = "$project\run\$prof-$mc$GameSuffix"
    foreach ($mode in $Modes) {
        Remove-Item -Recurse -Force "$game\screenshots" -ErrorAction SilentlyContinue
        Get-ChildItem "$game\saves" -Directory -Filter "ichor-test*" -ErrorAction SilentlyContinue | Remove-Item -Recurse -Force
        if ($WorldTemplate) {
            # The first scene's world is ichor-test, each later one's ichor-test-<scene> (DebugWorld).
            for ($s = 0; $s -lt $sceneNames.Count; $s++) {
                $world = if ($s -eq 0) { "$game\saves\ichor-test" } else { "$game\saves\ichor-test-$($sceneNames[$s])" }
                New-Item -ItemType Directory -Force $world | Out-Null
                Copy-Item -Path "$WorldTemplate\*" -Destination $world -Recurse -Force
            }
        }
        Set-TestOptions $game
        Remove-Item "$game\logs\latest.log" -ErrorAction SilentlyContinue
        $gameArgs = "--jvm-arg -Dlich.dev.noMouseGrab=true --jvm-arg -Dlich.devMods=$Jar " +
                "--jvm-arg -Dichor.debug.world=ichor-test --jvm-arg -Dichor.debug.commands=@$bundle " +
                "--jvm-arg -Dichor.debug.statsEvery=600 $Extra"
        if ($mode -eq "gl") { $gameArgs += " --jvm-arg -Dichor.enabled=false" }
        "===== $prof $mc $mode ($($sceneNames -join ', '))"
        Push-Location $project
        $skip = @()
        if ($SkipInstall) { $skip = @("-x", ":lich:installer:installDevProfile") }
        .\gradlew.bat :lich:devlaunch:runGame @lichProperty @skip "-Plich.profile=$prof" "-Plich.mc=$mc" "-Plich.gameJavaHome=$JavaHome" "-Plich.gameDir=$game" "-Plich.args=$gameArgs" --console=plain 2>&1 |
            Select-String "Game exited|FAILED" | ForEach-Object { $_.Line }
        Pop-Location
        $log = "$game\logs\latest.log"
        foreach ($name in $sceneNames) {
            $dir = "$OutDir\$name\$prof-$mc$GameSuffix-$mode$Label"
            Remove-Item -Recurse -Force $dir -ErrorAction SilentlyContinue
            New-Item -ItemType Directory $dir | Out-Null
            $i = 0
            Get-ChildItem "$game\screenshots" -Filter "$name-*.png" -ErrorAction SilentlyContinue | Sort-Object Name |
                ForEach-Object { $i++; Copy-Item $_.FullName "$dir\shot-$i.png" }
            Copy-Item $log "$dir\latest.log" -ErrorAction SilentlyContinue
            "${name}: $i screenshots"
        }
        Get-Content $log -ErrorAction SilentlyContinue |
            Select-String "Ichor: the game|Ichor is off|doesn't support|can't use|isn't drawn|Exception|frame stats" |
            Select-Object -First 15 | ForEach-Object { $_.Line.Substring(0, [Math]::Min(240, $_.Line.Length)) }
        Get-Content $log -ErrorAction SilentlyContinue | Select-String "Ichor: fps|Ichor: scene" | ForEach-Object { $_.Line }
    }
    if ($Modes -contains "vk" -and $Modes -contains "gl" -and -not $Uncapped) {
        foreach ($name in $sceneNames) {
            $out = "$OutDir\$name"
            python -I "$PSScriptRoot\diff.py" "$out\$prof-$mc$GameSuffix-vk$Label" "$out\$prof-$mc$GameSuffix-gl$Label"
        }
    }
}
if ($jarCopy) { Remove-Item $Jar -ErrorAction SilentlyContinue }
Remove-Item $bundle -ErrorAction SilentlyContinue
