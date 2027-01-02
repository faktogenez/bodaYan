@echo off
set "JDK=C:\Program Files\Eclipse Adoptium\jdk-17.0.21.9-hotspot\bin"
set "LIB=C:\Server_Skyblock\libraries\com\mohistmc\mohist\1.16.5-754b578e\mohist-1.16.5-754b578e-universal.jar"
set "PLUGINS=C:\Server_Skyblock\plugins"
set "HERE=%~dp0"
cd /d "%HERE%"

if not exist "%JDK%\javac.exe" (
  echo [ERROR] javac not found: %JDK%
  pause
  exit /b 1
)
if not exist "%LIB%" (
  echo [ERROR] Mohist library not found: %LIB%
  pause
  exit /b 1
)

if exist out rmdir /s /q out
mkdir out

echo [1/3] Compile...
"%JDK%\javac.exe" -proc:none -encoding UTF-8 --release 8 -cp "%LIB%" -d out src\ru\skyblock\petguard\PetGuard.java
if errorlevel 1 (
  echo [ERROR] Compile failed. Send the text above.
  pause
  exit /b 1
)

copy /y plugin.yml out\ >nul
copy /y config.yml out\ >nul

echo [2/3] Build jar...
cd out
"%JDK%\jar.exe" cf "%HERE%PetGuard.jar" .
cd ..
if errorlevel 1 (
  echo [ERROR] jar failed.
  pause
  exit /b 1
)

echo [3/3] Copy to plugins...
copy /y "%HERE%PetGuard.jar" "%PLUGINS%\PetGuard.jar" >nul
if errorlevel 1 (
  echo [ERROR] Copy to plugins failed.
  pause
  exit /b 1
)

echo.
echo DONE: PetGuard.jar is in %PLUGINS%
echo Now fully restart the server (restart.bat). Do not use /reload.
pause
