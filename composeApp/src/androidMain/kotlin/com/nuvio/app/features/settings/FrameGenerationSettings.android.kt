package com.nuvio.app.features.settings

internal actual object FrameGenerationSettings {
    actual fun installedMethods(): List<FrameGenerationMethod> = emptyList()
    actual fun load(): FrameGenerationPreferences = FrameGenerationPreferences()
    actual fun save(preferences: FrameGenerationPreferences) = Unit
}
