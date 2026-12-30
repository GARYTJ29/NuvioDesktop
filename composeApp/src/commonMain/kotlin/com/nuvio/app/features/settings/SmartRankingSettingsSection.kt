package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.streams.SmartRankingCriterion
import com.nuvio.app.features.streams.SmartRankingLanguages
import com.nuvio.app.features.streams.SmartRankingSettings
import com.nuvio.app.features.streams.SmartStreamRanking
import com.nuvio.app.features.streams.StreamBlocklistRepository
import kotlin.math.roundToInt
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private enum class SmartRankingDialog { PRIORITY, ADDONS, QUALITIES, LANGUAGES, EXCLUDED_WORDS }

/** Sizes are set in half gigabytes. */
private const val SIZE_STEPS_PER_GB = 2

@Composable
internal fun SmartRankingSettingsSection(
    isTablet: Boolean,
    rules: SmartRankingSettings,
    addonNames: List<String>,
) {
    var dialog by remember { mutableStateOf<SmartRankingDialog?>(null) }
    val blocked by StreamBlocklistRepository.entries.collectAsStateWithLifecycle()
    val addonOrder = SmartStreamRanking.addonOrder(rules.addonOrder, addonNames)
    val criterionNames = SmartRankingCriterion.entries.associateWith { stringResource(it.labelRes) }
    val change = PlayerSettingsRepository::updateSmartRanking
    val notSet = stringResource(Res.string.settings_playback_not_set)

    @Composable
    fun DialogRow(title: StringResource, values: List<String>, target: SmartRankingDialog) {
        SettingsNavigationRow(
            title = stringResource(title),
            description = values.joinToString(", ").ifEmpty { notSet },
            isTablet = isTablet,
            onClick = { dialog = target },
        )
        SettingsGroupDivider(isTablet = isTablet)
    }

    @Composable
    fun SizeRow(title: StringResource, gigabytes: Float, maxGb: Int, onChange: (Float) -> Unit) {
        SettingsSliderRow(
            title = stringResource(title),
            value = (gigabytes * SIZE_STEPS_PER_GB).roundToInt(),
            valueText = { steps ->
                val text = if (steps % SIZE_STEPS_PER_GB == 0) "${steps / SIZE_STEPS_PER_GB}" else "${steps / 2f}"
                stringResource(Res.string.smart_ranking_size_gb, text)
            },
            valueRange = 0..maxGb * SIZE_STEPS_PER_GB,
            step = 1,
            isTablet = isTablet,
            onValueChange = { steps -> onChange(steps.toFloat() / SIZE_STEPS_PER_GB) },
        )
        SettingsGroupDivider(isTablet = isTablet)
    }

    @Composable
    fun SecondsRow(title: StringResource, seconds: Int, range: IntRange, onChange: (Int) -> Unit) {
        SettingsSliderRow(
            title = stringResource(title),
            value = seconds,
            valueText = { value ->
                if (value == 0) {
                    stringResource(Res.string.settings_playback_timeout_instant)
                } else {
                    stringResource(Res.string.settings_playback_timeout_seconds, value)
                }
            },
            valueRange = range,
            step = 1,
            isTablet = isTablet,
            onValueChange = onChange,
        )
        SettingsGroupDivider(isTablet = isTablet)
    }

    SettingsSection(title = stringResource(Res.string.smart_ranking_section), isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            DialogRow(Res.string.smart_ranking_priority, rules.fullPriority.map(criterionNames::getValue), SmartRankingDialog.PRIORITY)
            DialogRow(Res.string.smart_ranking_addons, addonOrder, SmartRankingDialog.ADDONS)
            DialogRow(Res.string.smart_ranking_qualities, rules.qualityOrder, SmartRankingDialog.QUALITIES)
            DialogRow(Res.string.smart_ranking_languages, rules.languageOrder, SmartRankingDialog.LANGUAGES)
            SettingsSwitchRow(
                title = stringResource(Res.string.smart_ranking_unknown_english),
                description = stringResource(Res.string.smart_ranking_unknown_english_description),
                checked = rules.unknownLanguageIsEnglish,
                isTablet = isTablet,
                onCheckedChange = { value -> change { it.copy(unknownLanguageIsEnglish = value) } },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.smart_ranking_cached_only),
                description = stringResource(Res.string.smart_ranking_cached_only_description),
                checked = rules.cachedOnly,
                isTablet = isTablet,
                onCheckedChange = { value -> change { it.copy(cachedOnly = value) } },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.smart_ranking_episode_name),
                description = stringResource(Res.string.smart_ranking_episode_name_description),
                checked = rules.matchEpisodeName,
                isTablet = isTablet,
                onCheckedChange = { value -> change { it.copy(matchEpisodeName = value) } },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSliderRow(
                title = stringResource(Res.string.smart_ranking_max_size),
                value = rules.maxSizeGb,
                valueText = { stringResource(Res.string.smart_ranking_size_gb, it.toString()) },
                valueRange = 1..100,
                step = 1,
                isTablet = isTablet,
                onValueChange = { value -> change { it.copy(maxSizeGb = value) } },
            )
            SettingsGroupDivider(isTablet = isTablet)
            // Moving one end of a range past the other takes the other along.
            SizeRow(Res.string.smart_ranking_movie_min, rules.idealMovieMinGb, 40) { value ->
                change { it.copy(idealMovieMinGb = value, idealMovieMaxGb = maxOf(value, it.idealMovieMaxGb)) }
            }
            SizeRow(Res.string.smart_ranking_movie_max, rules.idealMovieMaxGb, 40) { value ->
                change { it.copy(idealMovieMaxGb = value, idealMovieMinGb = minOf(value, it.idealMovieMinGb)) }
            }
            SizeRow(Res.string.smart_ranking_episode_min, rules.idealEpisodeMinGb, 20) { value ->
                change { it.copy(idealEpisodeMinGb = value, idealEpisodeMaxGb = maxOf(value, it.idealEpisodeMaxGb)) }
            }
            SizeRow(Res.string.smart_ranking_episode_max, rules.idealEpisodeMaxGb, 20) { value ->
                change { it.copy(idealEpisodeMaxGb = value, idealEpisodeMinGb = minOf(value, it.idealEpisodeMinGb)) }
            }
            DialogRow(Res.string.smart_ranking_excluded_words, rules.excludedWords, SmartRankingDialog.EXCLUDED_WORDS)
            SecondsRow(Res.string.smart_ranking_countdown, rules.countdownSeconds, 0..15) { value ->
                change { it.copy(countdownSeconds = value) }
            }
            SecondsRow(Res.string.smart_ranking_max_wait, rules.maxWaitSeconds, 1..30) { value ->
                change { it.copy(maxWaitSeconds = value) }
            }
            // Set in half seconds.
            SettingsSliderRow(
                title = stringResource(Res.string.smart_ranking_settle),
                value = (rules.settleSeconds * 2).roundToInt(),
                valueText = { stringResource(Res.string.settings_playback_timeout_seconds, it / 2f) },
                valueRange = 0..10,
                step = 1,
                isTablet = isTablet,
                onValueChange = { value -> change { it.copy(settleSeconds = value / 2f) } },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SecondsRow(Res.string.smart_ranking_idle, rules.idleSeconds, 1..15) { value ->
                change { it.copy(idleSeconds = value) }
            }
            SettingsNavigationRow(
                title = stringResource(Res.string.smart_ranking_clear_blocked),
                description = stringResource(Res.string.smart_ranking_clear_blocked_description, blocked.size),
                isTablet = isTablet,
                onClick = StreamBlocklistRepository::clear,
            )
        }
    }

    val close = { dialog = null }
    when (dialog) {
        null -> Unit
        SmartRankingDialog.PRIORITY -> OrderDialog(
            title = stringResource(Res.string.smart_ranking_priority),
            items = rules.fullPriority,
            label = criterionNames::getValue,
            onChange = { order -> change { it.copy(priority = order) } },
            onDismiss = close,
        )
        SmartRankingDialog.ADDONS -> OrderDialog(
            title = stringResource(Res.string.smart_ranking_addons),
            items = addonOrder,
            label = { it },
            onChange = { order -> change { it.copy(addonOrder = order) } },
            onDismiss = close,
        )
        SmartRankingDialog.QUALITIES -> OrderDialog(
            title = stringResource(Res.string.smart_ranking_qualities),
            items = rules.qualityOrder,
            available = SmartStreamRanking.qualityTiers,
            label = { it },
            onChange = { order -> change { it.copy(qualityOrder = order) } },
            onDismiss = close,
        )
        SmartRankingDialog.LANGUAGES -> OrderDialog(
            title = stringResource(Res.string.smart_ranking_languages),
            items = rules.languageOrder,
            available = SmartRankingLanguages.all.map { it.name },
            label = { it },
            onChange = { order -> change { it.copy(languageOrder = order) } },
            onDismiss = close,
        )
        SmartRankingDialog.EXCLUDED_WORDS -> ExcludedWordsDialog(
            words = rules.excludedWords,
            onSave = { words ->
                change { it.copy(excludedWords = words) }
                close()
            },
            onDismiss = close,
        )
    }
}

/** Puts [items] in order. With [available], they can also be removed, and added from it. */
@Composable
private fun <T> OrderDialog(
    title: String,
    items: List<T>,
    label: (T) -> String,
    onChange: (List<T>) -> Unit,
    onDismiss: () -> Unit,
    available: List<T>? = null,
) {
    fun moved(from: Int, to: Int): List<T> = items.toMutableList().apply { add(to, removeAt(from)) }

    DialogSurface(onDismissRequest = onDismiss, title = title) {
        Column(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            items.forEachIndexed { index, item ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${index + 1}. ${label(item)}",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    OrderButton(Icons.Rounded.KeyboardArrowUp, stringResource(Res.string.usenet_ranking_up), index > 0) {
                        onChange(moved(index, index - 1))
                    }
                    OrderButton(Icons.Rounded.KeyboardArrowDown, stringResource(Res.string.usenet_ranking_down), index < items.lastIndex) {
                        onChange(moved(index, index + 1))
                    }
                    if (available != null) {
                        OrderButton(Icons.Rounded.Close, stringResource(Res.string.usenet_ranking_remove)) {
                            onChange(items - item)
                        }
                    }
                }
            }
            available.orEmpty().filterNot { it in items }.forEach { item ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = label(item),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    OrderButton(Icons.Rounded.Add, stringResource(Res.string.smart_ranking_add)) { onChange(items + item) }
                }
            }
        }
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_done), onClick = onDismiss)
        }
    }
}

@Composable
private fun OrderButton(icon: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(icon, contentDescription = description)
    }
}

@Composable
private fun ExcludedWordsDialog(words: List<String>, onSave: (List<String>) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(words.joinToString(", ")) }
    DialogSurface(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.smart_ranking_excluded_words),
        message = stringResource(Res.string.smart_ranking_excluded_words_hint),
    ) {
        OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth())
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss)
            DialogButton(
                text = stringResource(Res.string.action_save),
                onClick = { onSave(text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()) },
                style = DialogButtonStyle.Primary,
            )
        }
    }
}

private val SmartRankingCriterion.labelRes: StringResource
    get() = when (this) {
        SmartRankingCriterion.ADDON -> Res.string.smart_ranking_criterion_addon
        SmartRankingCriterion.QUALITY -> Res.string.smart_ranking_criterion_quality
        SmartRankingCriterion.LANGUAGE -> Res.string.smart_ranking_criterion_language
        SmartRankingCriterion.EPISODE -> Res.string.smart_ranking_criterion_episode
        SmartRankingCriterion.SIZE -> Res.string.smart_ranking_criterion_size
    }
