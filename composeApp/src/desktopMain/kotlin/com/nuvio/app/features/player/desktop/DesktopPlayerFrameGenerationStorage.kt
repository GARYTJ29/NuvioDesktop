package com.nuvio.app.features.player.desktop

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.settings.FrameGenerationMethod
import com.nuvio.app.features.settings.FrameGenerationPreferences

/**
 * Frame generation as chosen with the player's FG button or in the settings.
 * Kept per machine, not synced: it depends on this PC's GPU.
 */
internal object DesktopPlayerFrameGenerationStorage {
    private const val MultiplierKey = "frame_generation_multiplier"
    private const val MethodKey = "frame_generation_method"
    private const val OptionsKey = "frame_generation_options"
    private const val MaxMultiplier = 4

    // Shared with player_bridge.cpp and controls.js.
    private const val ReduceFlicker = 1
    private const val RepairEdges = 2
    private const val MethodNeverChosen = -1

    private val store = DesktopStorage.store("nuvio_player_runtime")

    fun load(): FrameGenerationPreferences {
        val options = store.getInt(OptionsKey) ?: 0
        return FrameGenerationPreferences(
            multiplier = store.getInt(MultiplierKey)?.coerceFrameGenerationMultiplier() ?: 0,
            method = store.getInt(MethodKey)?.let { id -> FrameGenerationMethod.entries.find { it.id == id } },
            reduceFlicker = options and ReduceFlicker != 0,
            repairEdges = options and RepairEdges != 0,
        )
    }

    fun save(preferences: FrameGenerationPreferences) {
        saveMultiplier(preferences.multiplier)
        preferences.method?.let { saveMethod(it.id) }
        saveOptions(preferences.optionBits())
    }

    fun saveMultiplier(multiplier: Int) {
        store.putInt(MultiplierKey, multiplier.coerceFrameGenerationMultiplier())
    }

    fun saveMethod(method: Int) {
        store.putInt(MethodKey, method)
    }

    fun saveOptions(options: Int) {
        store.putInt(OptionsKey, options)
    }

    /** Hands the stored choice to the native bridge, for the next player it creates. */
    fun applyToNextPlayer() {
        val preferences = load()
        NativePlayerBridge.setFrameGenerationPreference(
            preferences.multiplier,
            preferences.method?.id ?: MethodNeverChosen,
            preferences.optionBits(),
        )
    }

    private fun FrameGenerationPreferences.optionBits(): Int =
        (if (reduceFlicker) ReduceFlicker else 0) or (if (repairEdges) RepairEdges else 0)

    private fun Int.coerceFrameGenerationMultiplier(): Int =
        if (this < 2) 0 else coerceAtMost(MaxMultiplier)
}
