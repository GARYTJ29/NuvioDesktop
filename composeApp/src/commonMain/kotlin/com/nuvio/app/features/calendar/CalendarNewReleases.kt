package com.nuvio.app.features.calendar

import androidx.compose.runtime.Immutable
import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs

internal const val NEW_RELEASE_WINDOW_MS = 30 * CALENDAR_DAY_MS
internal const val NEW_RELEASE_LIMIT = 30

/** A followed show with [episodeCount] recently aired episodes that are not watched yet. */
@Immutable
data class CalendarNewRelease(
    val contentId: String,
    val contentType: String,
    val name: String,
    val poster: String?,
    val background: String?,
    val episodeCount: Int,
    val latestReleasedAt: Long,
)

/**
 * Shows with unwatched episodes aired within [NEW_RELEASE_WINDOW_MS], in the order of [series], which
 * puts recently watched shows first.
 */
internal fun calendarNewReleases(
    series: List<CalendarSeries>,
    nowMs: Long,
    isWatched: (CalendarEntry) -> Boolean,
): List<CalendarNewRelease> = series.mapNotNull { show ->
    val name = show.name.ifBlank { show.contentId }
    val releases = show.episodes.mapNotNull { episode ->
        val releasedAt = parseEpisodeReleaseEpochMs(episode.released) ?: return@mapNotNull null
        if (releasedAt > nowMs || releasedAt < nowMs - NEW_RELEASE_WINDOW_MS) return@mapNotNull null
        CalendarEntry(
            key = "${show.contentId}|${episode.videoId}",
            contentId = show.contentId,
            contentType = show.contentType,
            name = name,
            poster = show.poster,
            background = show.background,
            episode = episode,
            releasedAt = releasedAt,
        ).takeUnless(isWatched)
    }
    if (releases.isEmpty()) return@mapNotNull null
    CalendarNewRelease(
        contentId = show.contentId,
        contentType = show.contentType,
        name = name,
        poster = show.poster,
        background = show.background,
        episodeCount = releases.size,
        latestReleasedAt = releases.maxOf { it.releasedAt },
    )
}
    // The same show can be followed under two ids.
    .distinctBy { it.name.lowercase() to it.latestReleasedAt }
    .take(NEW_RELEASE_LIMIT)
