package com.nuvio.app.features.player

import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.tvevening.TvEveningEpisode

/** Playback as part of a TV Evening or the playlist: [next] is any title, or null for the last one. */
internal class PlayerTvEvening(
    val next: NextEpisodeInfo?,
    val playNext: () -> Unit,
)

internal fun TvEveningEpisode.toNextEpisodeInfo(): NextEpisodeInfo {
    val isEpisode = item.seasonNumber != null && item.episodeNumber != null
    return NextEpisodeInfo(
        videoId = item.videoId,
        season = item.seasonNumber.takeIf { isEpisode },
        episode = item.episodeNumber.takeIf { isEpisode },
        title = listOfNotNull(item.title, item.episodeTitle?.takeIf { it.isNotBlank() }).joinToString(" - "),
        thumbnail = item.episodeThumbnail ?: item.background ?: item.poster,
        overview = item.pauseDescription,
        released = item.released,
        hasAired = true,
        // Only episodes have their artwork blurred while unwatched.
        isWatched = !isEpisode,
        unairedMessage = null,
    )
}
