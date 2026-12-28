package com.nuvio.app.features.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.nuvio.app.isWindows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** How generated frames are made. [id] is stored and shared with player_bridge.cpp and controls.js. */
internal enum class FrameGenerationMethod(
    val id: Int,
    val label: StringResource,
    val description: StringResource,
) {
    VfgLow(1, Res.string.settings_playback_frame_generation_vfg_low, Res.string.settings_playback_frame_generation_vfg_low_desc),
    VfgMedium(2, Res.string.settings_playback_frame_generation_vfg_medium, Res.string.settings_playback_frame_generation_vfg_medium_desc),
    VfgHigh(3, Res.string.settings_playback_frame_generation_vfg_high, Res.string.settings_playback_frame_generation_vfg_high_desc),
    Dlss(0, Res.string.settings_playback_frame_generation_dlss, Res.string.settings_playback_frame_generation_dlss_desc),
}

internal data class FrameGenerationPreferences(
    /** 0 = off, 2..4. */
    val multiplier: Int = 0,
    /** Null until the user picks one: VFG Medium if installed, else DLSS. */
    val method: FrameGenerationMethod? = null,
    val reduceFlicker: Boolean = false,
    val repairEdges: Boolean = false,
)

/** Kept per machine, not synced: it depends on this PC's GPU. The player's FG button changes the same values. */
internal expect object FrameGenerationSettings {
    /**
     * Methods whose NVIDIA files are installed, on a PC with an NVIDIA GPU; empty hides the feature.
     * Slow on first use, so not for the UI thread.
     */
    fun installedMethods(): List<FrameGenerationMethod>
    fun load(): FrameGenerationPreferences
    fun save(preferences: FrameGenerationPreferences)
}

/** What plays when [wanted] is chosen, as resolveFrameGenerationMethod in player_bridge.cpp decides it. */
internal fun effectiveFrameGenerationMethod(
    wanted: FrameGenerationMethod?,
    installed: List<FrameGenerationMethod>,
): FrameGenerationMethod = when {
    wanted != null && wanted in installed -> wanted
    FrameGenerationMethod.VfgMedium in installed -> FrameGenerationMethod.VfgMedium
    else -> FrameGenerationMethod.Dlss
}

@Composable
internal fun FrameGenerationSettingsSection(isTablet: Boolean) {
    if (!isWindows) return
    val installed by produceState(emptyList<FrameGenerationMethod>()) {
        value = withContext(Dispatchers.Default) { FrameGenerationSettings.installedMethods() }
    }
    if (installed.isEmpty()) return

    var preferences by remember { mutableStateOf(FrameGenerationSettings.load()) }
    var showMultiplierDialog by remember { mutableStateOf(false) }
    var showMethodDialog by remember { mutableStateOf(false) }
    val method = effectiveFrameGenerationMethod(preferences.method, installed)
    val change = { changed: FrameGenerationPreferences ->
        preferences = changed
        FrameGenerationSettings.save(changed)
    }

    SettingsSection(
        title = stringResource(Res.string.settings_playback_frame_generation_section),
        isTablet = isTablet,
    ) {
        SettingsGroup(isTablet = isTablet) {
            SettingsNavigationRow(
                title = stringResource(Res.string.settings_playback_frame_generation),
                description = frameGenerationMultiplierLabel(preferences.multiplier),
                isTablet = isTablet,
                onClick = { showMultiplierDialog = true },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsNavigationRow(
                title = stringResource(Res.string.settings_playback_frame_generation_method),
                description = stringResource(method.label),
                isTablet = isTablet,
                onClick = { showMethodDialog = true },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_playback_frame_generation_flicker),
                description = stringResource(Res.string.settings_playback_frame_generation_flicker_desc),
                checked = preferences.reduceFlicker,
                isTablet = isTablet,
                onCheckedChange = { change(preferences.copy(reduceFlicker = it)) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_playback_frame_generation_edges),
                description = stringResource(Res.string.settings_playback_frame_generation_edges_desc),
                checked = preferences.repairEdges,
                isTablet = isTablet,
                onCheckedChange = { change(preferences.copy(repairEdges = it)) },
            )
        }
    }

    if (showMultiplierDialog) {
        SettingsChoiceDialog(
            title = stringResource(Res.string.settings_playback_frame_generation),
            options = listOf(0, 2, 3, 4),
            selected = preferences.multiplier,
            label = { frameGenerationMultiplierLabel(it) },
            onSelect = {
                change(preferences.copy(multiplier = it))
                showMultiplierDialog = false
            },
            onDismiss = { showMultiplierDialog = false },
        )
    }
    if (showMethodDialog) {
        SettingsChoiceDialog(
            title = stringResource(Res.string.settings_playback_frame_generation_method),
            options = installed,
            selected = method,
            label = { stringResource(it.label) },
            description = { stringResource(it.description) },
            onSelect = {
                change(preferences.copy(method = it))
                showMethodDialog = false
            },
            onDismiss = { showMethodDialog = false },
        )
    }
}

@Composable
private fun frameGenerationMultiplierLabel(multiplier: Int): String =
    if (multiplier < 2) {
        stringResource(Res.string.settings_playback_frame_generation_off)
    } else {
        stringResource(Res.string.settings_playback_frame_generation_multiplier, multiplier)
    }
