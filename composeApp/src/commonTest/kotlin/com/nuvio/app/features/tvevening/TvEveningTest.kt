package com.nuvio.app.features.tvevening

import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import com.nuvio.app.features.calendar.CalendarEpisode
import com.nuvio.app.features.calendar.CalendarSeries
import com.nuvio.app.features.calendar.calendarNewReleases
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.TvEveningOrder
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvEveningTest {
    private val nowMs = parseEpisodeReleaseEpochMs("2026-12-17T12:00:00.000Z")!!

    @AfterTest
    fun clear() = TvEveningRepository.clear()

    @Test
    fun candidatesPutRecentlyWatchedFirstAndLeaveOutUnairedEpisodes() {
        val items = listOf(
            item("old"),
            item("recent"),
            item("unaired", released = "2026-12-18T12:00:00.000Z"),
            item("undated", released = null),
            item("paused", released = null, isNextUp = false),
        )
        val result = tvEveningCandidates(items, mapOf("old" to 1L, "recent" to 9L, "paused" to 5L), nowMs)
        assertEquals(listOf("recent", "paused", "old"), result.map { it.parentMetaId })
    }

    private val ordered = listOf(
        item("a"),
        item("b"),
        item("fresh", released = "2026-12-16T12:00:00.000Z"),
        item("c"),
    )

    private fun order(order: TvEveningOrder, random: Random = Random(1)) =
        orderTvEvening(ordered, order, nowMs, random) { listOf("fresh", "c").indexOf(it.parentMetaId).takeIf { i -> i >= 0 } }
            .map { it.parentMetaId }

    @Test
    fun newReleasesEveningFollowsTheRowAndOnlyItPicksFreshEpisodes() {
        assertEquals(listOf("fresh", "c", "a", "b"), order(TvEveningOrder.NEW_RELEASES))
        assertEquals(listOf("a", "b", "c"), order(TvEveningOrder.RECENTLY_WATCHED))
        assertEquals(setOf("a", "b", "c"), order(TvEveningOrder.RANDOM).toSet())
        assertEquals(setOf("a", "b", "c"), order(TvEveningOrder.MIX).toSet())
    }

    @Test
    fun mixFavoursRecentShowsAndRandomDoesNot() {
        val random = Random(7)
        fun firsts(mode: TvEveningOrder) = List(6000) { order(mode, random).first() }.groupingBy { it }.eachCount()
        val mix = firsts(TvEveningOrder.MIX)
        assertTrue(mix.getValue("a") > mix.getValue("b") && mix.getValue("b") > mix.getValue("c"))
        assertTrue(firsts(TvEveningOrder.RANDOM).values.all { it in 1800..2200 })
    }

    @Test
    fun planSkipsWhatDoesNotFitAndKeepsAReserve() {
        val plan = planTvEvening(listOf(episode("a", 45), episode("b", 90), episode("c", 25), episode("d", 45)), 60)
        assertEquals(listOf("a", "c"), plan.episodes.map { it.item.parentMetaId })
        assertEquals("b", plan.reserve?.item?.parentMetaId)
    }

    @Test
    fun planPlaysOneEpisodeWhenNoneFits() {
        assertEquals(listOf("a"), planTvEvening(listOf(episode("a", 120)), 60).episodes.map { it.item.parentMetaId })
    }

    @Test
    fun partlyWatchedEpisodeCountsOnlyWhatIsLeft() {
        assertEquals(30, item("a", isNextUp = false, progress = 0.5f).minutesLeft(60))
        assertEquals(45, item("a").minutesLeft(null))
    }

    @Test
    fun eveningAdvancesOncePerEpisodeAndUsesReserveForMissingSource() {
        TvEveningRepository.start(TvEveningPlan(listOf(episode("a", 45), episode("b", 45)), reserve = episode("c", 45)))
        assertEquals("b", TvEveningRepository.advance(0)?.item?.parentMetaId)
        assertNull(TvEveningRepository.advance(0))
        assertEquals("c", TvEveningRepository.advance(1, sourceMissing = true)?.item?.parentMetaId)
        assertNull(TvEveningRepository.advance(2))
    }

    @Test
    fun newReleasesCountRecentUnwatchedEpisodesInSeriesOrder() {
        val series = listOf(
            series("a", "2026-12-01", "2026-12-08", "2026-12-15", "2026-12-22"),
            series("b", "2026-12-16"),
            series("c", "2026-06-01"),
        )
        val result = calendarNewReleases(series, nowMs) { it.contentId == "a" && it.episode.episode == 1 }
        assertEquals(listOf("a" to 2, "b" to 1), result.map { it.contentId to it.episodeCount })
    }

    private fun episode(id: String, minutes: Int) = TvEveningEpisode(item(id), minutes)

    private fun series(id: String, vararg dates: String) = CalendarSeries(
        contentId = id,
        contentType = "series",
        name = "Show $id",
        episodes = dates.mapIndexed { i, date -> CalendarEpisode("$id:1:${i + 1}", 1, i + 1, released = date) },
        fetchedAt = 0L,
        nextRefreshAt = 0L,
    )

    private fun item(
        id: String,
        released: String? = "2026-12-01",
        isNextUp: Boolean = true,
        progress: Float = 0f,
    ) = ContinueWatchingItem(
        parentMetaId = id,
        parentMetaType = "series",
        videoId = "$id:1:2",
        title = id,
        subtitle = "",
        imageUrl = null,
        seasonNumber = 1,
        episodeNumber = 2,
        released = released,
        isNextUp = isNextUp,
        resumePositionMs = 0L,
        durationMs = 0L,
        progressFraction = progress,
    )
}
