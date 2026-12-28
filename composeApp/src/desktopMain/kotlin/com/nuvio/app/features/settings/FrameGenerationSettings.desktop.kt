package com.nuvio.app.features.settings

import com.nuvio.app.features.player.desktop.DesktopPlayerFrameGenerationStorage
import com.nuvio.app.features.player.desktop.NativePlayerBridge
import com.nuvio.app.isWindows

internal actual object FrameGenerationSettings {
    private const val DlssInstalled = 1
    private const val VfgInstalled = 2

    actual fun installedMethods(): List<FrameGenerationMethod> {
        if (!isWindows) return emptyList()
        val installed = runCatching {
            NativePlayerBridge.ensureLoaded()
            NativePlayerBridge.frameGenerationMethods()
        }.getOrDefault(0)
        return FrameGenerationMethod.entries.filter { method ->
            installed and (if (method == FrameGenerationMethod.Dlss) DlssInstalled else VfgInstalled) != 0
        }
    }

    actual fun load(): FrameGenerationPreferences = DesktopPlayerFrameGenerationStorage.load()

    actual fun save(preferences: FrameGenerationPreferences) = DesktopPlayerFrameGenerationStorage.save(preferences)
}
