package com.nuvio.app.features.streams

import com.nuvio.app.features.player.PlayerSettingsUiState

internal fun StreamsUiState.shouldShowAutoPlayLoading(
    expectedRequestToken: String,
    settings: PlayerSettingsUiState,
    manualSelection: Boolean,
): Boolean =
    if (requestToken == expectedRequestToken && autoPlayDecided) {
        showDirectAutoPlayOverlay
    } else {
        // Smart ranking works in the open, over the source list; what else may start playback still loads.
        val loadingSettings = if (settings.showsSmartPick) {
            settings.copy(streamAutoPlayMode = StreamAutoPlayMode.MANUAL)
        } else {
            settings
        }
        !manualSelection && StreamAutoPlayPolicy.isEffectivelyEnabled(loadingSettings)
    }

internal fun StreamsUiState.shouldUseLandscapeAutoPlayLoading(
    expectedRequestToken: String,
    settings: PlayerSettingsUiState,
    manualSelection: Boolean,
): Boolean =
    !manualSelection &&
        settings.streamAutoPlayMode != StreamAutoPlayMode.MANUAL &&
        requestToken == expectedRequestToken &&
        autoPlayDecided &&
        isDirectAutoPlayFlow &&
        showDirectAutoPlayOverlay

internal fun List<AddonStreamGroup>.areAutoPlaySourcesLoaded(
    source: StreamAutoPlaySource,
    installedAddonIds: Set<String>,
): Boolean = none { group ->
    group.isLoading && when (source) {
        StreamAutoPlaySource.ALL_SOURCES -> true
        StreamAutoPlaySource.INSTALLED_ADDONS_ONLY -> group.addonId in installedAddonIds
        StreamAutoPlaySource.ENABLED_PLUGINS_ONLY -> group.addonId !in installedAddonIds
    }
}

/**
 * Whether smart ranking can pick without waiting for the addons still loading: the ones ranked on
 * purpose have answered and nothing arrived for a moment, or the best one has and nothing arrived
 * for longer. [quietMs] is the time since anything arrived.
 */
internal fun List<AddonStreamGroup>.isSettledForSmartPick(rules: SmartRankingSettings, quietMs: Long): Boolean {
    if (none { it.streams.isNotEmpty() }) return false
    val ranked = filter { SmartStreamRanking.isRankedByName(it.addonName, rules.addonOrder) }
    if (ranked.isNotEmpty() && ranked.none { it.isLoading } && quietMs >= rules.settleSeconds * 1_000f) return true
    if (rules.idleSeconds <= 0 || quietMs < rules.idleSeconds * 1_000L) return false
    val best = SmartStreamRanking.addonOrder(rules.addonOrder, map { it.addonName }).first()
    return none { it.addonName == best && it.isLoading }
}
