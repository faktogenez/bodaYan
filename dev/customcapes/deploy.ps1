$ErrorActionPreference = "Stop"
$proj = "C:\Users\LEO\AppleLauncher\dev\customcapes"
Set-Location $proj

# 1. Build
.\gradlew.bat clean build --console=plain
if ($LASTEXITCODE -ne 0) { Write-Host "BUILD FAILED - send the output above" -ForegroundColor Red; exit 1 }

# 2. Check jar contents
$jar = Join-Path $proj "build\libs\customcapes-1.0.0.jar"
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($jar)
$names = $zip.Entries | ForEach-Object { $_.FullName }
$zip.Dispose()
$need = @("assets/customcapes/textures/cape/white.png", "customcapes.mixins.json", "META-INF/mods.toml")
foreach ($n in $need) {
    if (-not ($names -contains $n)) { Write-Host "MISSING IN JAR: $n" -ForegroundColor Red; exit 1 }
}
Write-Host "Jar OK: textures, mixin config and mods.toml present" -ForegroundColor Green

# 3. Copy to server and client
$targets = @("C:\Server_Skyblock\mods", "C:\Users\LEO\AppData\Roaming\bodaYan\minecraft\game\mods")
foreach ($t in $targets) {
    Copy-Item $jar $t -Force
    Write-Host "Copied to $t" -ForegroundColor Green
}
Write-Host "DONE. Restart the server (restart.bat) and the client." -ForegroundColor Cyan
