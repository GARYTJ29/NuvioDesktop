package com.nuvio.app.features.tvevening

import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.parseRuntimeMinutes
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

private const val RUNTIME_BATCH_SIZE = 6
private const val MAX_CANDIDATES = 36
private const val RUNTIME_TIMEOUT_MS = 8_000L

/** An evening being played. [index] is the episode on screen. */
data class TvEveningSession(
    val episodes: List<TvEveningEpisode>,
    val index: Int = 0,
    val reserve: TvEveningEpisode? = null,
) {
    val current: TvEveningEpisode get() = episodes[index]
    val next: TvEveningEpisode? get() = episodes.getOrNull(index + 1)
}

/** Holds the evening being played. Used from the UI thread only. */
object TvEveningRepository {
    var session: TvEveningSession? = null
        private set
    private var fullscreenBefore: Boolean? = null

    suspend fun plan(candidates: List<ContinueWatchingItem>, targetMinutes: Int): TvEveningPlan {
        val timed = ArrayList<TvEveningEpisode>()
        for (batch in candidates.take(MAX_CANDIDATES).chunked(RUNTIME_BATCH_SIZE)) {
            timed += coroutineScope {
                batch.map { item -> async { TvEveningEpisode(item, item.minutesLeft(runtimeMinutes(item))) } }.awaitAll()
            }
            val plan = planTvEvening(timed, targetMinutes)
            if (plan.totalMinutes >= targetMinutes && plan.reserve != null) break
        }
        return planTvEvening(timed, targetMinutes)
    }

    fun start(plan: TvEveningPlan): TvEveningEpisode? {
        clear()
        val first = plan.episodes.firstOrNull() ?: return null
        session = TvEveningSession(episodes = plan.episodes, reserve = plan.reserve)
        return first
    }

    /**
     * Moves on from the episode at [fromIndex] and returns the next one, or null at the end of the
     * evening. A screen already left behind asks with an old index, which changes nothing.
     */
    fun advance(fromIndex: Int, sourceMissing: Boolean = false): TvEveningEpisode? {
        var active = session?.takeIf { it.index == fromIndex } ?: return null
        val reserve = active.reserve
        if (sourceMissing && reserve != null) {
            active = active.copy(episodes = active.episodes + reserve, reserve = null)
        }
        if (active.next == null) return null
        val moved = active.copy(index = active.index + 1)
        session = moved
        return moved.current
    }

    /** Whether the app was fullscreen before the evening began, to go back to when it is left. */
    internal fun fullscreenBeforeEvening(current: Boolean): Boolean =
        fullscreenBefore ?: current.also { fullscreenBefore = it }

    fun clear() {
        session = null
        fullscreenBefore = null
    }

    private suspend fun runtimeMinutes(item: ContinueWatchingItem): Int? = withTimeoutOrNull(RUNTIME_TIMEOUT_MS) {
        val meta = try {
            MetaDetailsRepository.fetch(item.parentMetaType, item.parentMetaId, cacheResult = false)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        meta?.videos
            ?.firstOrNull { it.season == item.seasonNumber && it.episode == item.episodeNumber }
            ?.runtime
            ?.takeIf { it > 0 }
            ?: parseRuntimeMinutes(meta?.runtime)
    }
}
