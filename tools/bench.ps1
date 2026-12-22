# Frame rates, measured the same way every time. Each run (-Runs, 3 by default) launches every setup with every variant
# (-Variants: builds or settings to compare), in an order that alternates from run to run so that drift (heat,
# background work) falls on all of them alike. The game plays the scenes (bench.txt by default) with no vsync and no
# frame limit, one game at a time (tools\compare.ps1 -Uncapped), and the logs are read: F3's frame counter (the "fps"
# debug command) and, with Vulkan, the renderer's frame statistics from the first counter reading on.
# Results: build\bench\<date>-<time>[-<name>]\summary.md (per scene, setup and variant the median of the runs, their
# spread, each variant against the first), runs.csv (every run), machine.txt, and the raw logs.
#
# The numbers are only worth something on an idle machine: it won't start while another game runs (-Force starts
# anyway), and it pings (notify.ps1) when it starts and when it's done, so the PC can be left alone in between.
#
#   tools\bench.ps1                                        # bench.txt on lich-forge 1.8.9 and 1.7.10, Vulkan, 3 runs
#   tools\bench.ps1 -Scene bench,hud,move -Name phase5     # several scenes in each launch
#   tools\bench.ps1 -Variants "on=;off=--jvm-arg -Dichor.option.occlusionCulling=false"
#   tools\bench.ps1 -Variants "new=;old=jar:build\bench\old.jar"   # this build against a saved jar
#   tools\bench.ps1 -Modes vk,gl                           # against OpenGL too
#   tools\bench.ps1 -Jfr                                   # a JFR profile of every run (costs a few % of the frame
#                                                          # rate: don't compare with runs without)
#   tools\bench.ps1 -DryRun                                # the plan and how long it takes, nothing launched
#   tools\bench.ps1 -Summarize build\bench\<dir>           # the summary again from a results directory
# With powershell -File (one string per argument): commas between setups, modes and scenes, ';' between variants.
param(
    # "<profile> <mc>", or "all" for the four.
    [string[]]$Setups = @("lich-forge 1.8.9", "lich-forge 1.7.10"),
    [string[]]$Scene = @("bench"),
    # "<label>=[jar:<path> ]<jvm args>": the first is what the others are measured against. No jar: this build.
    [string[]]$Variants = @("base="),
    [int]$Runs = 3,
    [string[]]$Modes = @("vk"),
    # Appended to the results directory's name.
    [string]$Name = "",
    # Game arguments for every variant (as compare.ps1's -Extra).
    [string]$Extra = "",
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$LichDir = "",
    # As compare.ps1's: another game directory (run\<profile>-<mc><suffix>), resource packs, a world template.
    [string]$GameSuffix = "",
    [string[]]$ResourcePacks = @(),
    [string]$WorldTemplate = "",
    [switch]$Jfr,
    [switch]$NoBuild,
    [switch]$Force,
    [switch]$DryRun,
    [switch]$NoPing,
    [string]$Summarize = "",
    [string]$Notify = "$env:USERPROFILE\.claude\tools\notify.ps1"
)
$ErrorActionPreference = "Continue"
$project = Split-Path $PSScriptRoot -Parent

function Split-List([string[]]$values, [string]$separator) {
    @($values | ForEach-Object { $_.Split($separator) } | ForEach-Object { $_.Trim() } | Where-Object { $_ })
}

function Get-Median([double[]]$values) {
    $sorted = @($values | Where-Object { -not [double]::IsNaN($_) } | Sort-Object)
    if ($sorted.Count -eq 0) { return [double]::NaN }
    $n = $sorted.Count
    if ($n % 2 -eq 1) { return $sorted[[int](($n - 1) / 2)] }
    return ($sorted[[int]($n / 2 - 1)] + $sorted[[int]($n / 2)]) / 2
}

function Format-Number([double]$value, [string]$format) {
    if ([double]::IsNaN($value)) { return "-" }
    return $value.ToString($format, [Globalization.CultureInfo]::InvariantCulture)
}

# Per scene of a game log: F3's counter readings and, from the first reading on (the scenes wait for the chunks
# before it), the renderer's frame statistics; the last builder thread time per section.
function Read-GameLog([string]$path) {
    $scenes = [ordered]@{}
    $s = $null
    foreach ($line in [IO.File]::ReadLines($path)) {
        if ($line -match 'Ichor: scene (\S+)') {
            $s = @{ Fps = New-Object System.Collections.Generic.List[double]; Cpu = New-Object System.Collections.Generic.List[double];
                Frame = New-Object System.Collections.Generic.List[double]; Over = 0; Build = [double]::NaN }
            $scenes[$Matches[1]] = $s
        } elseif ($null -eq $s) {
        } elseif ($line -match 'Ichor: fps: (\d+) fps') {
            $s.Fps.Add([double]$Matches[1])
        } elseif ($s.Fps.Count -gt 0 -and $line -match 'per frame ([\d.]+) ms: ([\d.]+) ms on the CPU.*, (\d+) over 20 ms') {
            $s.Frame.Add([double]$Matches[1])
            $s.Cpu.Add([double]$Matches[2])
            $s.Over += [int]$Matches[3]
        } elseif ($line -match 'chunk builds: \d+ sections, ([\d.]+) ms each') {
            $s.Build = [double]$Matches[1]
        }
    }
    $scenes
}

# Reads <out>\raw\<variant>-r<run>\<scene>\<profile>-<mc>-<mode>\latest.log (each scene's directory has the same log),
# writes runs.csv and summary.md, and returns a one-line headline.
function Write-Summary([string]$out) {
    $rows = New-Object System.Collections.Generic.List[object]
    foreach ($runDir in Get-ChildItem "$out\raw" -Directory -ErrorAction SilentlyContinue) {
        if ($runDir.Name -notmatch '^(.+)-r(\d+)$') { continue }
        $label = $Matches[1]
        $run = [int]$Matches[2]
        $seen = @{}
        foreach ($log in Get-ChildItem $runDir.FullName -Recurse -Filter latest.log) {
            $setupDir = $log.Directory.Name
            if ($seen.ContainsKey($setupDir)) { continue }
            $seen[$setupDir] = $true
            if ($setupDir -notmatch '^(.+?)-(\d+\.\d+(?:\.\d+)?)(-.+)?-(vk|gl)$') { continue }
            $setup = "$($Matches[1]) $($Matches[2])$($Matches[3])"
            $mode = $Matches[4]
            $parsed = Read-GameLog $log.FullName
            foreach ($sceneName in $parsed.Keys) {
                $p = $parsed[$sceneName]
                $rows.Add([pscustomobject]@{ Scene = $sceneName; Setup = $setup; Mode = $mode; Variant = $label; Run = $run;
                    Fps = (Get-Median $p.Fps.ToArray()); Samples = $p.Fps.Count; CpuMs = (Get-Median $p.Cpu.ToArray());
                    FrameMs = (Get-Median $p.Frame.ToArray()); Over20ms = $p.Over; BuildMs = $p.Build })
            }
        }
    }
    $rows | Sort-Object Scene, Setup, Mode, Variant, Run | Export-Csv "$out\runs.csv" -NoTypeInformation

    $order = @()
    if (Test-Path "$out\variants.txt") { $order = @(Get-Content "$out\variants.txt" | Where-Object { $_ }) }
    foreach ($v in ($rows | ForEach-Object { $_.Variant } | Select-Object -Unique)) { if ($order -notcontains $v) { $order += $v } }

    $md = @("# Frame rates: $(Split-Path $out -Leaf)", "")
    if (Test-Path "$out\params.txt") { $md += @(Get-Content "$out\params.txt" | ForEach-Object { "    $_" }); $md += "" }
    if (Test-Path "$out\machine.txt") { $md += @(Get-Content "$out\machine.txt" | ForEach-Object { "- $_" }); $md += "" }
    $md += "| scene | setup | mode | variant | fps | runs | spread | vs first | CPU ms/frame | frames > 20 ms | build ms/section |"
    $md += "|---|---|---|---|---:|---:|---:|---:|---:|---:|---:|"
    $headline = @()
    $firstScene = ($rows | Select-Object -First 1).Scene
    foreach ($group in ($rows | Group-Object Scene, Setup, Mode)) {
        $first = $group.Group[0]
        $base = $null
        $parts = @()
        foreach ($label in $order) {
            $all = @($group.Group | Where-Object { $_.Variant -eq $label })
            if ($all.Count -eq 0) { continue }
            $ok = @($all | Where-Object { $_.Samples -gt 0 })
            if ($ok.Count -eq 0) {
                $md += "| $($first.Scene) | $($first.Setup) | $($first.Mode) | $label | no readings | 0 | | | | | |"
                continue
            }
            $fps = @($ok | ForEach-Object { $_.Fps })
            $median = Get-Median $fps
            $spread = 0.0
            if ($median -gt 0) { $spread = (($fps | Measure-Object -Maximum).Maximum - ($fps | Measure-Object -Minimum).Minimum) / $median * 100 }
            $vs = ""
            if ($null -eq $base) {
                $base = @{ Median = $median; Spread = $spread }
            } elseif ($base.Median -gt 0) {
                $d = ($median / $base.Median - 1) * 100
                $vs = (Format-Number $d "+0.0;-0.0") + "%"
                if ([Math]::Abs($d) -le [Math]::Max($spread, $base.Spread)) { $vs += " (noise)" }
            }
            $cpu = Get-Median @($ok | ForEach-Object { $_.CpuMs })
            $over = Get-Median @($ok | ForEach-Object { [double]$_.Over20ms })
            $build = Get-Median @($ok | ForEach-Object { $_.BuildMs })
            $runsText = "$($ok.Count)"
            if ($ok.Count -lt $all.Count) { $runsText += " of $($all.Count)" }
            $md += "| $($first.Scene) | $($first.Setup) | $($first.Mode) | $label | $(Format-Number $median '0') | $runsText | $(Format-Number $spread '0')% | $vs | $(Format-Number $cpu '0.000') | $(Format-Number $over '0') | $(Format-Number $build '0.000') |"
            $part = "$label $(Format-Number $median '0')"
            if ($vs) { $part += " ($($vs -replace ' \(noise\)', ', noise'))" }
            $parts += $part
        }
        if ($first.Scene -eq $firstScene) {
            $short = ($first.Setup -replace '^lich-forge ', 'forge ' -replace '^lich ', '')
            if ($first.Mode -ne "vk") { $short += " $($first.Mode)" }
            $headline += "$($short): $($parts -join ', ')"
        }
    }
    $md += ""
    $md += "fps: the median of the runs' medians of F3's counter. spread: (highest - lowest) / median of the runs. vs first:"
    $md += "against the first variant; (noise) when within the larger of the two spreads. CPU ms/frame, frames > 20 ms (a"
    $md += "run's sum) and build ms/section (a builder thread's) are Vulkan's statistics, medians of the runs."
    if (Test-Path "$out\warnings.txt") { $md += ""; $md += "Warnings:"; $md += @(Get-Content "$out\warnings.txt" | ForEach-Object { "- $_" }) }
    Set-Content -Path "$out\summary.md" -Value $md -Encoding ascii
    return "$firstScene " + ($headline -join "; ")
}

function Send-Ping([string]$message) {
    if ($NoPing) { return }
    if ($message.Length -gt 190) { $message = $message.Substring(0, 187) + "..." }
    if (Test-Path $Notify) { & powershell -NoProfile -ExecutionPolicy Bypass -File $Notify -Title "Ichor bench" -Message $message }
    else { [Console]::Beep(880, 400) }
}

# Games running besides this one's (devlaunch's, or a launcher's): they'd take CPU and GPU time from it.
function Get-OtherGames {
    @(Get-CimInstance Win32_Process -Filter "Name='java.exe' OR Name='javaw.exe'" -ErrorAction SilentlyContinue |
        Where-Object { $_.CommandLine -match 'dev\.lich\.(boot|devlaunch)\.Main|net\.minecraft|moonsworth|lunarclient' })
}

if ($Summarize) {
    $dir = (Resolve-Path $Summarize -ErrorAction Stop).Path
    $headline = Write-Summary $dir
    Get-Content "$dir\summary.md"
    ""
    "headline: $headline"
    return
}

$Setups = Split-List $Setups ","
if ($Setups -contains "all") { $Setups = @("lich-forge 1.8.9", "lich-forge 1.7.10", "lich 1.8.9", "lich 1.7.10") }
$Modes = Split-List $Modes ","
$sceneFiles = @()
foreach ($entry in (Split-List $Scene ",")) {
    $file = $entry
    if (-not (Test-Path $file) -and (Test-Path "$PSScriptRoot\scenes\$entry.txt")) { $file = "$PSScriptRoot\scenes\$entry.txt" }
    $sceneFiles += (Resolve-Path $file -ErrorAction Stop).Path
}
$variantList = @()
foreach ($spec in (Split-List $Variants ";")) {
    $eq = $spec.IndexOf("=")
    if ($eq -lt 0) { $label = $spec; $rest = "" } else { $label = $spec.Substring(0, $eq).Trim(); $rest = $spec.Substring($eq + 1).Trim() }
    if ($label -notmatch '^[A-Za-z0-9_.]+$') { throw "Variant label '$label': letters, digits, '_' and '.' only" }
    $variantJar = ""
    if ($rest -match '^jar:(\S+)\s*(.*)$') { $variantJar = (Resolve-Path -LiteralPath $Matches[1] -ErrorAction Stop).Path; $rest = $Matches[2] }
    $variantList += [pscustomobject]@{ Label = $label; Jar = $variantJar; Extra = $rest }
}
if ($variantList.Count -eq 0) { throw "No variants" }

# How long: a launch is about 50 s to a loaded world, then each scene's lines (0.5 s apart) and waits, and about 10 s
# for each scene's fresh world after the first.
$sceneSeconds = 0
foreach ($file in $sceneFiles) {
    foreach ($line in Get-Content $file) {
        $line = $line.Trim()
        if (-not $line -or $line.StartsWith("#")) { continue }
        $sceneSeconds += 0.5
        if ($line -match '^wait\s+([\d.]+)') { $sceneSeconds += [double]$Matches[1] }
    }
}
$launchSeconds = 50 + $sceneSeconds + 10 * ($sceneFiles.Count - 1)
$launches = $Runs * $Setups.Count * $Modes.Count * $variantList.Count
$minutes = [Math]::Ceiling($launches * $launchSeconds / 60)
$sceneNames = @($sceneFiles | ForEach-Object { [IO.Path]::GetFileNameWithoutExtension($_) })
"Plan: $launches launches ($Runs runs x $($Setups.Count) setups x $($Modes.Count) modes x $($variantList.Count) variants), about $minutes min"
"  scenes: $($sceneNames -join ', ');  setups: $($Setups -join ', ');  modes: $($Modes -join ', ')"
foreach ($v in $variantList) { "  variant $($v.Label): jar $(if ($v.Jar) { $v.Jar } else { '(this build)' }), args '$($v.Extra)'" }
if ($DryRun) { return }

if (-not $JavaHome) { throw "Set JAVA_HOME or -JavaHome to a JDK 25" }
$env:JAVA_HOME = $JavaHome
$others = Get-OtherGames
if ($others.Count -gt 0 -and -not $Force) {
    throw "Another game is running (pid $(($others | ForEach-Object { $_.ProcessId }) -join ', ')): frame rates need an idle machine. -Force starts anyway."
}

$stamp = Get-Date -Format "yyyy-MM-dd-HHmm"
$out = "$project\build\bench\$stamp"
if ($Name) { $out += "-$Name" }
New-Item -ItemType Directory -Force "$out\jars", "$out\raw" | Out-Null
if ($LichDir) { $LichDir = (Resolve-Path $LichDir -ErrorAction Stop).Path }

# The jars, kept with the results.
$mainJar = $null
if ($variantList | Where-Object { -not $_.Jar }) {
    if (-not $NoBuild) {
        $lichProperty = @()
        if ($LichDir) { $lichProperty = @("-Plich.dir=$LichDir") }
        Push-Location $project
        .\gradlew.bat modJar @lichProperty --console=plain -q 2>&1 | Where-Object { $_ -notmatch "WARNING|SPIR-V|^Note: " }
        Pop-Location
    }
    $built = Get-ChildItem "$project\build\libs\ichor-*.jar" | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (-not $built) { throw "No jar in build\libs" }
    $mainJar = "$out\jars\build.jar"
    Copy-Item $built.FullName $mainJar
}
foreach ($v in $variantList) {
    if ($v.Jar) { Copy-Item $v.Jar "$out\jars\$($v.Label).jar"; $v.Jar = "$out\jars\$($v.Label).jar" } else { $v.Jar = $mainJar }
}

# What was measured, on what.
$commit = (git -C $project rev-parse --short HEAD 2>$null)
if (git -C $project status --porcelain 2>$null) { $commit += " with uncommitted changes" }
$plan = (powercfg /getactivescheme) -replace '^.*\((.*)\)\s*$', '$1'
@(
    "date: $(Get-Date -Format 'yyyy-MM-dd HH:mm')",
    "commit: $commit",
    "CPU: $((Get-CimInstance Win32_Processor | Select-Object -First 1).Name.Trim())",
    "GPU: $((Get-CimInstance Win32_VideoController | ForEach-Object { "$($_.Name) (driver $($_.DriverVersion))" }) -join ', ')",
    "memory: $([Math]::Round((Get-CimInstance Win32_ComputerSystem).TotalPhysicalMemory / 1GB)) GB",
    "power plan: $plan",
    "OS: $((Get-CimInstance Win32_OperatingSystem).Caption)"
) | Set-Content "$out\machine.txt" -Encoding ascii
$jfrNote = ""
if ($Jfr) { $jfrNote = " (with JFR)" }
@(
    "scenes: $($sceneNames -join ', ')",
    "setups: $($Setups -join ', '); modes: $($Modes -join ', '); runs: $Runs",
    "extra: $Extra$jfrNote"
) + @($variantList | ForEach-Object { "variant $($_.Label): $(Split-Path $_.Jar -Leaf) $($_.Extra)" }) | Set-Content "$out\params.txt" -Encoding ascii
$variantList | ForEach-Object { $_.Label } | Set-Content "$out\variants.txt" -Encoding ascii

Send-Ping "Perf run started: $launches games, about $minutes min. Please keep the PC idle until the done ping."
$started = Get-Date
$launch = 0
for ($run = 1; $run -le $Runs; $run++) {
    # A B C, then C B A, ...: each variant's average place in the order is the same.
    $order = @($variantList)
    if ($run % 2 -eq 0) { [array]::Reverse($order) }
    foreach ($setup in $Setups) {
        foreach ($mode in $Modes) {
            foreach ($v in $order) {
                $launch++
                $prof, $mc = $setup.Split(" ")
                "===== $launch/$launches  run $run  $setup $mode  $($v.Label)"
                $busy = Get-OtherGames
                if ($busy.Count -gt 0) { "run $run $setup $mode $($v.Label): another game was running (pid $(($busy | ForEach-Object { $_.ProcessId }) -join ', '))" | Add-Content "$out\warnings.txt" }
                $gameArgs = "$Extra $($v.Extra)".Trim()
                if ($Jfr) {
                    New-Item -ItemType Directory -Force "$out\jfr" | Out-Null
                    $gameArgs += " --jvm-arg -XX:StartFlightRecording=filename=$out\jfr\$($v.Label)-$prof-$mc-$mode-r$run.jfr,settings=profile" +
                        " --jvm-arg -XX:+UnlockDiagnosticVMOptions --jvm-arg -XX:+DebugNonSafepoints"
                }
                $runDir = "$out\raw\$($v.Label)-r$run"
                $compareArgs = @{ Setups = @($setup); Modes = @($mode); Scene = $sceneFiles; Uncapped = $true; Parallel = 1;
                    Jar = $v.Jar; Extra = $gameArgs.Trim(); OutDir = $runDir; JavaHome = $JavaHome; LichDir = $LichDir;
                    GameSuffix = $GameSuffix; ResourcePacks = $ResourcePacks; WorldTemplate = $WorldTemplate }
                & "$PSScriptRoot\compare.ps1" @compareArgs | ForEach-Object { "  $_" }
                $log = Get-ChildItem $runDir -Recurse -Filter latest.log -ErrorAction SilentlyContinue |
                    Where-Object { $_.Directory.Name -eq "$prof-$mc$GameSuffix-$mode" } | Select-Object -First 1
                if (-not $log -or -not (Select-String -Path $log.FullName -Pattern 'Ichor: fps:' -Quiet)) {
                    "run $run $setup $mode $($v.Label): no frame rate in the log (the game failed?)" | Add-Content "$out\warnings.txt"
                }
            }
        }
    }
}
$took = [Math]::Round(((Get-Date) - $started).TotalMinutes)
""
$headline = Write-Summary $out
Get-Content "$out\summary.md" | Select-Object -Skip 2
""
"Results: $out\summary.md ($took min)"
$warnings = 0
if (Test-Path "$out\warnings.txt") { $warnings = @(Get-Content "$out\warnings.txt").Count }
$prefix = "Perf run done ($took min"
if ($warnings -gt 0) { $prefix += ", $warnings warnings" }
Send-Ping "$prefix): $headline"
