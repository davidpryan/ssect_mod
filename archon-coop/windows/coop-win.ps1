# coop-win.ps1: set up the Archon co-op stack on a Windows PC. The Windows side of
# archon-coop/mac/coop-mac.sh: the same launch flags, the same seed, the same classpath entry, so a
# Mac host and a Windows guest (or the other way round) connect. Start it through coop-win.bat.
#
# It installs from a pack the host made with "coop-mac.sh pack": the host's own mod folders, exactly
# as they run on the host, so the two mod lists match without building anything on this PC.
#
# Keep this file plain ASCII: Windows PowerShell 5.1 reads a file without a byte order mark in the
# PC's own code page, and any other character would be read wrong.

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$Script:Usage = @'
Starsector co-op setup for Windows (Starsector 0.98.5a-RC9)

The short way: double-click coop-win.bat. It asks whether you host or join, the host's address and
the password, then installs the mods, sets everything up and offers to start the game.

From a Command Prompt in the pack's folder:
  coop-win.bat setup guest ADDRESS    install the pack's mods, then join the host at ADDRESS:7777
  coop-win.bat setup host             install the pack's mods, then host on port 7777
  coop-win.bat launch                 start Starsector
  coop-win.bat logs                   zip the log and recordings onto the Desktop, to send back

Every command:
  check                       show what the script finds, change nothing
  install                     copy the pack's mods into the game, tick exactly the host's mod list,
                              and put coop-forks.jar first on the game's classpath (vmparams)
  setup host|guest [ADDRESS]  install, then role. Add --password PW and --name NAME to set those too
  enable                      tick the host's mod list again, without copying anything
  role host|guest|off [ADDRESS]   host on 7777, join ADDRESS:7777, or neither (normal play).
                              The role keeps this PC's sector seed, else takes the pack's, else
                              rolls a fresh one
  seed show|new|MN-DIGITS     the sector seed a New Game uses; host and guest need the same one.
                              new rolls a fresh one (the host, before a new campaign) and prints the
                              line to run on the other computer; MN-DIGITS takes the partner's
  password PASSWORD|off [NAME]    the session password (the same on both PCs), and your player name
  name NAME                   your player name only
  address                     this PC's addresses, to give your partner when you host
  launch                      start Starsector (then press Play in its launcher)
  logs                        collect the log, recordings and settings into one zip on the Desktop
  bridge on|off [PORT]        the mod's in-game test bridge (127.0.0.1 only, fresh random token,
                              test verbs only). Only useful when the test runner runs on this PC
  stream low|medium|high|off|default [thread] [pbo]   battle stream quality on this PC
  undo                        take the co-op edits out of vmparams and put your old mod list back
  help                        this list

Options, anywhere on the line:
  --game FOLDER        the Starsector folder (the one with starsector.exe); found by itself otherwise
  --pack FOLDER|ZIP    the unzipped pack (default: the folder this script is in), or the zip itself
  --launch-file FILE   a .bat that starts the game instead of vmparams (modded Java setups)

Quit Starsector before install, setup, role, seed, password, bridge, stream or undo.
'@

# The same values as coop-mac.sh. Change them there and here together.
$Script:GamePort = '7777'
$Script:ForksEntry = '..\mods\coop\jars\coop-forks.jar'
$Script:Latin1 = [System.Text.Encoding]::GetEncoding(28591)

$Script:Root = $null
$Script:Core = $null
$Script:Mods = $null
$Script:Launch = $null
$Script:JavaExe = $null
$Script:Common = $null
$Script:State = $null
$Script:PackDir = $null
$Script:PackInfo = $null
$Script:Words = New-Object System.Collections.Generic.List[string]
$Script:Opt = @{ game = $env:COOP_GAME; pack = $env:COOP_PACK; launch = $null; password = $null;
                 name = $null; pause = $false }

# ---- small helpers ------------------------------------------------------------------------------

function Say([string]$text) { Write-Host $text }

function Stop-Coop([string]$text) {
    $ex = New-Object System.Exception $text
    $ex.Data['coop'] = $true
    throw $ex
}

function Write-TextFile([string]$path, [string]$text) {
    [System.IO.File]::WriteAllText($path, $text, (New-Object System.Text.UTF8Encoding $false))
}

# A native program's output as plain strings. Windows PowerShell 5.1 turns anything a program
# writes to stderr into an error, and with ErrorActionPreference Stop that ends the script; java
# -version writes its answer to stderr.
function Invoke-Native([string]$exe, [string[]]$argv) {
    $old = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $out = @(& $exe @argv 2>&1 | ForEach-Object { [string]$_ })
    } finally {
        $ErrorActionPreference = $old
    }
    return $out
}

function Test-AccessDenied($err) {
    $e = $err.Exception
    while ($null -ne $e) {
        if ($e -is [System.UnauthorizedAccessException]) { return $true }
        $e = $e.InnerException
    }
    return $false
}

function Test-IsAdmin {
    try {
        $id = [System.Security.Principal.WindowsIdentity]::GetCurrent()
        $principal = New-Object System.Security.Principal.WindowsPrincipal $id
        return $principal.IsInRole([System.Security.Principal.WindowsBuiltInRole]::Administrator)
    } catch {
        return $false
    }
}

# One argument for a Windows command line, quoted the way CommandLineToArgvW reads it back.
function Get-QuotedArg([string]$a) {
    if ($a -eq '') { return '""' }
    if ($a -notmatch '[\s"]') { return $a }
    $q = $a -replace '(\\*)"', '$1$1\"'
    $q = $q -replace '(\\+)$', '$1$1'
    return '"' + $q + '"'
}

function ConvertTo-JsonString([string]$s) {
    $sb = New-Object System.Text.StringBuilder
    [void]$sb.Append('"')
    foreach ($ch in $s.ToCharArray()) {
        $code = [int]$ch
        if ($code -eq 34) { [void]$sb.Append('\"') }
        elseif ($code -eq 92) { [void]$sb.Append('\\') }
        elseif ($code -lt 32 -or $code -gt 126) { [void]$sb.Append(('\u{0:x4}' -f $code)) }
        else { [void]$sb.Append($ch) }
    }
    [void]$sb.Append('"')
    return $sb.ToString()
}

function ConvertTo-JsonValue($v) {
    if ($null -eq $v) { return 'null' }
    if ($v -is [bool]) { if ($v) { return 'true' } else { return 'false' } }
    if ($v -is [string]) { return (ConvertTo-JsonString $v) }
    if ($v -is [int] -or $v -is [long] -or $v -is [double] -or $v -is [decimal] -or $v -is [single]) {
        return [System.Convert]::ToString($v, [System.Globalization.CultureInfo]::InvariantCulture)
    }
    return ($v | ConvertTo-Json -Compress -Depth 20)
}

# ---- arguments ----------------------------------------------------------------------------------

function Read-Arguments([object[]]$list) {
    for ($i = 0; $i -lt $list.Count; $i++) {
        $a = [string]$list[$i]
        if ($a -match '^(--?|/)(game|pack|launch-file|password|name)$') {
            $key = $Matches[2]
            if ($i + 1 -ge $list.Count) { Stop-Coop "$a needs a value after it" }
            $i++
            $value = ([string]$list[$i]).Trim().Trim('"')
            if ($key -eq 'launch-file') { $key = 'launch' }
            $Script:Opt[$key] = $value
        } elseif ($a -match '^(--?|/)pause$') {
            $Script:Opt['pause'] = $true
        } elseif ($a -match '^(--?|/)(h|help|\?)$') {
            $Script:Words.Add('help')
        } else {
            $Script:Words.Add($a)
        }
    }
}

# ---- where the game is --------------------------------------------------------------------------

function Test-GameRoot([string]$p) {
    if ([string]::IsNullOrWhiteSpace($p)) { return $false }
    foreach ($n in @('starsector.exe', 'vmparams', 'starsector-core')) {
        if (-not (Test-Path -LiteralPath (Join-Path $p $n))) { return $false }
    }
    return $true
}

function Get-GameCandidates {
    $c = New-Object System.Collections.Generic.List[string]
    # The pack unzipped inside the game folder, or one folder further down.
    $here = $PSScriptRoot
    for ($k = 0; $k -lt 2 -and $here; $k++) {
        $here = Split-Path -Parent $here
        if ($here) { $c.Add($here) }
    }
    foreach ($pf in @(${env:ProgramFiles(x86)}, $env:ProgramFiles)) {
        if ($pf) { $c.Add((Join-Path $pf 'Fractal Softworks\Starsector')) }
    }
    $keys = @('HKLM:\SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall\*',
              'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\*',
              'HKCU:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\*')
    foreach ($k in $keys) {
        try {
            foreach ($entry in @(Get-ItemProperty -Path $k -ErrorAction SilentlyContinue)) {
                $props = $entry.PSObject.Properties
                if (-not $props['DisplayName'] -or ("" + $entry.DisplayName) -notlike '*Starsector*') { continue }
                if ($props['InstallLocation'] -and $entry.InstallLocation) {
                    $c.Add(("" + $entry.InstallLocation).Trim('"').TrimEnd('\'))
                }
                if ($props['UninstallString'] -and $entry.UninstallString) {
                    $m = [regex]::Match(("" + $entry.UninstallString), '^"?([^"]+?\.exe)')
                    if ($m.Success) { $c.Add((Split-Path -Parent $m.Groups[1].Value)) }
                }
            }
        } catch { }
    }
    foreach ($d in @(Get-PSDrive -PSProvider FileSystem -ErrorAction SilentlyContinue)) {
        if ($d.Root) {
            $c.Add((Join-Path $d.Root 'Starsector'))
            $c.Add((Join-Path $d.Root 'Games\Starsector'))
        }
    }
    return $c
}

function Resolve-Game([switch]$Ask) {
    $found = $null
    if ($Script:Opt['game']) {
        $g = $Script:Opt['game'].Trim().Trim('"').TrimEnd('\')
        if (-not (Test-GameRoot $g)) {
            Stop-Coop "no Starsector at '$g'. That folder needs starsector.exe, vmparams and starsector-core in it"
        }
        $found = $g
    } else {
        foreach ($cand in @(Get-GameCandidates)) {
            if (Test-GameRoot $cand) { $found = $cand; break }
        }
    }
    while (-not $found -and $Ask) {
        $g = ("" + (Read-Host 'Paste the path of your Starsector folder (the one with starsector.exe in it)')).Trim().Trim('"').TrimEnd('\')
        if (Test-GameRoot $g) { $found = $g }
        else { Say 'That folder has no starsector.exe, vmparams and starsector-core in it. Try again.' }
    }
    if (-not $found) {
        Stop-Coop 'could not find Starsector. Say where it is, for example: coop-win.bat check --game "D:\Games\Starsector"'
    }
    $Script:Root = [System.IO.Path]::GetFullPath($found)
    $Script:Core = Join-Path $Script:Root 'starsector-core'
    $Script:Mods = Join-Path $Script:Root 'mods'
    $Script:Common = Join-Path $Script:Root 'saves\common'
    $Script:State = Join-Path $Script:Root 'coop-win'
    if ($Script:Opt['launch']) {
        if (-not (Test-Path -LiteralPath $Script:Opt['launch'])) { Stop-Coop ("no file at '" + $Script:Opt['launch'] + "'") }
        $Script:Launch = (Resolve-Path -LiteralPath $Script:Opt['launch']).ProviderPath
    } else {
        $Script:Launch = Join-Path $Script:Root 'vmparams'
    }
    $Script:JavaExe = $null
    foreach ($j in @((Join-Path $Script:Root 'jre\bin\java.exe'), (Join-Path $Script:Root 'jre\bin\javaw.exe'))) {
        if (Test-Path -LiteralPath $j) { $Script:JavaExe = $j; break }
    }
}

# ---- the launch line (vmparams) -----------------------------------------------------------------

# vmparams is read and written byte for byte (Latin-1 maps every byte to one character), so a path
# in another code page on the line comes back unchanged. No byte order mark is ever added.
function Read-Launch {
    return $Script:Latin1.GetString([System.IO.File]::ReadAllBytes($Script:Launch))
}

function Write-Launch([string]$s) {
    $backup = $Script:Launch + '.coop-backup'
    if (-not (Test-Path -LiteralPath $backup)) { Copy-Item -LiteralPath $Script:Launch -Destination $backup }
    [System.IO.File]::WriteAllBytes($Script:Launch, $Script:Latin1.GetBytes($s))
}

function Get-ClasspathMatch([string]$s) {
    return [regex]::Match($s, '(?<=\s)(-classpath|-cp)\s+"?')
}

# The value of -Dcoop.NAME=... on the launch line, or $null.
function Get-Flag([string]$name) {
    if (-not $Script:Launch -or -not (Test-Path -LiteralPath $Script:Launch)) { return $null }
    $m = [regex]::Match((Read-Launch), '-Dcoop\.' + [regex]::Escape($name) + '=([^\s"'']*)')
    if ($m.Success -and $m.Groups[1].Value) { return $m.Groups[1].Value }
    return $null
}

# The edit coop-mac.sh makes: every earlier flag matching $removePattern goes, whatever whitespace
# precedes it, and $flags (if any) go in just before -classpath. Other flags are left alone.
function Set-LaunchFlags([string]$removePattern, [string]$flags) {
    $s = Read-Launch
    $s = [regex]::Replace($s, '(?<=\s)' + $removePattern + '=\S*[ \t]*', '')
    if ($flags) {
        $m = [regex]::Match($s, '(?<=\s)(-classpath|-cp)(?=\s)')
        if (-not $m.Success) { Stop-Coop "no -classpath or -cp found in $Script:Launch" }
        $s = $s.Substring(0, $m.Index) + $flags + ' ' + $s.Substring($m.Index)
    }
    Write-Launch $s
}

# coop-forks.jar first on the classpath: the same 33-character entry the mod's own launcher (Coop
# Launcher.cmd, Fix) writes, relative to starsector-core, where the game runs the JVM from.
function Set-ForksFirst {
    $s = Read-Launch
    $s = [regex]::Replace($s, '[^\s;"'']*coop-forks\.jar;', '')
    $m = Get-ClasspathMatch $s
    if (-not $m.Success) {
        Stop-Coop "no -classpath or -cp found in $Script:Launch. If a .bat file starts your game, pass it with --launch-file"
    }
    $at = $m.Index + $m.Length
    $s = $s.Substring(0, $at) + $Script:ForksEntry + ';' + $s.Substring($at)
    Write-Launch $s
    Say "Classpath:    $Script:ForksEntry is first (backup at $Script:Launch.coop-backup)"
}

function Get-ClasspathState {
    if (-not (Test-Path -LiteralPath $Script:Launch)) { return 'no launch file' }
    $s = Read-Launch
    if ($s -notmatch 'coop-forks\.jar') { return 'coop-forks.jar is NOT on it yet' }
    $m = [regex]::Match($s, '(?<=\s)(-classpath|-cp)\s+"?([^;\s"]*)')
    if ($m.Success -and $m.Groups[2].Value -match 'coop-forks\.jar$') { return 'coop-forks.jar is first on it' }
    return 'coop-forks.jar is on it but NOT first (run install again)'
}

function Get-PlaysAs {
    $port = Get-Flag 'hostPort'
    if ($port) { return "host, on port $port" }
    $addr = Get-Flag 'connectHost'
    if ($addr) {
        $p = Get-Flag 'connectPort'
        if (-not $p) { $p = $Script:GamePort }
        return "guest, joining ${addr}:$p"
    }
    return 'single player (no role; set one with: coop-win.bat role host, or role guest ADDRESS)'
}

# ---- the sector seed ----------------------------------------------------------------------------

# Whether $seed is a seed the game takes: MN- and digits that fit a signed 64-bit long, the same rule
# as coop.net.CoopNetStartupConfig.validateNewGameSeed. Anything else crashes vanilla's New Game.
function Test-Seed([string]$seed) {
    if ($seed -cnotmatch '^MN-[0-9]+$') { return $false }
    $parsed = 0L
    return [long]::TryParse($seed.Substring(3), [ref]$parsed)
}

# A fresh MN-<non-negative long>, the shape the mod's launcher (CoopSeeds) and coop-mac.sh make.
function New-Seed {
    $bytes = New-Object byte[] 8
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $rng.GetBytes($bytes)
    $value = [System.BitConverter]::ToInt64($bytes, 0) -band [long]::MaxValue
    return 'MN-' + $value.ToString([System.Globalization.CultureInfo]::InvariantCulture)
}

# The seed a pack carries (the host copy's, written by coop-mac.sh pack), or $null.
function Get-PackSeed($info) {
    $seed = Get-InfoField $info 'seed'
    if ($seed -and (Test-Seed ([string]$seed))) { return [string]$seed }
    return $null
}

function Test-RoleSet { return [bool]((Get-Flag 'hostPort') -or (Get-Flag 'connectHost')) }

# The seed a role gets: the one already on the launch line, else the installed pack's, else fresh.
function Get-RoleSeed {
    $seed = Get-Flag 'newGameSeed'
    if ($seed -and (Test-Seed $seed)) { return $seed }
    $seed = Get-PackSeed (Get-StatePackInfo)
    if ($seed) { return $seed }
    return (New-Seed)
}

# Rewrites only -Dcoop.newGameSeed; the role and every other flag stay as they are.
function Set-SeedFlag([string]$seed) {
    Set-LaunchFlags '-Dcoop\.newGameSeed' "-Dcoop.newGameSeed=$seed"
}

function Show-SeedLines([string]$seed) {
    Say "Seed:         $seed (only a New Game uses it; a loaded save keeps its own sector)"
    Say 'The other computer needs the same seed. There, run:'
    Say "  Mac:        coop-mac.sh seed $seed"
    Say "  Windows:    coop-win.bat seed $seed"
}

function Invoke-Seed([string]$what) {
    if (-not $what -or $what -eq 'show') {
        $seed = Get-Flag 'newGameSeed'
        if (-not $seed) { Say 'Seed:         none (no role is set; role host or role guest ADDRESS puts one on)'; return }
        Show-SeedLines $seed
        return
    }
    if (-not (Test-RoleSet)) { Stop-Coop 'set a role first (coop-win.bat role host, or role guest ADDRESS); the seed goes on with it' }
    $seed = $what
    if ($what -ieq 'new') { $seed = New-Seed }
    elseif (-not (Test-Seed $what)) { Stop-Coop "'$what' is not a seed: it must be MN- followed by digits that fit a signed 64-bit number, for example MN-1234567890123456789" }
    Assert-GameClosed
    Set-SeedFlag $seed
    Show-SeedLines $seed
}

# $seed: the seed to use; empty keeps the launch line's own (see Get-RoleSeed).
function Set-Role([string]$role, [string]$address, [string]$seed) {
    $flags = ''
    if ($role -ne 'off' -and -not $seed) { $seed = Get-RoleSeed }
    if ($role -eq 'host') {
        $flags = "-Dcoop.hostPort=$Script:GamePort -Dcoop.newGameSeed=$seed"
    } elseif ($role -eq 'guest') {
        if (-not $address) { Stop-Coop "say the host's address: coop-win.bat role guest 100.x.y.z (coop-win.bat help explains where to find it)" }
        if ($address -notmatch '^[A-Za-z0-9.:-]+$') { Stop-Coop "'$address' is not an address" }
        $flags = "-Dcoop.connectHost=$address -Dcoop.connectPort=$Script:GamePort -Dcoop.newGameSeed=$seed"
    } elseif ($role -ne 'off') {
        Stop-Coop 'role must be host, guest or off'
    }
    Set-LaunchFlags '-Dcoop\.(hostPort|connectHost|connectPort|newGameSeed)' $flags
    if ($flags) { Say "Role:         $role ($flags)" } else { Say 'Role:         off (no role flags)' }
}

function Set-Bridge([string]$mode, [string]$port) {
    if ($mode -ne 'on' -and $mode -ne 'off') { Stop-Coop 'bridge must be on or off' }
    if (-not $port) {
        if (Get-Flag 'connectHost') { $port = '7802' } else { $port = '7801' }
    }
    if ($port -notmatch '^[0-9]+$') { Stop-Coop "'$port' is not a port number" }
    if ([int]$port -lt 1024 -or [int]$port -gt 65535) { Stop-Coop 'pick a port between 1024 and 65535' }
    $flags = ''
    if ($mode -eq 'on') {
        $bytes = New-Object byte[] 16
        $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
        $rng.GetBytes($bytes)
        $token = -join ($bytes | ForEach-Object { $_.ToString('x2') })
        $flags = "-Dcoop.debug.bridge=$port -Dcoop.debug.bridge.token=$token -Dcoop.debug.bridge.verbs=test"
    }
    Set-LaunchFlags '-Dcoop\.debug\.bridge(\.[A-Za-z]+)?' $flags
    if ($mode -eq 'on') {
        Say "Test bridge:  on, 127.0.0.1:$port (fresh token, test verbs only)"
        Say 'Restart the game for it to take effect.'
    } else {
        Say 'Test bridge:  off'
    }
}

function Set-Stream([string]$preset, [string[]]$extras) {
    $flags = ''
    if ($preset -eq 'low' -or $preset -eq 'medium' -or $preset -eq 'high') { $flags = "-Dcoop.joint.stream.preset=$preset" }
    elseif ($preset -eq 'off') { $flags = '-Dcoop.joint.stream=false' }
    elseif ($preset -ne 'default') { Stop-Coop 'stream quality must be low, medium, high, off or default' }
    foreach ($x in @($extras)) {
        if ($x -eq 'thread') { $flags = "$flags -Dcoop.joint.stream.thread=true" }
        elseif ($x -eq 'pbo') { $flags = "$flags -Dcoop.joint.stream.pbo=true" }
        elseif ($x) { Stop-Coop "unknown stream option '$x' (thread, pbo)" }
    }
    $flags = $flags.Trim()
    Set-LaunchFlags '-Dcoop\.joint\.stream(\.[A-Za-z]+)?' $flags
    if ($flags) { Say "Stream:       $flags" } else { Say 'Stream:       defaults (medium, on)' }
}

# ---- mods ---------------------------------------------------------------------------------------

# The id in a mod folder's mod_info.json, or $null. The dependencies list is cut out first, so a
# dependency's id is never taken for the mod's own.
function Get-ModId([string]$dir) {
    $p = Join-Path $dir 'mod_info.json'
    if (-not (Test-Path -LiteralPath $p)) { return $null }
    try { $t = [System.IO.File]::ReadAllText($p) } catch { return $null }
    $t = [regex]::Replace($t, '"dependencies"\s*:\s*\[[\s\S]*?\]', '')
    $m = [regex]::Match($t, '"id"\s*:\s*"([^"]+)"')
    if ($m.Success) { return $m.Groups[1].Value }
    return $null
}

function Get-ModFolders([string]$dir) {
    if (-not (Test-Path -LiteralPath $dir)) { return }
    foreach ($d in @(Get-ChildItem -LiteralPath $dir -Directory | Sort-Object Name)) {
        $id = Get-ModId $d.FullName
        if ($id) { New-Object PSObject -Property @{ Folder = $d.Name; Id = $id; Path = $d.FullName } }
    }
}

function Find-ModDir([string]$id) {
    foreach ($m in @(Get-ModFolders $Script:Mods)) {
        if ($m.Id -ieq $id) { return $m.Path }
    }
    return $null
}

function Read-EnabledMods {
    $p = Join-Path $Script:Mods 'enabled_mods.json'
    if (-not (Test-Path -LiteralPath $p)) { return }
    try { $j = [System.IO.File]::ReadAllText($p) | ConvertFrom-Json } catch { return }
    if ($null -eq $j -or -not $j.PSObject.Properties['enabledMods']) { return }
    foreach ($e in @($j.enabledMods)) { [string]$e }
}

function Write-EnabledMods([string[]]$ids) {
    $p = Join-Path $Script:Mods 'enabled_mods.json'
    $lines = @()
    foreach ($id in @($ids)) { $lines += ('    ' + (ConvertTo-JsonString $id)) }
    $body = $lines -join ",`r`n"
    Write-TextFile $p ("{`r`n  `"enabledMods`": [`r`n" + $body + "`r`n  ]`r`n}`r`n")
}

function Read-Installed {
    $p = Join-Path $Script:State 'installed.txt'
    if (-not (Test-Path -LiteralPath $p)) { return }
    foreach ($line in @(Get-Content -LiteralPath $p)) { if ($line.Trim()) { $line.Trim() } }
}

function Get-StatePackInfo {
    $p = Join-Path $Script:State 'pack.json'
    if (-not (Test-Path -LiteralPath $p)) { return $null }
    try { return ([System.IO.File]::ReadAllText($p) | ConvertFrom-Json) } catch { return $null }
}

function Get-InfoField($info, [string]$name) {
    if ($null -eq $info) { return $null }
    if ($info.PSObject.Properties[$name]) { return $info.$name }
    return $null
}

# The pack: the folder this script came in (the unzipped "coop-mac.sh pack" zip), or --pack.
function Resolve-Pack {
    $p = $Script:Opt['pack']
    if (-not $p) { $p = $PSScriptRoot }
    if (-not (Test-Path -LiteralPath $p)) { Stop-Coop "no pack at '$p'" }
    $p = (Resolve-Path -LiteralPath $p).ProviderPath
    if (-not (Get-Item -LiteralPath $p).PSIsContainer) {
        if ($p -notlike '*.zip') { Stop-Coop "'$p' is neither a folder nor a .zip" }
        $tmp = Join-Path ([System.IO.Path]::GetTempPath()) ('coop-pack-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
        Say "Unzipping $p to $tmp"
        Add-Type -AssemblyName System.IO.Compression
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        [System.IO.Compression.ZipFile]::ExtractToDirectory($p, $tmp)
        $p = $tmp
    }
    if (-not (Test-Path -LiteralPath (Join-Path $p 'mods'))) {
        $subs = @(Get-ChildItem -LiteralPath $p -Directory)
        if ($subs.Count -eq 1 -and (Test-Path -LiteralPath (Join-Path $subs[0].FullName 'mods'))) { $p = $subs[0].FullName }
    }
    if (-not (Test-Path -LiteralPath (Join-Path $p 'mods\coop\jars\coop-forks.jar'))) {
        if (Test-Path -LiteralPath (Join-Path $PSScriptRoot '..\..\starsector-coop\mod_info.json')) {
            Stop-Coop ('this is the source checkout, not a pack. Ask the host for the pack (on their Mac: coop-mac.sh pack),' +
                ' unzip it, and run coop-win.bat from the unzipped folder. Or point at it: --pack "C:\path\to\coop-pack.zip"')
        }
        Stop-Coop ("there is no mods\coop\jars\coop-forks.jar in $p. Unzip the whole pack first (right-click the zip," +
            ' Extract All), then run coop-win.bat from the unzipped folder')
    }
    $Script:PackDir = $p
    $Script:PackInfo = $null
    $pj = Join-Path $p 'pack.json'
    if (Test-Path -LiteralPath $pj) {
        try { $Script:PackInfo = [System.IO.File]::ReadAllText($pj) | ConvertFrom-Json } catch { $Script:PackInfo = $null }
    }
}

function Get-PackEnabled {
    $listed = Get-InfoField $Script:PackInfo 'enabledMods'
    if ($null -ne $listed) {
        foreach ($e in @($listed)) { [string]$e }
        return
    }
    foreach ($m in @(Get-ModFolders (Join-Path $Script:PackDir 'mods'))) { $m.Id }
}

function Get-PackSummary($info) {
    if ($null -eq $info) { return 'no pack details (pack.json missing)' }
    $parts = @()
    $made = Get-InfoField $info 'made'
    if ($made) { $parts += "made $made" }
    $on = Get-InfoField $info 'madeOn'
    if ($on) { $parts += "on the host's $on" }
    $build = Get-InfoField $info 'coopBuild'
    if ($build) { $parts += "co-op build $build" }
    if ($parts.Count -eq 0) { return 'no pack details' }
    return ($parts -join ', ')
}

function Copy-Tree([string]$from, [string]$to) {
    $out = Invoke-Native 'robocopy.exe' @($from, $to, '/E', '/R:1', '/W:1', '/NFL', '/NDL', '/NJH', '/NJS', '/NP')
    if ($LASTEXITCODE -ge 8) { Stop-Coop ("could not copy $from to $to`r`n" + ($out -join "`r`n")) }
}

function Assert-GameClosed {
    foreach ($p in @(Get-Process -ErrorAction SilentlyContinue)) {
        if ($p.ProcessName -notmatch '^(java|javaw|starsector)$') { continue }
        $path = $null
        try { $path = $p.Path } catch { $path = $null }
        if ($path -and $path.StartsWith($Script:Root, [System.StringComparison]::OrdinalIgnoreCase)) {
            Stop-Coop 'Starsector is running. Quit it first, then run this again'
        }
    }
}

# Copies the pack's mod folders into the game under the host's folder names (the connect check
# compares them), moving aside any other copy of the same mod, then ticks exactly the host's list.
function Install-Pack {
    Assert-GameClosed
    $packMods = @(Get-ModFolders (Join-Path $Script:PackDir 'mods'))
    if ($packMods.Count -eq 0) { Stop-Coop "the pack at $Script:PackDir has no mods in it" }
    Say "== Installing from the pack at $Script:PackDir"
    Say ("Pack:         " + (Get-PackSummary $Script:PackInfo))
    New-Item -ItemType Directory -Force -Path $Script:State | Out-Null
    New-Item -ItemType Directory -Force -Path $Script:Mods | Out-Null
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    $aside = Join-Path $Script:State ('replaced\' + $stamp)
    $ours = @(Read-Installed)
    $existing = @(Get-ModFolders $Script:Mods)
    foreach ($m in $packMods) {
        $dest = Join-Path $Script:Mods $m.Folder
        $clash = @($existing | Where-Object { $_.Folder -ieq $m.Folder -or $_.Id -ieq $m.Id })
        if ((Test-Path -LiteralPath $dest) -and -not ($clash | Where-Object { $_.Folder -ieq $m.Folder })) {
            $clash += New-Object PSObject -Property @{ Folder = $m.Folder; Id = ''; Path = $dest }
        }
        foreach ($e in $clash) {
            if (-not (Test-Path -LiteralPath $e.Path)) { continue }
            if ($ours -icontains $e.Folder) {
                Remove-Item -LiteralPath $e.Path -Recurse -Force
            } else {
                New-Item -ItemType Directory -Force -Path $aside | Out-Null
                Move-Item -LiteralPath $e.Path -Destination (Join-Path $aside $e.Folder)
                Say "Moved aside:  mods\$($e.Folder) (your own copy) to $aside"
            }
        }
        Copy-Tree $m.Path $dest
        Say "Installed:    mods\$($m.Folder) ($($m.Id))"
    }
    $names = @($ours) + @($packMods | ForEach-Object { $_.Folder }) | Sort-Object -Unique
    Write-TextFile (Join-Path $Script:State 'installed.txt') (($names -join "`r`n") + "`r`n")
    $pj = Join-Path $Script:PackDir 'pack.json'
    if (Test-Path -LiteralPath $pj) { Copy-Item -LiteralPath $pj -Destination (Join-Path $Script:State 'pack.json') -Force }
    Set-EnabledMods @(Get-PackEnabled)
    Set-ForksFirst
    # A new pack can carry the host's seed for a new campaign; a role already set here takes it.
    $packSeed = Get-PackSeed $Script:PackInfo
    if ($packSeed -and (Test-RoleSet)) {
        Set-SeedFlag $packSeed
        Say "Seed:         $packSeed (the host's, from the pack)"
    }
}

# Ticks exactly $want: the connect check refuses any difference between the two mod lists. The list
# from before the first install is kept in coop-win\enabled_mods.original.json for undo.
function Set-EnabledMods([string[]]$want) {
    $p = Join-Path $Script:Mods 'enabled_mods.json'
    $before = @(Read-EnabledMods)
    New-Item -ItemType Directory -Force -Path $Script:State | Out-Null
    $orig = Join-Path $Script:State 'enabled_mods.original.json'
    if ((Test-Path -LiteralPath $p) -and -not (Test-Path -LiteralPath $orig)) { Copy-Item -LiteralPath $p -Destination $orig }
    foreach ($id in $want) {
        if (-not (Find-ModDir $id)) { Say "Not found:    $id is ticked on the host but is not in $Script:Mods" }
    }
    Write-EnabledMods $want
    Say ('Enabled:      ' + ($want -join ', '))
    $dropped = @($before | Where-Object { $want -notcontains $_ })
    if ($dropped.Count -gt 0) {
        Say ('Unticked:     ' + ($dropped -join ', ') + " (the host does not run them, and the connect check refuses a different mod list)")
    }
}

# enable without a pack record: the Mac script's list, added to whatever is ticked.
function Enable-Mods {
    $info = Get-StatePackInfo
    $listed = Get-InfoField $info 'enabledMods'
    if ($null -ne $listed) {
        Set-EnabledMods @(@($listed) | ForEach-Object { [string]$_ })
        return
    }
    $list = New-Object System.Collections.Generic.List[string]
    foreach ($e in @(Read-EnabledMods)) { $list.Add($e) }
    $want = @('lunalib', 'lw_lazylib', 'CoOpCombat', 'coop')
    if (@($list | Where-Object { $_ -ieq 'nexerelin' }).Count -gt 0) { $want += 'MagicLib' }
    foreach ($w in $want) { if (-not ($list -contains $w)) { $list.Add($w) } }
    Write-EnabledMods @($list)
    Say ('Enabled:      ' + (@($list) -join ', '))
}

# ---- options file (password, player name) -------------------------------------------------------

function Get-OptionsPath { return (Join-Path $Script:Common 'coop_options.json.data') }

function Read-Options {
    $p = Get-OptionsPath
    $o = New-Object System.Collections.Specialized.OrderedDictionary
    if (Test-Path -LiteralPath $p) {
        $t = [System.IO.File]::ReadAllText($p)
        if ($t.Trim()) {
            try { $j = $t | ConvertFrom-Json } catch { Stop-Coop "$p is not plain JSON, so it was left alone. Fix or delete it, then try again" }
            foreach ($prop in @($j.PSObject.Properties)) { $o[$prop.Name] = $prop.Value }
        }
    }
    return ,$o
}

function Write-Options($o) {
    New-Item -ItemType Directory -Force -Path $Script:Common | Out-Null
    $lines = @()
    foreach ($k in @($o.Keys)) { $lines += ('  ' + (ConvertTo-JsonString ([string]$k)) + ': ' + (ConvertTo-JsonValue $o[$k])) }
    Write-TextFile (Get-OptionsPath) ("{`r`n" + ($lines -join ",`r`n") + "`r`n}`r`n")
}

function Set-Options([string]$password, [string]$name) {
    $o = Read-Options
    if ($password -eq 'off' -or $password -eq 'none') {
        if ($o.Contains('coop.password')) { $o.Remove('coop.password') }
        Say 'Password:     none (an open session)'
    } elseif ($password) {
        $o['coop.password'] = $password
        Say 'Password:     set (your partner sets the same one)'
    }
    if ($name) {
        $o['coop.playerName'] = $name
        Say "Player name:  $name"
    }
    Write-Options $o
    Say ('Saved in:     ' + (Get-OptionsPath))
}

function Get-OptionState([string]$key) {
    try { $o = Read-Options } catch { return 'unreadable' }
    if ($o.Contains($key) -and ("" + $o[$key])) { return ("" + $o[$key]) }
    return $null
}

# ---- what is installed --------------------------------------------------------------------------

function Get-Report {
    $r = New-Object System.Collections.Generic.List[string]
    $r.Add("Game folder:  $Script:Root")
    $r.Add("Game jars:    $Script:Core")
    $r.Add("Mods folder:  $Script:Mods")
    if (Test-Path -LiteralPath $Script:Launch) { $r.Add("Launch file:  $Script:Launch") } else { $r.Add('Launch file:  NOT FOUND') }
    if ($Script:JavaExe) {
        $r.Add("Game Java:    $Script:JavaExe")
        $v = @(Invoke-Native $Script:JavaExe @('-version')) | Select-Object -First 1
        if ($v) { $r.Add("              $v") }
    } else {
        $r.Add('Game Java:    NOT FOUND (no jre\bin\java.exe; a modded Java setup needs --launch-file)')
    }
    $info = Get-StatePackInfo
    if ($info) { $r.Add('Pack:         ' + (Get-PackSummary $info)) } else { $r.Add('Pack:         none installed yet') }
    $libs = [ordered]@{ 'coop' = 'Coop mod'; 'CoOpCombat' = 'Coop Combat'; 'lunalib' = 'LunaLib'; 'lw_lazylib' = 'LazyLib' }
    if (Find-ModDir 'nexerelin') { $libs['nexerelin'] = 'Nexerelin'; $libs['MagicLib'] = 'MagicLib' }
    foreach ($id in @($libs.Keys)) {
        $dir = Find-ModDir $id
        if (-not $dir) { $dir = 'NOT FOUND' }
        $r.Add(('{0,-14}{1}' -f ($libs[$id] + ':'), $dir))
    }
    if (Test-Path -LiteralPath $Script:Launch) {
        $r.Add('Classpath:    ' + (Get-ClasspathState))
        $flags = @([regex]::Matches((Read-Launch), '-Dcoop\.[A-Za-z.]*=[^\s"'']*') | ForEach-Object { $_.Value -replace '(bridge\.token=).*', '$1(set)' })
        $r.Add('Coop flags:   ' + ($flags -join ' '))
        $r.Add('Plays as:     ' + (Get-PlaysAs))
        $seed = Get-Flag 'newGameSeed'
        if (-not $seed) { $seed = 'none' }
        $r.Add("Seed:         $seed")
        $bp = Get-Flag 'debug.bridge'
        if ($bp) {
            $tok = 'NO token'; if (Get-Flag 'debug.bridge.token') { $tok = 'token set' }
            $verbs = Get-Flag 'debug.bridge.verbs'; if (-not $verbs) { $verbs = 'all' }
            $r.Add("Test bridge:  on, 127.0.0.1:$bp ($tok, verbs=$verbs); for test runs only, before real play: coop-win.bat bridge off")
        } else {
            $r.Add('Test bridge:  off')
        }
    }
    $pw = Get-OptionState 'coop.password'
    if ($pw -eq 'unreadable') { $r.Add('Password:     ' + (Get-OptionsPath) + ' is not plain JSON') }
    elseif ($pw) { $r.Add('Password:     set (in ' + (Get-OptionsPath) + ')') }
    else { $r.Add('Password:     none') }
    $nm = Get-OptionState 'coop.playerName'
    if ($nm -and $nm -ne 'unreadable') { $r.Add("Player name:  $nm") }
    $r.Add('Enabled:      ' + (@(Read-EnabledMods) -join ', '))
    return $r
}

function Show-Report { foreach ($line in @(Get-Report)) { Say $line } }

function Show-HowToConnect {
    Say ''
    if (Get-Flag 'hostPort') {
        Say 'You host. In the Starsector launcher press Play, then either'
        Say "  New Game, make your character, and pick the last option, Continue (host coop game on port $Script:GamePort),"
        Say '  or Load Game and pick the co-op save from the campaign you both play.'
        Say 'The co-op lobby opens. When your partner presses Ready, press Start session.'
        Say ("A New Game uses the seed " + (Get-Flag 'newGameSeed') + '; your partner needs the same one (coop-win.bat seed show).')
    } elseif (Get-Flag 'connectHost') {
        $addr = Get-Flag 'connectHost'
        Say 'You join. Wait until the host is in the co-op lobby. Then press Play, then either'
        Say "  New Game, make your character, and pick the last option, Continue (join coop host ${addr}:$Script:GamePort),"
        Say '  or Load Game and pick your co-op save from the campaign you both play.'
        Say 'In the lobby press Ready. The host then presses Start session.'
        Say ("A New Game uses the seed " + (Get-Flag 'newGameSeed') + "; it must be the host's (the host's seed show prints it).")
    } else {
        Say 'No role is set, so this plays as single player. Set one with: coop-win.bat role host, or role guest ADDRESS'
    }
}

# ---- addresses ----------------------------------------------------------------------------------

function Get-AddressKind([string]$ip, [string]$adapter) {
    $o = @($ip.Split('.') | ForEach-Object { [int]$_ })
    if ($adapter -like '*Tailscale*' -or ($o[0] -eq 100 -and $o[1] -ge 64 -and $o[1] -le 127)) { return 'Tailscale' }
    if ($adapter -like '*ZeroTier*') { return 'ZeroTier' }
    if ($adapter -like '*Radmin*') { return 'Radmin VPN' }
    if ($o[0] -eq 10 -or ($o[0] -eq 172 -and $o[1] -ge 16 -and $o[1] -le 31) -or ($o[0] -eq 192 -and $o[1] -eq 168)) { return 'Same network' }
    return 'Other'
}

function Show-Addresses {
    $rows = @()
    foreach ($nic in @([System.Net.NetworkInformation.NetworkInterface]::GetAllNetworkInterfaces())) {
        if ("" + $nic.OperationalStatus -ne 'Up') { continue }
        foreach ($u in @($nic.GetIPProperties().UnicastAddresses)) {
            if ("" + $u.Address.AddressFamily -ne 'InterNetwork') { continue }
            $ip = $u.Address.ToString()
            if ($ip -like '127.*' -or $ip -like '169.254.*') { continue }
            $kind = Get-AddressKind $ip ($nic.Name + ' ' + $nic.Description)
            $rows += New-Object PSObject -Property @{ Kind = $kind; Address = $ip; Adapter = $nic.Name }
        }
    }
    if ($rows.Count -eq 0) { Say 'This PC has no network address right now.'; return }
    Say 'If you host, give your partner the address that fits how you connect:'
    foreach ($row in @($rows | Sort-Object @{ Expression = { if ($_.Kind -eq 'Tailscale') { 0 } elseif ($_.Kind -eq 'Same network') { 1 } else { 2 } } })) {
        Say ('  {0,-13} {1,-16} ({2})' -f $row.Kind, $row.Address, $row.Adapter)
    }
    Say ''
    Say 'Tailscale: both PCs signed in to one tailnet; the 100.x.y.z address works from anywhere.'
    Say 'Same network: only when both PCs are in the same house.'
    Say 'Anything else needs port 7777 forwarded for TCP and UDP on the host''s router (docs\player\CONNECT.md in the coop mod).'
}

# ---- logs ---------------------------------------------------------------------------------------

# Copies a file the running game may still hold open for writing.
function Copy-Shared([string]$from, [string]$to) {
    $in = [System.IO.File]::Open($from, [System.IO.FileMode]::Open, [System.IO.FileAccess]::Read, [System.IO.FileShare]::ReadWrite)
    try {
        $outStream = [System.IO.File]::Create($to)
        try { $in.CopyTo($outStream) } finally { $outStream.Close() }
    } finally { $in.Close() }
}

function Save-Logs {
    $desktop = [Environment]::GetFolderPath('Desktop')
    if (-not $desktop) { $desktop = $env:USERPROFILE }
    $base = Join-Path $desktop 'coop-logs'
    $name = 'collected-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-windows'
    $dir = Join-Path $base $name
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    $n = 0
    foreach ($f in @(Get-ChildItem -LiteralPath $Script:Core -Filter 'starsector.log*' -File -ErrorAction SilentlyContinue)) {
        Copy-Shared $f.FullName (Join-Path $dir $f.Name); $n++
    }
    if (Test-Path -LiteralPath $Script:Common) {
        foreach ($f in @(Get-ChildItem -LiteralPath $Script:Common -File | Where-Object { $_.Name -like 'coop_selftest_*' -or $_.Name -like 'coop_options*' })) {
            $target = Join-Path $dir $f.Name
            if ($f.Name -like 'coop_options*') {
                $t = [System.IO.File]::ReadAllText($f.FullName)
                $t = [regex]::Replace($t, '("coop\.password"\s*:\s*)"(?:[^"\\]|\\.)*"', '$1"(removed)"')
                Write-TextFile $target $t
            } else {
                Copy-Shared $f.FullName $target
            }
            $n++
        }
    }
    if (Test-Path -LiteralPath $Script:Launch) {
        $t = [regex]::Replace((Read-Launch), '(-Dcoop\.debug\.bridge\.token=)\S+', '$1(set)')
        Write-TextFile (Join-Path $dir 'launch-line.txt') $t
    }
    foreach ($f in @((Join-Path $Script:Mods 'enabled_mods.json'), (Join-Path $Script:State 'pack.json'), (Join-Path $Script:State 'installed.txt'))) {
        if (Test-Path -LiteralPath $f) { Copy-Item -LiteralPath $f -Destination $dir }
    }
    Write-TextFile (Join-Path $dir 'check.txt') ((@(Get-Report) -join "`r`n") + "`r`n")
    if ($n -eq 0) { Say 'Note:         no starsector.log or recording found yet; play a session first for a useful zip' }
    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = Join-Path $base ($name + '.zip')
    if (Test-Path -LiteralPath $zip) { Remove-Item -LiteralPath $zip -Force }
    [System.IO.Compression.ZipFile]::CreateFromDirectory($dir, $zip, [System.IO.Compression.CompressionLevel]::Optimal, $true)
    try { Start-Process -FilePath 'explorer.exe' -ArgumentList ('/select,"' + $zip + '"') } catch { }
    Say "Zipped:       $zip"
    Say 'Send that file to the host (or drag it into the chat), with a few lines on what you did and what looked wrong.'
}

# ---- undo ---------------------------------------------------------------------------------------

function Invoke-Undo {
    Assert-GameClosed
    if (Test-Path -LiteralPath $Script:Launch) {
        $s = Read-Launch
        $s = [regex]::Replace($s, '[^\s;"'']*coop-forks\.jar;', '')
        $s = [regex]::Replace($s, '(?<=\s)-Dcoop\.(hostPort|connectHost|connectPort|newGameSeed|debug\.bridge(\.[A-Za-z]+)?|joint\.stream(\.[A-Za-z]+)?)=\S*[ \t]*', '')
        Write-Launch $s
        Say "Launch file:  co-op entries taken out of $Script:Launch"
    }
    $orig = Join-Path $Script:State 'enabled_mods.original.json'
    if (Test-Path -LiteralPath $orig) {
        Copy-Item -LiteralPath $orig -Destination (Join-Path $Script:Mods 'enabled_mods.json') -Force
        Say 'Mod list:     back to the one from before the first install'
    }
    Say 'The mod folders stay in mods (unticked, they do nothing). Your own copies that install moved aside'
    Say "are in $Script:State\replaced, if there are any."
}

# ---- permission ---------------------------------------------------------------------------------

# Whether this window may write the files the command changes. An install under Program Files
# usually needs administrator rights for vmparams and the mods folder.
function Test-CanWrite([string[]]$dirs) {
    try {
        if (Test-Path -LiteralPath $Script:Launch) {
            $fs = [System.IO.File]::Open($Script:Launch, [System.IO.FileMode]::Open, [System.IO.FileAccess]::ReadWrite, [System.IO.FileShare]::ReadWrite)
            $fs.Close()
        }
        foreach ($d in $dirs) {
            if (-not (Test-Path -LiteralPath $d)) { continue }
            $probe = Join-Path $d ('.coop-write-test-' + [guid]::NewGuid().ToString('N'))
            [System.IO.File]::WriteAllText($probe, 'x')
            [System.IO.File]::Delete($probe)
        }
        return $true
    } catch {
        if (Test-AccessDenied $_) { return $false }
        throw
    }
}

# Runs this script again with administrator rights and the given words, in a new window that waits
# for Enter at the end so its output can be read. Returns that run's exit code.
function Invoke-Elevated([string[]]$childWords) {
    $parts = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', (Get-QuotedArg $PSCommandPath))
    foreach ($w in $childWords) { $parts += (Get-QuotedArg $w) }
    $parts += @('--game', (Get-QuotedArg $Script:Root), '--pause')
    if ($Script:Opt['launch']) { $parts += @('--launch-file', (Get-QuotedArg $Script:Launch)) }
    Say 'Windows needs your permission to change files in the Starsector folder.'
    Say 'Press Yes in the box that comes up. A second window does the work; press Enter there when it is done.'
    try {
        $p = Start-Process -FilePath 'powershell.exe' -ArgumentList ($parts -join ' ') -Verb RunAs -PassThru -Wait
    } catch {
        Stop-Coop 'Windows did not give permission (No was pressed, or the box was closed). Run this again and press Yes'
    }
    return $p.ExitCode
}

# The words the elevated run needs to repeat this command: the command line as given, plus the pack
# as a full path (the new window starts in another folder).
function Get-ChildWords([string[]]$words) {
    $out = @($words)
    if ($Script:PackDir) { $out += @('--pack', $Script:PackDir) }
    if ($Script:Opt['password']) { $out += @('--password', $Script:Opt['password']) }
    if ($Script:Opt['name']) { $out += @('--name', $Script:Opt['name']) }
    return ,$out
}

# For a command that writes: carries on here when this window may write, otherwise reruns the
# command elevated and returns $false (the caller stops; the elevated run did the work).
function Confirm-Writable([string[]]$words) {
    if (Test-CanWrite @($Script:Root, $Script:Mods, (Join-Path $Script:Root 'saves'), $Script:Common)) { return $true }
    if (Test-IsAdmin) { Stop-Coop "cannot write to $Script:Root even as administrator. Check that no other program has vmparams open" }
    $code = Invoke-Elevated (Get-ChildWords $words)
    if ($code -ne 0) { Stop-Coop "the run with administrator rights stopped (exit code $code); its window said why" }
    return $false
}

# ---- the step by step setup (double-click) ------------------------------------------------------

function Read-Address {
    while ($true) {
        $a = ("" + (Read-Host "The host's address (a Tailscale address like 100.101.102.103, or 192.168.x.x in the same house)")).Trim()
        if ($a -match '^[A-Za-z0-9.:-]+$') { return $a }
        Say 'That is not an address. Ask the host: on a Mac, coop-mac.sh address prints it; in Tailscale it is the 100.x.y.z number.'
    }
}

function Invoke-StepByStep {
    Say 'Starsector co-op setup for Windows'
    Say '----------------------------------'
    Resolve-Game -Ask
    Resolve-Pack
    Say "Starsector:   $Script:Root"
    Say ('Pack:         ' + (Get-PackSummary $Script:PackInfo))
    Say ('Mods in it:   ' + ((@(Get-ModFolders (Join-Path $Script:PackDir 'mods')) | ForEach-Object { $_.Folder }) -join ', '))
    Say ''
    $role = ''
    while ($role -ne 'guest' -and $role -ne 'host') {
        $role = ("" + (Read-Host 'Who hosts? Press Enter if your partner hosts and you join (guest), or type host if you host')).Trim().ToLowerInvariant()
        if ($role -eq '' -or $role -eq 'g' -or $role -eq 'join') { $role = 'guest' }
        if ($role -eq 'h') { $role = 'host' }
    }
    $words = @('setup', $role)
    if ($role -eq 'guest') { $words += (Read-Address) }
    $current = Get-OptionState 'coop.password'
    $hint = 'none is set now'
    if ($current -and $current -ne 'unreadable') { $hint = 'one is already set; Enter keeps it, none removes it' }
    $pw = ("" + (Read-Host "Session password, the same one your partner uses ($hint)")).Trim()
    if ($pw) { $Script:Opt['password'] = $pw }
    $nm = ("" + (Read-Host 'Your name in the game, shown to your partner (Enter to skip)')).Trim()
    if ($nm) { $Script:Opt['name'] = $nm }
    Say ''
    if (Confirm-Writable $words) {
        Invoke-Setup $words
    }
    Say ''
    $go = ("" + (Read-Host 'Start Starsector now? (Enter = yes, n = no)')).Trim()
    if ($go -notmatch '^[nN]') { Start-Game } else { Say 'Start it later with coop-win.bat launch, or the usual way.' }
}

# ---- commands -----------------------------------------------------------------------------------

# $words: setup, host or guest, and for a guest the host's address.
function Invoke-Setup([string[]]$words) {
    $role = ''; $address = ''
    if ($words.Count -gt 1) { $role = $words[1].ToLowerInvariant() }
    if ($words.Count -gt 2) { $address = $words[2] }
    if ($role -ne 'host' -and $role -ne 'guest') { Stop-Coop 'say host or guest: coop-win.bat setup host, or setup guest ADDRESS' }
    if ($role -eq 'guest' -and -not $address) { Stop-Coop "say the host's address: coop-win.bat setup guest 100.x.y.z" }
    Install-Pack
    Set-Role $role $address (Get-PackSeed $Script:PackInfo)
    if ($Script:Opt['password'] -or $Script:Opt['name']) { Set-Options $Script:Opt['password'] $Script:Opt['name'] }
    Say ''
    Show-Report
    Say ''
    Say "Done. This PC plays as $(Get-PlaysAs)."
    if (-not (Get-PackSeed $Script:PackInfo)) {
        Say ''
        Say 'The pack carried no seed, so this PC keeps or rolls its own. Before a New Game, use one seed on both:'
        Show-SeedLines (Get-Flag 'newGameSeed')
    }
    Say 'Next: coop-win.bat launch (or start Starsector the usual way). In its launcher the mod list'
    Say 'should show Starsector Coop V1, Cooperative Combat, LunaLib and LazyLib ticked.'
}

function Start-Game {
    # The bridge flag stays on the launch line until "bridge off": say so before a real game starts.
    if (Get-Flag 'debug.bridge') {
        Say 'Test bridge is ON on this PC. It is for test runs only. Playing with your partner for real?'
        Say 'Quit Starsector and run: coop-win.bat bridge off'
    }
    if ($Script:Opt['launch']) {
        Start-Process -FilePath $Script:Launch -WorkingDirectory (Split-Path -Parent $Script:Launch)
    } else {
        Start-Process -FilePath (Join-Path $Script:Root 'starsector.exe') -WorkingDirectory $Script:Root
    }
    Say "Started Starsector ($(Get-PlaysAs))."
    Say 'In its launcher, untick Fullscreen if you like a window, then press Play.'
    Show-HowToConnect
}

function Invoke-CoopCommand([string[]]$words) {
    $cmd = ''
    if ($words.Count -gt 0) { $cmd = $words[0].ToLowerInvariant() }
    # Always an array: under strict mode, Windows PowerShell 5.1 has no .Count on a single string.
    $rest = @($words | Select-Object -Skip 1)
    $writes = @('install', 'setup', 'enable', 'role', 'password', 'name', 'bridge', 'stream', 'undo')
    if ($cmd -eq 'seed' -and $rest.Count -gt 0 -and $rest[0] -ne 'show') { $writes += 'seed' }
    if ($cmd -eq 'help') { Say $Script:Usage; return }
    if ($cmd -eq 'address') { Show-Addresses; return }
    if (@('check', 'install', 'setup', 'enable', 'role', 'seed', 'password', 'name', 'launch', 'logs', 'bridge', 'stream', 'undo') -notcontains $cmd) {
        Stop-Coop "unknown command '$cmd'. Run: coop-win.bat help"
    }
    Resolve-Game
    if ($cmd -eq 'install' -or $cmd -eq 'setup') { Resolve-Pack }
    if ($writes -contains $cmd) {
        if (-not (Confirm-Writable $words)) { return }
    }
    if ($cmd -eq 'check') { Show-Report }
    elseif ($cmd -eq 'install') {
        Install-Pack
        Say ''
        Say 'Done. Next: coop-win.bat role guest ADDRESS (or role host), then coop-win.bat launch'
    }
    elseif ($cmd -eq 'setup') { Invoke-Setup $words }
    elseif ($cmd -eq 'enable') { Enable-Mods }
    elseif ($cmd -eq 'role') {
        $role = ''; $address = ''
        if ($rest.Count -gt 0) { $role = $rest[0].ToLowerInvariant() }
        if ($rest.Count -gt 1) { $address = $rest[1] }
        Assert-GameClosed
        Set-Role $role $address
        Say ''
        Show-Report
    }
    elseif ($cmd -eq 'password') {
        $pw = $Script:Opt['password']
        if ($rest.Count -gt 0) { $pw = $rest[0] }
        $nm = $Script:Opt['name']
        if ($rest.Count -gt 1) { $nm = $rest[1] }
        if (-not $pw) { Stop-Coop 'say the password, or off: coop-win.bat password PASSWORD [NAME]' }
        Assert-GameClosed
        Set-Options $pw $nm
    }
    elseif ($cmd -eq 'name') {
        $nm = $Script:Opt['name']
        if ($rest.Count -gt 0) { $nm = $rest[0] }
        if (-not $nm) { Stop-Coop 'say the name: coop-win.bat name NAME' }
        Assert-GameClosed
        Set-Options '' $nm
    }
    elseif ($cmd -eq 'launch') { Start-Game }
    elseif ($cmd -eq 'logs') { Save-Logs }
    elseif ($cmd -eq 'bridge') {
        $mode = ''; $port = ''
        if ($rest.Count -gt 0) { $mode = $rest[0].ToLowerInvariant() }
        if ($rest.Count -gt 1) { $port = $rest[1] }
        Assert-GameClosed
        Set-Bridge $mode $port
    }
    elseif ($cmd -eq 'stream') {
        $preset = ''
        if ($rest.Count -gt 0) { $preset = $rest[0].ToLowerInvariant() }
        $extras = @($rest | Select-Object -Skip 1)
        Assert-GameClosed
        Set-Stream $preset $extras
    }
    elseif ($cmd -eq 'seed') {
        $what = ''
        if ($rest.Count -gt 0) { $what = $rest[0] }
        Invoke-Seed $what
    }
    elseif ($cmd -eq 'undo') { Invoke-Undo }
}

# ---- main ---------------------------------------------------------------------------------------

$exitCode = 0
try {
    Read-Arguments @($args)
    if ($Script:Words.Count -eq 0) {
        $Script:Opt['pause'] = $true
        Invoke-StepByStep
    } else {
        Invoke-CoopCommand @($Script:Words)
    }
} catch {
    $exitCode = 1
    $ex = $_.Exception
    if ($ex.Data.Contains('coop')) {
        Write-Host ('STOP: ' + $ex.Message) -ForegroundColor Red
    } else {
        Write-Host ('STOP: something unexpected went wrong: ' + $ex.Message) -ForegroundColor Red
        Write-Host $_.InvocationInfo.PositionMessage
        Write-Host 'Send this text to the host, along with what you ran.'
    }
} finally {
    if ($Script:Opt['pause']) {
        Write-Host ''
        [void](Read-Host 'Press Enter to close this window')
    }
}
exit $exitCode
