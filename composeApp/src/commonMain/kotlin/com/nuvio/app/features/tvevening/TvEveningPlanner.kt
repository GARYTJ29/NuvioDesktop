package com.nuvio.app.features.tvevening

import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import com.nuvio.app.features.cloud.CloudLibraryContentType
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.TvEveningOrder
import com.nuvio.app.features.watchprogress.isSeriesTypeForContinueWatching
import kotlin.math.pow
import kotlin.random.Random

internal const val TV_EVENING_DEFAULT_RUNTIME_MINUTES = 45
internal const val TV_EVENING_TOLERANCE_MINUTES = 15

/** Episodes newer than this often have no good source yet, so only a new releases evening picks them. */
internal const val TV_EVENING_MIN_AGE_MS = 48 * 60 * 60_000L

/** One episode of the evening, with the minutes still left to watch. */
data class TvEveningEpisode(
    val item: ContinueWatchingItem,
    val minutes: Int,
)

data class TvEveningPlan(
    val episodes: List<TvEveningEpisode>,
    /** Takes over when an episode of the evening turns out to have no source. */
    val reserve: TvEveningEpisode? = null,
) {
    val totalMinutes: Int get() = episodes.sumOf { it.minutes }
}

/** The next aired episode of every show being watched, most recently watched show first. */
internal fun tvEveningCandidates(
    items: List<ContinueWatchingItem>,
    lastWatchedAt: Map<String, Long>,
    nowMs: Long,
): List<ContinueWatchingItem> = items
    .filter { it.isTvEveningEligible(nowMs) }
    .distinctBy { it.parentMetaId }
    .sortedByDescending { lastWatchedAt[it.parentMetaId] ?: 0L }

private fun ContinueWatchingItem.isTvEveningEligible(nowMs: Long): Boolean {
    if (seasonNumber == null || episodeNumber == null || videoId.isBlank() || isPremiere) return false
    if (!parentMetaType.isSeriesTypeForContinueWatching() || parentMetaType == CloudLibraryContentType) return false
    // An episode already started has a source, however new it is.
    if (!isNextUp) return true
    return hasAiredBy(nowMs)
}

private fun ContinueWatchingItem.hasAiredBy(epochMs: Long): Boolean =
    released?.let(::parseEpisodeReleaseEpochMs)?.let { it <= epochMs } == true

/**
 * Puts [candidates], given most recently watched first, in the order an evening picks them.
 * [releaseRank] is a show's place among the new releases, or null when it has none.
 */
internal fun orderTvEvening(
    candidates: List<ContinueWatchingItem>,
    order: TvEveningOrder,
    nowMs: Long,
    random: Random = Random.Default,
    releaseRank: (ContinueWatchingItem) -> Int?,
): List<ContinueWatchingItem> {
    if (order == TvEveningOrder.NEW_RELEASES) return candidates.sortedBy { releaseRank(it) ?: Int.MAX_VALUE }
    val settled = candidates
        .filter { !it.isNextUp || it.hasAiredBy(nowMs - TV_EVENING_MIN_AGE_MS) }
        .ifEmpty { candidates }
    return when (order) {
        TvEveningOrder.RANDOM -> settled.shuffled(random)
        // A weighted shuffle: the show watched n-th most recently has a weight of 1/n.
        TvEveningOrder.MIX -> settled
            .mapIndexed { index, item -> item to random.nextDouble().pow(index + 1) }
            .sortedByDescending { it.second }
            .map { it.first }
        else -> settled
    }
}

/** Minutes left of an episode that runs [runtimeMinutes], taking a partly watched one into account. */
internal fun ContinueWatchingItem.minutesLeft(runtimeMinutes: Int?): Int {
    val runtime = runtimeMinutes?.takeIf { it > 0 }
        ?: (durationMs / 60_000L).toInt().takeIf { it > 0 }
        ?: TV_EVENING_DEFAULT_RUNTIME_MINUTES
    val watched = if (isNextUp) 0f else progressFraction.coerceIn(0f, 1f)
    return (runtime * (1f - watched)).toInt().coerceAtLeast(1)
}

/**
 * Fills [targetMinutes] with [candidates] in order, at most [TV_EVENING_TOLERANCE_MINUTES] over. An
 * episode that does not fit is passed over for a later one that does; when none fits, the first plays.
 */
internal fun planTvEvening(candidates: List<TvEveningEpisode>, targetMinutes: Int): TvEveningPlan {
    val picked = ArrayList<TvEveningEpisode>()
    var total = 0
    for (candidate in candidates) {
        if (total >= targetMinutes) break
        if (total + candidate.minutes > targetMinutes + TV_EVENING_TOLERANCE_MINUTES) continue
        picked += candidate
        total += candidate.minutes
    }
    if (picked.isEmpty()) candidates.firstOrNull()?.let(picked::add)
    return TvEveningPlan(episodes = picked, reserve = candidates.firstOrNull { it !in picked })
}
