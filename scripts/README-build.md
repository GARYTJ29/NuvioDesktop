# Building Nuvio Desktop on Windows

```bat
scripts\build.bat            :: debug-ish distributable  -> dist\NuvioDesktop\NuvioDesktop.exe
scripts\build.bat release    :: release distributable
scripts\build.bat clean      :: full rebuild
scripts\build.bat msi        :: also builds the MSI installer (needs WiX 3.x)
scripts\run.bat              :: run from Gradle without packaging
```

## What it does

1. Runs `:composeApp:createDistributable` (or `createReleaseDistributable`). Gradle compiles the
   Kotlin code, builds `player_bridge.dll` with MSVC against WebView2, bundles libmpv and the
   engine DLL, and jpackage produces `composeApp\build\compose\binaries\main\app\Nuvio\Nuvio.exe`.
2. Copies that folder to `dist\NuvioDesktop\` and renames `Nuvio.exe` to `NuvioDesktop.exe`
   (and `app\Nuvio.cfg` to `app\NuvioDesktop.cfg`, which the launcher requires).

Ship or run the whole `dist\NuvioDesktop` folder; the exe does not work alone.

## Requirements

- JDK 25+ (`build.bat` finds it in `NUVIO_JAVA_HOME`, `JAVA_HOME` or the usual install folders, so `JAVA_HOME` can stay on JDK 17 for Android). Install with `winget install EclipseAdoptium.Temurin.25.JDK`.
- Visual Studio Build Tools with the "C++ x64 build tools" workload
- `Microsoft.Web.WebView2` NuGet package in `%USERPROFILE%\.nuget\packages`
  (or pass `-Pnuvio.webview2.dir=...` via `gradle.properties`)
- `composeApp\src\desktopMain\native\windows\runtime\libmpv-2.dll` (already in the repo)
- `composeApp\src\desktopMain\native\windows\thumbfast\`: seek-bar hover thumbnails.
  `thumbfast.lua` (in the repo) is a fork of [thumbfast](https://github.com/po5/thumbfast)
  (MPL 2.0) with a background timeline cache. `mpv.exe` (~113 MB, mpv is GPL/LGPL) is the
  standalone player it spawns to decode frames. It is **not** in the repo (git-ignored), so put
  a Windows `mpv.exe` build in that folder yourself. Both are bundled flat next to `libmpv-2.dll`.
  If either is missing the player still works, just without thumbnails. Set
  `NUVIO_THUMBFAST=0` to turn previews off at runtime.
- Optional, for frame generation on NVIDIA RTX 40/50: run `Get-NVIDIA-FrameGen.cmd` in the repo
  root once. It downloads NVIDIA VFG (`vendor\nvidia-vfg`) and DLSS (`vendor\dlss-sdk`) from
  NVIDIA, checks their signatures, and `build.bat` copies them into `dist\NuvioDesktop`. They are
  NVIDIA's files under NVIDIA's licences, so they are git-ignored and must not be redistributed.
  The player offers only the methods whose files it finds and hides frame generation without any.
  `build.bat` also puts the `.cmd` next to the exe, where it installs straight into that folder.
- WiX Toolset 3.x only for the `msi` option
