@echo off
rem Downloads the NVIDIA files that frame generation needs (about 200 MB) from
rem NVIDIA's own servers. Run it once, here in the source folder (then run
rem scripts\build.bat) or next to NuvioDesktop.exe. They are NVIDIA's files under
rem NVIDIA's licences, so Nuvio doesn't contain them. Without them the player
rem works as usual, just without frame generation.
rem Options: -Only VFG, -Only DLSS, -Force
setlocal
set "SCRIPT=%~dp0scripts\get-nvidia-framegen.ps1"
if not exist "%SCRIPT%" set "SCRIPT=%~dp0get-nvidia-framegen.ps1"
powershell -NoProfile -ExecutionPolicy Bypass -File "%SCRIPT%" %*
set "RESULT=%ERRORLEVEL%"
echo.
if not defined NUVIO_NO_PAUSE pause
exit /b %RESULT%
