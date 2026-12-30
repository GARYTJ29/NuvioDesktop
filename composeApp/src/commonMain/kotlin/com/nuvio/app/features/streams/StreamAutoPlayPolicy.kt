package com.nuvio.app.features.streams

import com.nuvio.app.features.player.PlayerSettingsUiState

/**
 * Settings for playback that has to pick its own source and come back to the app when it ends: the
 * user's auto-play rules when they have any, the first playable source otherwise, in the built-in player.
 */
internal fun PlayerSettingsUiState.withForcedAutoPlay(): PlayerSettingsUiState {
    val hasOwnRules = when (streamAutoPlayMode) {
        StreamAutoPlayMode.MANUAL -> false
        StreamAutoPlayMode.FIRST_STREAM -> true
        StreamAutoPlayMode.REGEX_MATCH -> StreamAutoPlayPolicy.isRegexSelectionConfigured(streamAutoPlayRegex)
        StreamAutoPlayMode.SMART_RANKING -> true
    }
    // Nothing is asked before it plays, so the pick is not shown first either.
    val internal = copy(externalPlayerEnabled = false, smartRanking = smartRanking.copy(countdownSeconds = 0))
    return if (hasOwnRules) {
        internal
    } else {
        internal.copy(
            streamAutoPlayMode = StreamAutoPlayMode.FIRST_STREAM,
            streamAutoPlaySource = StreamAutoPlaySource.ALL_SOURCES,
            streamAutoPlaySelectedAddons = emptySet(),
            streamAutoPlaySelectedPlugins = emptySet(),
            streamAutoPlayRegex = "",
        )
    }
}

/** Whether the source list stays on screen and the pick is announced before it plays. */
internal val PlayerSettingsUiState.showsSmartPick: Boolean
    get() = streamAutoPlayMode == StreamAutoPlayMode.SMART_RANKING && smartRanking.countdownSeconds > 0

internal fun PlayerSettingsUiState.smartRankingContext(type: String?, episodeTitle: String?): SmartRankingContext =
    SmartRankingContext(
        settings = smartRanking,
        isMovie = type.equals("movie", ignoreCase = true),
        episodeName = episodeTitle,
    )

object StreamAutoPlayPolicy {
    fun isEffectivelyEnabled(settings: PlayerSettingsUiState): Boolean {
        if (settings.streamReuseLastLinkEnabled) return true
        if (settings.streamAutoPlayReuseBingeGroup && settings.streamAutoPlayPreferBingeGroup) return true

        return when (settings.streamAutoPlayMode) {
            StreamAutoPlayMode.MANUAL -> false
            StreamAutoPlayMode.FIRST_STREAM -> true
            StreamAutoPlayMode.REGEX_MATCH -> isRegexSelectionConfigured(settings.streamAutoPlayRegex)
            StreamAutoPlayMode.SMART_RANKING -> true
        }
    }

    fun isRegexSelectionConfigured(regexPattern: String): Boolean {
        val pattern = regexPattern.trim()
        if (pattern.isEmpty() || !pattern.any { it.isLetterOrDigit() }) return false
        return runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.isSuccess
    }
}
