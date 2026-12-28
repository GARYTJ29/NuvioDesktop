@echo off
REM ---------------------------------------------------------------------------
REM Builds Nuvio Desktop for Windows and produces dist\NuvioDesktop\NuvioDesktop.exe
REM
REM Usage:  scripts\build.bat [release] [clean] [msi] [safe]
REM   release  use createReleaseDistributable instead of createDistributable
REM   clean    run :composeApp:clean first (forces a full rebuild)
REM   msi      also build the MSI installer (needs WiX Toolset 3.x on PATH)
REM   safe     disable fast incremental Kotlin compilation (see below)
REM
REM Fast incremental compilation: by default Kotlin 2.x throws away incremental
REM state and recompiles the whole module (~300k lines, ~90s) whenever a file
REM in a shared source set (commonMain, fullCommonMain, ...) changes - see
REM KT-62686. Dev builds opt in to Kotlin's incremental optimizations for
REM multiplatform, so a one-line edit recompiles only the affected files (~1s).
REM The upstream rebuild exists because expect/actual edits can in rare cases
REM compile incrementally to a stale result. If a build behaves strangely after
REM changing an expect/actual declaration, rerun with "clean". Release builds
REM always use the safe mode.
REM
REM Requirements (see scripts\README-build.md):
REM   - JDK 25+ (found automatically, see "Java check" below)
REM   - Visual Studio Build Tools with the C++ x64 toolchain (player bridge DLL)
REM   - Microsoft.Web.WebView2 NuGet package in %USERPROFILE%\.nuget\packages
REM ---------------------------------------------------------------------------
setlocal EnableExtensions

set "ROOT=%~dp0.."
pushd "%ROOT%" || exit /b 1
set "ROOT=%CD%"

set "TASK=createDistributable"
set "RELEASE_DIR=main"
set "DO_CLEAN=0"
set "DO_MSI=0"
set "FAST_IC=1"

:parse
if "%~1"=="" goto parsed
if /i "%~1"=="release" (set "TASK=createReleaseDistributable" & set "RELEASE_DIR=main-release" & set "FAST_IC=0")
if /i "%~1"=="clean" set "DO_CLEAN=1"
if /i "%~1"=="msi" set "DO_MSI=1"
if /i "%~1"=="safe" set "FAST_IC=0"
shift
goto parse
:parsed

set "GRADLE_ARGS="
if "%FAST_IC%"=="1" set "GRADLE_ARGS=-Pkotlin.internal.incremental.enableUnsafeOptimizationsForMultiplatform=true"

REM --- Java check -------------------------------------------------------------
REM The desktop app needs JDK %MIN_JDK%+ (upstream's desktop release builds use 25;
REM the code calls JDK 19+ APIs, and jpackage bundles the build JDK as the app's
REM runtime). The first JDK found that is new enough is used for this build only:
REM   1. NUVIO_JAVA_HOME   2. JAVA_HOME
REM   3. %ProgramFiles%\Eclipse Adoptium, Microsoft, Java, Zulu  4. %USERPROFILE%\.jdks
REM JAVA_HOME can stay pointed at JDK 17 for Android work.
set "MIN_JDK=25"
set "BUILD_JDK="
if defined NUVIO_JAVA_HOME call :try_jdk "%NUVIO_JAVA_HOME%"
if not defined BUILD_JDK if defined JAVA_HOME call :try_jdk "%JAVA_HOME%"
if not defined BUILD_JDK for %%R in ("%ProgramFiles%\Eclipse Adoptium" "%ProgramFiles%\Microsoft" "%ProgramFiles%\Java" "%ProgramFiles%\Zulu" "%USERPROFILE%\.jdks") do (
    if exist "%%~R" for /d %%J in ("%%~R\*") do if not defined BUILD_JDK call :try_jdk "%%~J"
)
if not defined BUILD_JDK (
    echo [build] No JDK %MIN_JDK% or newer found.
    echo [build]          Install one, for example:  winget install EclipseAdoptium.Temurin.25.JDK
    echo [build]          or set NUVIO_JAVA_HOME to a JDK %MIN_JDK%+ folder.
    goto :fail
)
set "JAVA_HOME=%BUILD_JDK%"
set "PATH=%BUILD_JDK%\bin;%PATH%"
echo [build] Using JDK %BUILD_JDK_VERSION% at %BUILD_JDK%

REM Java checks HTTPS against its own certificate list, which lacks the root
REM certificate of antivirus or proxy software that inspects HTTPS; Gradle then
REM fails to download new dependencies with "PKIX path building failed". Use the
REM Windows certificate store instead, the same one curl and browsers trust.
REM Certificates are still verified. Applies to this build's JVMs only.
REM Gradle daemons started without it are not reused (their JVM options differ).
set "JAVA_TOOL_OPTIONS=-Djavax.net.ssl.trustStoreType=Windows-ROOT %JAVA_TOOL_OPTIONS%"

REM --- Backend config (local-only, git-ignored) ----------------------------------
REM Reads KEY=VALUE lines from scripts\nuvio.local.env (see nuvio.local.env.example)
REM and exports them so Gradle bakes them into SupabaseConfig. Lines starting with
REM # are comments. Without this file the build has no backend: no account sync,
REM no Continue Watching from the cloud, no profile avatars.
set "LOCAL_ENV=%ROOT%\scripts\nuvio.local.env"
if exist "%LOCAL_ENV%" (
    echo [build] Loading backend config from scripts\nuvio.local.env
    for /f "usebackq eol=# tokens=1,* delims==" %%A in ("%LOCAL_ENV%") do (
        if not "%%B"=="" set "%%A=%%B"
    )
)
if not defined NUVIO_SUPABASE_URL (
    echo [build] WARNING: NUVIO_SUPABASE_URL is not set. The build will have no backend.
    echo [build]          Copy scripts\nuvio.local.env.example to scripts\nuvio.local.env and fill it in.
)

REM --- Gradle build -----------------------------------------------------------
REM clean runs in the same Gradle invocation, which saves a second
REM daemon/configuration round trip.
set "TASKS=:composeApp:%TASK%"
if "%DO_CLEAN%"=="1" set "TASKS=:composeApp:clean %TASKS%"

if "%FAST_IC%"=="1" (echo [build] Fast incremental Kotlin compilation: on) else (echo [build] Fast incremental Kotlin compilation: off)
echo [build] Running %TASKS% ...
call "%ROOT%\gradlew.bat" %TASKS% %GRADLE_ARGS% || goto :fail

set "APP_SRC=%ROOT%\composeApp\build\compose\binaries\%RELEASE_DIR%\app\Nuvio"
if not exist "%APP_SRC%\Nuvio.exe" (
    echo [build] Expected "%APP_SRC%\Nuvio.exe" was not produced.
    goto :fail
)

REM --- Stage dist\NuvioDesktop with the launcher renamed -----------------------
REM jpackage's launcher reads app\<exe name>.cfg, so the .cfg must be renamed too.
REM /MIR copies only files that changed since the last build (usually one jar)
REM and removes stale ones, instead of re-copying the whole ~300MB image. The
REM launcher and its .cfg are excluded from the mirror - excluded files are
REM also never purged - and copied under their new names afterwards.
set "DIST=%ROOT%\dist\NuvioDesktop"
echo [build] Staging %DIST% ...
robocopy "%APP_SRC%" "%DIST%" /MIR /XF Nuvio.exe Nuvio.cfg NuvioDesktop.exe NuvioDesktop.cfg nvngx_dlssg.dll nvngx_dlssg.LICENSE.txt Get-NVIDIA-FrameGen.cmd get-nvidia-framegen.ps1 /XD nvidia-vfg /NFL /NDL /NJH /NJS /NP >nul
if errorlevel 8 (
    echo [build] robocopy failed.
    goto :fail
)
REM jpackage marks the launcher read-only, which copy /y cannot overwrite.
if exist "%DIST%\NuvioDesktop.exe" del /f /q "%DIST%\NuvioDesktop.exe" || goto :fail
copy /y "%APP_SRC%\Nuvio.exe" "%DIST%\NuvioDesktop.exe" >nul || goto :fail
copy /y "%APP_SRC%\app\Nuvio.cfg" "%DIST%\app\NuvioDesktop.cfg" >nul || goto :fail
REM Older builds staged a plain copy; drop any leftover original names.
if exist "%DIST%\Nuvio.exe" del /f /q "%DIST%\Nuvio.exe"
if exist "%DIST%\app\Nuvio.cfg" del /q "%DIST%\app\Nuvio.cfg"

REM --- Frame generation runtimes ---------------------------------------------------
REM NVIDIA's files are not bundled in the app jar. The player looks for them next
REM to NuvioDesktop.exe (nvngx_dlssg.dll for DLSS, the nvidia-vfg folder for VFG),
REM offers only what it finds, and hides frame generation without any.
REM Get-NVIDIA-FrameGen.cmd downloads both into vendor\. The robocopy above
REM excludes them, so /MIR doesn't purge them; they are refreshed here.
set "DLSSG_DLL=%ROOT%\vendor\dlss-sdk\lib\Windows_x86_64\rel\nvngx_dlssg.dll"
if exist "%DLSSG_DLL%" (
    copy /y "%DLSSG_DLL%" "%DIST%\nvngx_dlssg.dll" >nul || goto :fail
    if exist "%ROOT%\vendor\dlss-sdk\LICENSE.txt" copy /y "%ROOT%\vendor\dlss-sdk\LICENSE.txt" "%DIST%\nvngx_dlssg.LICENSE.txt" >nul
    echo [build] Copied nvngx_dlssg.dll ^(DLSS frame generation^)
) else (
    echo [build] nvngx_dlssg.dll not found: no DLSS frame generation. Get-NVIDIA-FrameGen.cmd downloads it.
)
set "VFG_DIR=%ROOT%\vendor\nvidia-vfg"
if exist "%VFG_DIR%\NVVideoEffects.dll" (
    robocopy "%VFG_DIR%" "%DIST%\nvidia-vfg" /E /NFL /NDL /NJH /NJS /NP >nul
    if errorlevel 8 goto :fail
    echo [build] Copied nvidia-vfg ^(VFG frame generation^)
) else (
    echo [build] NVIDIA VFG not found: no VFG frame generation. Get-NVIDIA-FrameGen.cmd downloads it.
)
REM For people who get this folder without NVIDIA's files.
copy /y "%ROOT%\Get-NVIDIA-FrameGen.cmd" "%DIST%\Get-NVIDIA-FrameGen.cmd" >nul || goto :fail
copy /y "%ROOT%\scripts\get-nvidia-framegen.ps1" "%DIST%\get-nvidia-framegen.ps1" >nul || goto :fail

REM --- Optional MSI -------------------------------------------------------------
if "%DO_MSI%"=="1" (
    if /i "%TASK%"=="createReleaseDistributable" (set "MSI_TASK=packageReleaseMsi") else (set "MSI_TASK=packageMsi")
    echo [build] Running :composeApp:%MSI_TASK% ...
    call "%ROOT%\gradlew.bat" :composeApp:%MSI_TASK% %GRADLE_ARGS% || goto :fail
)

echo.
echo [build] Done.
echo [build] Executable: %DIST%\NuvioDesktop.exe
popd
endlocal & exit /b 0

:fail
echo.
echo [build] FAILED.
popd
endlocal & exit /b 1

REM --- :try_jdk <folder> ----------------------------------------------------------
REM Sets BUILD_JDK and BUILD_JDK_VERSION when <folder> is a JDK of at least
REM MIN_JDK, read from its "release" file (JAVA_VERSION="25.0.5").
:try_jdk
set "CAND=%~1"
if not exist "%CAND%\bin\java.exe" exit /b 0
if not exist "%CAND%\bin\jpackage.exe" exit /b 0
if not exist "%CAND%\release" exit /b 0
set "CAND_VERSION="
for /f "usebackq tokens=2 delims==" %%V in (`findstr /b "JAVA_VERSION=" "%CAND%\release"`) do set "CAND_VERSION=%%~V"
if not defined CAND_VERSION exit /b 0
set "CAND_MAJOR="
for /f "tokens=1 delims=." %%M in ("%CAND_VERSION%") do set "CAND_MAJOR=%%M"
set /a CAND_MAJOR_NUM=CAND_MAJOR 2>nul
if %CAND_MAJOR_NUM% GEQ %MIN_JDK% (
    set "BUILD_JDK=%CAND%"
    set "BUILD_JDK_VERSION=%CAND_VERSION%"
)
exit /b 0
