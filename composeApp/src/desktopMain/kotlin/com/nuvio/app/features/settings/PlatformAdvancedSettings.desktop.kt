package com.nuvio.app.features.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.nuvio.app.controller.audio.ControllerSoundSettings
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.features.gamepad.DesktopControllerSettings
import com.nuvio.app.features.player.desktop.DesktopHostOs
import com.nuvio.app.features.power.IdleScope
import com.nuvio.app.features.power.PowerAction
import com.nuvio.app.features.power.PowerMenu
import com.nuvio.app.features.power.PowerSettings
import com.nuvio.app.features.power.PowerSettingsStore
import com.nuvio.app.features.power.label
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_advanced_controller_sounds
import nuvio.composeapp.generated.resources.settings_advanced_controller_sounds_description
import nuvio.composeapp.generated.resources.settings_advanced_section_controller
import nuvio.composeapp.generated.resources.settings_advanced_section_power
import nuvio.composeapp.generated.resources.settings_power_idle
import nuvio.composeapp.generated.resources.settings_power_idle_action
import nuvio.composeapp.generated.resources.settings_power_idle_action_description
import nuvio.composeapp.generated.resources.settings_power_idle_description
import nuvio.composeapp.generated.resources.settings_power_idle_minutes
import nuvio.composeapp.generated.resources.settings_power_idle_minutes_description
import nuvio.composeapp.generated.resources.settings_power_idle_prompt
import nuvio.composeapp.generated.resources.settings_power_idle_prompt_description
import nuvio.composeapp.generated.resources.settings_power_idle_scope
import nuvio.composeapp.generated.resources.settings_power_idle_scope_description
import nuvio.composeapp.generated.resources.settings_power_idle_scope_everywhere
import nuvio.composeapp.generated.resources.settings_power_idle_scope_player
import nuvio.composeapp.generated.resources.settings_power_idle_scope_playing
import nuvio.composeapp.generated.resources.settings_power_menu
import nuvio.composeapp.generated.resources.settings_power_menu_description
import nuvio.composeapp.generated.resources.settings_advanced_controller_input
import nuvio.composeapp.generated.resources.settings_advanced_controller_input_description
import nuvio.composeapp.generated.resources.settings_controller_virtual_keyboard
import nuvio.composeapp.generated.resources.settings_controller_virtual_keyboard_description
import org.jetbrains.compose.resources.stringResource

internal actual fun LazyListScope.platformAdvancedSettingsContent(isTablet: Boolean) {
    item { ControllerSettingsSection(isTablet) }
    if (DesktopHostOs.current == DesktopHostOs.WINDOWS) {
        item { PowerSettingsSection(isTablet) }
    }
}

@Composable
private fun PowerSettingsSection(isTablet: Boolean) {
    val settings by PowerSettingsStore.state.collectAsState()
    val idle = settings.idleEnabled
    SettingsSection(
        title = stringResource(Res.string.settings_advanced_section_power),
        isTablet = isTablet,
    ) {
        SettingsGroup(isTablet = isTablet) {
            SettingsNavigationRow(
                title = stringResource(Res.string.settings_power_menu),
                description = stringResource(Res.string.settings_power_menu_description),
                isTablet = isTablet,
                onClick = { PowerMenu.toggle() },
            )
            SettingsGroupDivider(isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_power_idle),
                description = stringResource(Res.string.settings_power_idle_description),
                checked = idle,
                isTablet = isTablet,
                onCheckedChange = PowerSettingsStore::setIdleEnabled,
            )
            SettingsGroupDivider(isTablet)
            SettingsChipRow(
                title = stringResource(Res.string.settings_power_idle_scope),
                description = stringResource(Res.string.settings_power_idle_scope_description),
                isTablet = isTablet,
            ) {
                IdleScope.entries.forEach { scope ->
                    Chip(
                        label = stringResource(
                            when (scope) {
                                IdleScope.Playing -> Res.string.settings_power_idle_scope_playing
                                IdleScope.Player -> Res.string.settings_power_idle_scope_player
                                IdleScope.Everywhere -> Res.string.settings_power_idle_scope_everywhere
                            },
                        ),
                        selected = settings.idleScope == scope,
                        enabled = idle,
                        onClick = { PowerSettingsStore.setIdleScope(scope) },
                    )
                }
            }
            SettingsGroupDivider(isTablet)
            ChoiceRow(
                title = stringResource(Res.string.settings_power_idle_minutes),
                description = stringResource(Res.string.settings_power_idle_minutes_description),
                isTablet = isTablet,
                options = PowerSettings.IdleMinuteOptions,
                selected = settings.idleMinutes,
                enabled = idle,
                label = { "$it min" },
                onSelect = PowerSettingsStore::setIdleMinutes,
            )
            SettingsGroupDivider(isTablet)
            ChoiceRow(
                title = stringResource(Res.string.settings_power_idle_prompt),
                description = stringResource(Res.string.settings_power_idle_prompt_description),
                isTablet = isTablet,
                options = PowerSettings.IdlePromptSecondOptions,
                selected = settings.idlePromptSeconds,
                enabled = idle,
                label = { "$it s" },
                onSelect = PowerSettingsStore::setIdlePromptSeconds,
            )
            SettingsGroupDivider(isTablet)
            SettingsChipRow(
                title = stringResource(Res.string.settings_power_idle_action),
                description = stringResource(Res.string.settings_power_idle_action_description),
                isTablet = isTablet,
            ) {
                PowerAction.entries.forEach { action ->
                    Chip(
                        label = stringResource(action.label),
                        selected = settings.idleAction == action,
                        enabled = idle,
                        onClick = { PowerSettingsStore.setIdleAction(action) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ControllerSettingsSection(isTablet: Boolean) {
    val settings by DesktopControllerSettings.state.collectAsState()
    val soundsEnabledFlow = remember {
        ControllerSoundSettings.ensureLoaded()
        ControllerSoundSettings.enabled
    }
    val soundsEnabled by soundsEnabledFlow.collectAsState()
    SettingsSection(
        title = stringResource(Res.string.settings_advanced_section_controller),
        isTablet = isTablet,
    ) {
        SettingsGroup(isTablet = isTablet) {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_advanced_controller_input),
                description = stringResource(Res.string.settings_advanced_controller_input_description),
                checked = settings.enabled,
                isTablet = isTablet,
                onCheckedChange = DesktopControllerSettings::setEnabled,
            )
            SettingsGroupDivider(isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_controller_virtual_keyboard),
                description = stringResource(Res.string.settings_controller_virtual_keyboard_description),
                checked = settings.virtualKeyboard,
                enabled = settings.enabled,
                isTablet = isTablet,
                onCheckedChange = DesktopControllerSettings::setVirtualKeyboard,
            )
            SettingsGroupDivider(isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_advanced_controller_sounds),
                description = stringResource(Res.string.settings_advanced_controller_sounds_description),
                checked = soundsEnabled,
                isTablet = isTablet,
                onCheckedChange = ControllerSoundSettings::setEnabled,
            )
        }
    }
}

@Composable
internal fun ChoiceRow(
    title: String,
    description: String,
    isTablet: Boolean,
    options: List<Int>,
    selected: Int,
    enabled: Boolean,
    label: (Int) -> String,
    onSelect: (Int) -> Unit,
) {
    SettingsChipRow(
        title = title,
        description = description,
        isTablet = isTablet,
    ) {
        options.forEach { option ->
            Chip(
                label = label(option),
                selected = selected == option,
                enabled = enabled,
                onClick = { onSelect(option) },
            )
        }
    }
}
