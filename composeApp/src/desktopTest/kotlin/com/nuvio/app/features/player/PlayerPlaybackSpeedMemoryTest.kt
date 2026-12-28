package com.nuvio.app.features.player

import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class PlayerPlaybackSpeedMemoryTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val storedSpeeds = PlayerTrackPreferenceStorage.loadPlaybackSpeeds()

    @Before
    fun clearSpeeds() = PlayerTrackPreferenceStorage.savePlaybackSpeeds("[]")

    @After
    fun cleanup() {
        PlayerTrackPreferenceStorage.savePlaybackSpeeds(storedSpeeds ?: "[]")
        scope.cancel()
    }

    @Test
    fun chosenSpeedIsRestoredForTheNextPlayerOfTheSeries() {
        // Not handled by the runtime, so the desktop controller still applies the speed itself.
        assertFalse(runtime(RecordingController()).handlePlayerControlsEvent("setPlaybackSpeed", 1.75))

        val next = RecordingController()
        runtime(next).restoreRememberedPlaybackSpeed()

        assertEquals(listOf(1.75f), next.speeds)
    }

    @Test
    fun heldSpeedIsNotRemembered() {
        runtime(RecordingController()).handlePlayerControlsEvent("setPlaybackSpeedTemporary", 2.0)

        assertNull(PlayerPlaybackSpeedMemory.recall("tt2026"))
    }

    @Test
    fun normalSpeedForgetsTheSeries() {
        PlayerPlaybackSpeedMemory.remember("tt2026", 2f)
        PlayerPlaybackSpeedMemory.remember("tt2026", 1f)

        assertNull(PlayerPlaybackSpeedMemory.recall("tt2026"))
    }

    @Test
    fun onlyTheTwentyMostRecentlyWatchedAreKept() {
        repeat(20) { PlayerPlaybackSpeedMemory.remember("show-$it", 1.5f) }
        PlayerPlaybackSpeedMemory.recall("show-0")
        PlayerPlaybackSpeedMemory.remember("show-20", 2f)

        assertEquals(1.5f, PlayerPlaybackSpeedMemory.recall("show-0"))
        assertNull(PlayerPlaybackSpeedMemory.recall("show-1"))
        assertEquals(2f, PlayerPlaybackSpeedMemory.recall("show-20"))
    }

    private fun runtime(controller: RecordingController) = PlayerScreenRuntime(
        PlayerScreenArgs(
            profileId = 1,
            title = "Series",
            sourceUrl = "https://example.com/episode-1.mp4",
            sourceAudioUrl = null,
            sourceHeaders = emptyMap(),
            sourceResponseHeaders = emptyMap(),
            streamType = null,
            providerName = "Test",
            streamTitle = "Episode 1",
            streamSubtitle = null,
            initialBingeGroup = null,
            pauseDescription = null,
            onBack = {},
            onOpenInExternalPlayer = null,
            onOpenExternalUrl = null,
            modifier = Modifier,
            logo = null,
            poster = null,
            background = null,
            seasonNumber = 1,
            episodeNumber = 1,
            episodeTitle = "Episode 1",
            episodeThumbnail = null,
            contentType = "series",
            videoId = "tt2026:1:1",
            parentMetaId = "tt2026",
            parentMetaType = "series",
            providerAddonId = "test",
            torrentInfoHash = null,
            torrentFileIdx = null,
            torrentFilename = null,
            torrentTrackers = emptyList(),
            initialPositionMs = 0L,
            initialProgressFraction = null,
        ),
    ).apply {
        scope = this@PlayerPlaybackSpeedMemoryTest.scope
        // No audio tracks here, so forced subtitles would hold back the automatic pick.
        playerSettingsUiState = PlayerSettingsUiState(
            preferredSubtitleLanguage = "en",
            subtitleStyle = SubtitleStyleState(useForcedSubtitles = false),
        )
        playerController = controller
        playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false)
    }

    private class RecordingController(
        subtitleTracks: List<SubtitleTrack> = emptyList(),
    ) : PlayerEngineController {
        val subtitleUrls = mutableListOf<String>()
        val subtitleSelections = mutableListOf<Int>()
        var tracks = subtitleTracks

        override fun setSubtitleUri(url: String) {
            subtitleUrls += url
        }

        override fun selectSubtitleTrack(index: Int) {
            subtitleSelections += index
            tracks = tracks.map { track -> track.copy(isSelected = track.index == index) }
        }

        var audio = emptyList<AudioTrack>()

        override fun getAudioTracks() = audio
        override fun getSubtitleTracks() = tracks
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun seekBy(offsetMs: Long) = Unit
        override fun retry() = Unit
        val speeds = mutableListOf<Float>()

        override fun setPlaybackSpeed(speed: Float) {
            speeds += speed
        }
        override fun applyAudioLanguagePreferences(languages: List<String>) = Unit
        override fun selectAudioTrack(index: Int) = Unit
        override fun clearExternalSubtitle() = Unit
        override fun clearExternalSubtitleAndSelect(trackIndex: Int) = selectSubtitleTrack(trackIndex)
    }
}
