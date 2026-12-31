# Сборка плагина Hats (Spigot 1.16.5, Mohist).
#
# Компилирует исходники против серверного jar Mohist, упаковывает
# Hats-1.0.0.jar и (по ключу -Deploy) раскладывает в plugins сервера.
#
# Запуск:  powershell -ExecutionPolicy Bypass -File plugins-src\hats\build.ps1 [-Deploy]

param(
    [switch]$Deploy
)

$ErrorActionPreference = "Stop"

$PluginDir = $PSScriptRoot
$Server    = "C:\Server_Skyblock"

$Mohist = Join-Path $Server "libraries\com\mohistmc\mohist\1.16.5-754b578e\mohist-1.16.5-754b578e-universal.jar"

if (-not (Test-Path $Mohist)) { throw "Не найдена библиотека: $Mohist" }

# JDK 17 обязателен (нужен --release 8). Ищем сначала явно JDK 17 в Adoptium,
# затем JAVA_HOME (если это 9+), затем любой Adoptium.
$javac = $null
$jarExe = $null
$c17 = Get-ChildItem "C:\Program Files\Eclipse Adoptium\jdk-17*\bin\javac.exe" -ErrorAction SilentlyContinue |
    Select-Object -First 1
if ($c17) { $javac = $c17.FullName; $jarExe = Join-Path $c17.Directory.FullName "jar.exe" }
if (-not $javac -and $env:JAVA_HOME) {
    $c = Join-Path $env:JAVA_HOME "bin\javac.exe"
    if (Test-Path $c) {
        $ver = (& $c -version 2>&1 | Out-String)
        if ($ver -match "javac (1\.)?(9|1[0-9]|[2-9][0-9])\.") { $javac = $c; $jarExe = Join-Path $env:JAVA_HOME "bin\jar.exe" }
    }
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
& $javac --release 8 -encoding UTF-8 -Xlint:none -cp "$Mohist" -d $OutDir $sources
if ($LASTEXITCODE -ne 0) { throw "Ошибка компиляции (javac exit=$LASTEXITCODE)" }

$JarPath = Join-Path $PluginDir "Hats-1.0.0.jar"
if (Test-Path $JarPath) { Remove-Item $JarPath -Force }
& $jarExe cf $JarPath -C $OutDir . -C (Join-Path $PluginDir "res") .
if ($LASTEXITCODE -ne 0) { throw "Ошибка упаковки (jar exit=$LASTEXITCODE)" }

Write-Host "Собрано: $JarPath"

if ($Deploy) {
    $dst = Join-Path $Server "plugins\Hats-1.0.0.jar"
    Copy-Item $JarPath $dst -Force
    Write-Host "Установлено: $dst"
}
