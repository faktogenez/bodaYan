# Release customcapes mod: build, copy into launcher repo, regenerate manifest,
# commit + push to GitHub, upload asset to release modpack-v2.
$ErrorActionPreference = "Stop"
$root = "C:\Users\LEO\AppleLauncher"
$proj = "$root\dev\customcapes"
$jar = "$proj\build\libs\customcapes-1.0.0.jar"

# 1. Build
Set-Location $proj
.\gradlew.bat clean build --console=plain
if ($LASTEXITCODE -ne 0) { Write-Host "BUILD FAILED" -ForegroundColor Red; exit 1 }

# 2. Copy into launcher repo (manifest is generated from minecraft\game) and into local server/client
$repoJar = "$root\minecraft\game\mods\customcapes-1.0.0.jar"
Copy-Item $jar $repoJar -Force
Copy-Item $jar "C:\Server_Skyblock\mods\" -Force
Copy-Item $jar "C:\Users\LEO\AppData\Roaming\bodaYan\minecraft\game\mods\" -Force

# 3. SHA-1 check
$h = (Get-FileHash $jar -Algorithm SHA1).Hash
$h2 = (Get-FileHash $repoJar -Algorithm SHA1).Hash
$h3 = (Get-FileHash "C:\Server_Skyblock\mods\customcapes-1.0.0.jar" -Algorithm SHA1).Hash
Write-Host "SHA1 build/repo/server: $h / $h2 / $h3"
if ($h -ne $h2 -or $h -ne $h3) { Write-Host "SHA1 MISMATCH" -ForegroundColor Red; exit 1 }

# 4. Regenerate manifest
Set-Location $root
node scripts\gen-manifest.js
if ($LASTEXITCODE -ne 0) { Write-Host "MANIFEST FAILED" -ForegroundColor Red; exit 1 }
$m = Get-Content "updater\manifest.json" -Raw | ConvertFrom-Json
$entry = $m.files | Where-Object { $_.path -eq "mods/customcapes-1.0.0.jar" }
if (-not $entry) { Write-Host "manifest has no customcapes entry" -ForegroundColor Red; exit 1 }
if ($entry.sha1 -ne $h.ToLower()) { Write-Host "manifest sha1 mismatch" -ForegroundColor Red; exit 1 }
Write-Host "Manifest OK: customcapes entry present, sha1 matches" -ForegroundColor Green

# 5. Confirm and publish
git status --short
$ans = Read-Host "Publish to GitHub now? Type YES to continue"
if ($ans -ne "YES") { Write-Host "Stopped before publishing."; exit 0 }
git add minecraft/game/mods/customcapes-1.0.0.jar updater/manifest.json
git commit -m "Add customcapes mod for SkyBlock capes"
git push origin main

# 6. Upload asset to release (asset name uses "__" instead of "/")
$asset = "$env:TEMP\mods__customcapes-1.0.0.jar"
Copy-Item $repoJar $asset -Force
gh release upload modpack-v2 $asset "updater\manifest.json" --clobber
gh release view modpack-v2 --json assets --jq ".assets[].name" | Select-String "customcapes|manifest"
Write-Host "DONE. Launcher will pick up the mod on next update." -ForegroundColor Cyan
