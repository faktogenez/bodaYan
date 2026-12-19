# Сборка плагина IslandQuestHolograms (BentoBox + DecentHolograms, Spigot 1.16.5, Mohist).
#
# Компилирует исходники против серверного jar Mohist, BentoBox и DecentHolograms,
# упаковывает IslandQuestHolograms-1.0.0.jar и (по ключу -Deploy) кладёт его в plugins сервера.
#
# Запуск:  powershell -ExecutionPolicy Bypass -File plugins-src\island-quest-holograms\build.ps1 [-Deploy]

param(
    [switch]$Deploy
)

$ErrorActionPreference = "Stop"

$PluginDir = $PSScriptRoot
$Server    = "C:\Server_Skyblock"

$Mohist = Join-Path $Server "libraries\com\mohistmc\mohist\1.16.5-754b578e\mohist-1.16.5-754b578e-universal.jar"
$BentoBox = Join-Path $Server "plugins\BentoBox-1.16.2.jar"
$DecentHolograms = Join-Path $Server "plugins\DecentHolograms-2.10.2.jar"

# Guava нужен для типов BentoBox.
$Guava = Get-ChildItem (Join-Path $Server "libraries\com\google\guava\guava\*\guava-*.jar") -ErrorAction SilentlyContinue |
    Select-Object -First 1
if (-not $Guava) { throw "Не найдена библиотека Guava в $Server\libraries" }

foreach ($f in @($Mohist, $BentoBox, $DecentHolograms, $Guava.FullName)) {
    if (-not (Test-Path $f)) { throw "Не найдена библиотека: $f" }
}

# JDK 17: сначала JAVA_HOME, затем типичная установка Adoptium.
$javac = $null
$jarExe = $null
if ($env:JAVA_HOME) {
    $c = Join-Path $env:JAVA_HOME "bin\javac.exe"
    if (Test-Path $c) { $javac = $c; $jarExe = Join-Path $env:JAVA_HOME "bin\jar.exe" }
}
if (-not $javac) {
    $cand = Get-ChildItem "C:\Program Files\Eclipse Adoptium\jdk*\bin\javac.exe" -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if ($cand) { $javac = $cand.FullName; $jarExe = Join-Path $cand.Directory.FullName "jar.exe" }
}
if (-not $javac) { throw "JDK 17 не найден. Установите JDK или задайте JAVA_HOME." }

$OutDir = Join-Path $PluginDir "out"
if (Test-Path $OutDir) { Remove-Item $OutDir -Recurse -Force }
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

$sources = Get-ChildItem (Join-Path $PluginDir "src") -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$cp = "$Mohist;$BentoBox;$DecentHolograms;$($Guava.FullName)"
& $javac --release 8 -encoding UTF-8 -Xlint:none -cp $cp -d $OutDir $sources
if ($LASTEXITCODE -ne 0) { throw "Ошибка компиляции (javac exit=$LASTEXITCODE)" }

$JarPath = Join-Path $PluginDir "IslandQuestHolograms-1.0.0.jar"
if (Test-Path $JarPath) { Remove-Item $JarPath -Force }
& $jarExe cf $JarPath -C $OutDir . -C (Join-Path $PluginDir "res") .
if ($LASTEXITCODE -ne 0) { throw "Ошибка упаковки (jar exit=$LASTEXITCODE)" }

Write-Host "Собрано: $JarPath"

if ($Deploy) {
    $dst = Join-Path $Server "plugins\IslandQuestHolograms-1.0.0.jar"
    Copy-Item $JarPath $dst -Force
    Write-Host "Установлено: $dst"
}
