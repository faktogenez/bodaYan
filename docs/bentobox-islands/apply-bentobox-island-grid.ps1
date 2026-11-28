#Requires -Version 5.1
<#
  apply-bentobox-island-grid.ps1

  Applies the BSkyBlock island-grid settings produced by the island generation audit.
  Variant B1 (2026-11-29):
    distance-between-islands: 36   (RADIUS; centre-to-centre grid step = 2x36 = 72 blocks)
    protection-range        : 24   (2P=48 <= 72 -> gap 24; box 49x49)
    start-x / start-z       : 0/0  (grid origin at the centre of bskyblock_world)
    island-height           : 64   (kept at the live value)
    max-islands             : 9    (cells fully inside view-distance=8 => 128 block radius: 72-grid)

  BentoBox forbids changing distance/start on a live database, so this script performs a
  full reset: config + live database are archived before anything is replaced.

  Files are only moved/copied, never deleted. Rollback instructions: see README.md.

  Usage (server MUST be stopped):
    powershell -ExecutionPolicy Bypass -File .\apply-bentobox-island-grid.ps1
    powershell -ExecutionPolicy Bypass -File .\apply-bentobox-island-grid.ps1 -ServerRoot "D:\Server_Skyblock"
#>
param(
    [string]$ServerRoot = 'C:\Server_Skyblock'
)

$ErrorActionPreference = 'Stop'
$here = $PSScriptRoot

$patched    = Join-Path $here 'BSkyBlock-config.patched.yml'
$liveConfig = Join-Path $ServerRoot 'plugins\BentoBox\addons\BSkyBlock\config.yml'
$liveDb     = Join-Path $ServerRoot 'plugins\BentoBox\database'
$dbBackup   = Join-Path $ServerRoot 'plugins\BentoBox\database_backup'

# --- guards -----------------------------------------------------------------
$java = Get-CimInstance Win32_Process -Filter "Name='java.exe'" -ErrorAction SilentlyContinue |
        Where-Object { $_.CommandLine -like '*mohist*' }
if ($java) {
    throw "SkyBlock server is running (PID $($java.ProcessId)). Stop it before running this script."
}
if (-not (Test-Path $patched))    { throw "Patched config not found: $patched" }
if (-not (Test-Path $liveConfig)) { throw "Live config not found: $liveConfig" }

$stamp   = Get-Date -Format 'yyyyMMdd-HHmmss'
$archive = Join-Path $ServerRoot "_archive\bentobox-reset-$stamp"

# --- 1. archive -------------------------------------------------------------
Write-Host "[1/6] archive: $archive"
New-Item -ItemType Directory -Force -Path $archive | Out-Null

# --- 2. back up config + database -------------------------------------------
Write-Host "[2/6] backup config and live database"
Copy-Item $liveConfig (Join-Path $archive 'BSkyBlock-config.yml.before') -Force
if (Test-Path $dbBackup) {
    Copy-Item $dbBackup (Join-Path $archive 'database_backup') -Recurse -Force
}
if (Test-Path $liveDb) {
    Move-Item $liveDb (Join-Path $archive 'database.live') -Force
    Write-Host "      live database moved to archive (BentoBox recreates it empty)"
} else {
    Write-Host "      no live database - nothing to move"
}

# --- 3. move island worlds out ----------------------------------------------
Write-Host "[3/6] island worlds"
# On Mohist the island worlds may be nested under the main world container
# (e.g. <ServerRoot>\world\bskyblock_world) instead of the server root, so
# check both locations.
foreach ($w in 'bskyblock_world', 'bskyblock_world_nether', 'bskyblock_world_the_end') {
    $candidates = @((Join-Path $ServerRoot $w), (Join-Path (Join-Path $ServerRoot 'world') $w))
    $moved = $false
    foreach ($p in $candidates) {
        if (Test-Path $p) {
            Move-Item $p (Join-Path $archive $w) -Force
            Write-Host "      moved $w from $p"
            $moved = $true
            break
        }
    }
    if (-not $moved) {
        Write-Host "      $w not present - skipped"
    }
}

# --- 4. apply patched config -------------------------------------------------
Write-Host "[4/6] apply patched config"
Copy-Item $patched $liveConfig -Force

# --- 5. verify ---------------------------------------------------------------
Write-Host "[5/6] resulting values"
$txt = Get-Content $liveConfig -Raw
foreach ($k in 'distance-between-islands', 'protection-range', 'start-x', 'start-z', 'max-islands') {
    $m = [regex]::Match($txt, "(?m)^\s*$k\s*:\s*(\S+)\s*$")
    Write-Host ("      {0,-26} = {1}" -f $k, $m.Groups[1].Value)
}

# --- 6. next steps -----------------------------------------------------------
Write-Host "[6/6] done."
Write-Host ""
Write-Host "Next:"
Write-Host "  1. Start the server. BentoBox will regenerate bskyblock_world from scratch."
Write-Host "  2. Reserve the central cell (0,0) as the game-mode spawn island so players"
Write-Host "     occupy ring 1 and outward (check the exact subcommand with: /bsbadmin help)."
Write-Host "  3. Verify: /bbox version, /bsbadmin island info <player>"
Write-Host "  4. Create 2-3 test islands and confirm their centers land on the 72-block grid"
Write-Host "     anchored at 0,0 and that protection boxes do not overlap (spawn touches ring 1)."
