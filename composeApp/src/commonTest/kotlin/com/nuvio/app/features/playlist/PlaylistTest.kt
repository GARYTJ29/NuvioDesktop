package com.nuvio.app.features.playlist

import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.player.toNextEpisodeInfo
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PlaylistTest {
    private val entries = listOf(entry("a", 1), entry("movie"), entry("a", 2))

    @Test
    fun addingAShowAgainQueuesItsFollowingEpisode() {
        val episodes = (1..3).map { MetaVideo(id = "a:1:$it", title = "E$it", season = 1, episode = it) }
        fun next(vararg queued: Int) =
            nextPlaylistEpisode("a", episodes, 1, queued.mapTo(mutableSetOf()) { playlistKey("a", 1, it) })?.episode
        assertEquals(2, next())
        assertEquals(3, next(2))
        assertNull(next(2, 3))
        assertEquals(1, nextPlaylistEpisode("a", episodes, -1, emptySet())?.episode)
    }

    @Test
    fun movingKeepsEveryEntry() {
        assertEquals(listOf(null, 2, 1), entries.moved(entries[0].key, entries[2].key)?.map { it.episode })
        assertNull(entries.moved("missing", entries[0].key))
    }

    @Test
    fun planStartsAtTheChosenEntryAndResumesOnlyUnfinishedOnes() {
        val plan = entries.toPlaybackPlan(entries[1].key) { progress(it, completed = it.episode == 2) }
        assertEquals(listOf("movie", "a"), plan.episodes.map { it.item.parentMetaId })
        assertEquals(listOf(60_000L, 0L), plan.episodes.map { it.item.resumePositionMs })
        assertNull(plan.reserve)
    }

    @Test
    fun movieCanBeUpNext() {
        val next = assertNotNull(entries.toPlaybackPlan(entries[1].key) { null }.episodes.first().toNextEpisodeInfo())
        assertNull(next.season)
        assertEquals("movie", next.title)
    }

    @Test
    fun defaultNameTakesTheFirstFreeNumber() {
        assertEquals("My Playlist", defaultPlaylistName("My Playlist", emptyList()))
        assertEquals("My Playlist 2", defaultPlaylistName("My Playlist", listOf("my playlist", "Anime")))
        assertEquals("My Playlist 2", defaultPlaylistName("My Playlist", listOf("My Playlist", "My Playlist 3")))
    }

    @Test
    fun theOldSingleListBecomesTheFirstPlaylist() {
        val json = Json { ignoreUnknownKeys = true }
        assertEquals(
            listOf(Playlist(id = 1, name = "", entries = entries)),
            decodePlaylists(json, json.encodeToString(entries)),
        )
        val named = listOf(Playlist(3, "Anime", entries), Playlist(4, "Empty", emptyList()))
        assertEquals(named, decodePlaylists(json, json.encodeToString(named)))
        assertEquals(emptyList(), decodePlaylists(json, "broken"))
    }

    private fun entry(id: String, episode: Int? = null) = PlaylistEntry(
        contentId = id,
        contentType = if (episode == null) "movie" else "series",
        videoId = if (episode == null) id else "$id:1:$episode",
        title = id,
        season = episode?.let { 1 },
        episode = episode,
    )

    private fun progress(entry: PlaylistEntry, completed: Boolean) = WatchProgressEntry(
        contentType = entry.contentType,
        parentMetaId = entry.contentId,
        parentMetaType = entry.contentType,
        videoId = entry.videoId,
        title = entry.title,
        seasonNumber = entry.season,
        episodeNumber = entry.episode,
        lastPositionMs = 60_000L,
        durationMs = 600_000L,
        lastUpdatedEpochMs = 1L,
        isCompleted = completed,
    )
}
