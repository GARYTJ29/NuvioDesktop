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
    }
    val internal = copy(externalPlayerEnabled = false)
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

object StreamAutoPlayPolicy {
    fun isEffectivelyEnabled(settings: PlayerSettingsUiState): Boolean {
        if (settings.streamReuseLastLinkEnabled) return true
        if (settings.streamAutoPlayReuseBingeGroup && settings.streamAutoPlayPreferBingeGroup) return true

        return when (settings.streamAutoPlayMode) {
            StreamAutoPlayMode.MANUAL -> false
            StreamAutoPlayMode.FIRST_STREAM -> true
            StreamAutoPlayMode.REGEX_MATCH -> isRegexSelectionConfigured(settings.streamAutoPlayRegex)
        }
    }

    fun isRegexSelectionConfigured(regexPattern: String): Boolean {
        val pattern = regexPattern.trim()
        if (pattern.isEmpty() || !pattern.any { it.isLetterOrDigit() }) return false
        return runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.isSuccess
    }
}
