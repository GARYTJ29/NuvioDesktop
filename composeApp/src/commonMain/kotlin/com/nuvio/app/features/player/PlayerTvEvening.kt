package com.nuvio.app.features.player

import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.tvevening.TvEveningEpisode

/** Playback as part of a TV Evening: [next] belongs to another show, or is null for the last episode. */
internal class PlayerTvEvening(
    val next: NextEpisodeInfo?,
    val playNext: () -> Unit,
)

internal fun TvEveningEpisode.toNextEpisodeInfo(): NextEpisodeInfo? {
    val season = item.seasonNumber ?: return null
    val episode = item.episodeNumber ?: return null
    return NextEpisodeInfo(
        videoId = item.videoId,
        season = season,
        episode = episode,
        title = listOfNotNull(item.title, item.episodeTitle?.takeIf { it.isNotBlank() }).joinToString(" - "),
        thumbnail = item.episodeThumbnail ?: item.background ?: item.poster,
        overview = item.pauseDescription,
        released = item.released,
        hasAired = true,
        isWatched = false,
        unairedMessage = null,
    )
}
