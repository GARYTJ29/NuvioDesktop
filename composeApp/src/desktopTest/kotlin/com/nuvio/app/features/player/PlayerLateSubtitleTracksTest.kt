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
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/** The engine can report playback before it lists the embedded subtitles; these tests delay that list. */
class PlayerLateSubtitleTracksTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val clock = TestTimeSource()
    private val embedded = listOf(
        SubtitleTrack(index = 0, id = "1", label = "Spanish", language = "spa"),
        SubtitleTrack(index = 1, id = "2", label = "CR_English", language = "eng"),
    )

    @Before
    fun clearPreference() = PlayerTrackPreferenceStorage.save("tt2026", PersistedPlayerTrackPreference())

    @After
    fun cleanup() {
        clearPreference()
        scope.cancel()
    }

    @Test
    fun embeddedSubtitleListedShortlyAfterLoadingBeatsReadyAddons() {
        val controller = RecordingController()
        val runtime = runtime(controller)
        runtime.addonSubtitles = listOf(addonSubtitle("en"))

        runtime.refreshTracks()
        clock += 900.milliseconds
        runtime.refreshTracks()
        assertTrue(controller.subtitleUrls.isEmpty())
        assertFalse(runtime.preferredSubtitleSelectionApplied)

        controller.tracks = embedded
        runtime.refreshTracks()

        assertEquals(1, runtime.selectedSubtitleIndex)
        assertEquals(listOf(1), controller.subtitleSelections)
        assertTrue(controller.subtitleUrls.isEmpty())
    }

    @Test
    fun embeddedSubtitleIsPickedWithoutWaitingForAddons() {
        val controller = RecordingController(embedded)
        val runtime = runtime(controller)
        runtime.isLoadingAddonSubtitles = true

        runtime.refreshTracks()

        assertEquals(1, runtime.selectedSubtitleIndex)
    }

    @Test
    fun addonIsPickedOnceTheWaitForEmbeddedSubtitlesEnds() {
        val controller = RecordingController()
        val runtime = runtime(controller)
        runtime.addonSubtitles = listOf(addonSubtitle("fr"), addonSubtitle("en"))

        runtime.refreshTracks()
        assertTrue(controller.subtitleUrls.isEmpty())
        clock += 2.seconds
        runtime.refreshTracks()

        assertEquals(listOf(addonSubtitle("en").url), controller.subtitleUrls)
    }

    @Test
    fun addonIsNotHeldBackWhenEmbeddedSubtitlesAreListedInOtherLanguages() {
        val controller = RecordingController(embedded.take(1))
        val runtime = runtime(controller)
        runtime.addonSubtitles = listOf(addonSubtitle("en"))

        runtime.refreshTracks()

        assertEquals(listOf(addonSubtitle("en").url), controller.subtitleUrls)
    }

    @Test
    fun embeddedSubtitleListedAfterTheWaitReplacesTheAutomaticAddon() {
        val controller = RecordingController()
        val runtime = runtime(controller)
        runtime.addonSubtitles = listOf(addonSubtitle("en"))
        runtime.refreshTracks()
        clock += 3.seconds
        runtime.refreshTracks()
        assertTrue(runtime.useCustomSubtitles)

        controller.tracks = embedded
        runtime.refreshTracks()
        runtime.refreshTracks()

        assertEquals(1, runtime.selectedSubtitleIndex)
        assertFalse(runtime.useCustomSubtitles)
        assertEquals(1, controller.subtitleSelections.count { it == 1 })
    }

    @Test
    fun embeddedSubtitleListedAfterSettlingOnNoneIsStillPicked() {
        val controller = RecordingController()
        val runtime = runtime(controller)
        runtime.refreshTracks()
        clock += 3.seconds
        runtime.refreshTracks()
        assertTrue(runtime.preferredSubtitleSelectionApplied)

        controller.tracks = embedded
        runtime.refreshTracks()

        assertEquals(1, runtime.selectedSubtitleIndex)
    }

    @Test
    fun lateEmbeddedSubtitleNeverReplacesTheUsersAddon() {
        val controller = RecordingController()
        val runtime = runtime(controller)
        val french = addonSubtitle("fr")
        runtime.addonSubtitles = listOf(french)
        runtime.refreshTracks()
        runtime.selectAddonSubtitleByUser(french)

        controller.tracks = embedded
        runtime.refreshTracks()

        assertEquals(french.selectionKey, runtime.selectedAddonSubtitleId)
        assertTrue(controller.subtitleSelections.isEmpty())
    }

    @Test
    fun rememberedEmbeddedSubtitleIsRestoredWhenItsListArrivesLate() {
        val controller = RecordingController()
        val runtime = runtime(controller)
        runtime.persistInternalSubtitlePreference(embedded[0])
        runtime.addonSubtitles = listOf(addonSubtitle("en"))

        runtime.refreshTracks()
        clock += 3.seconds
        runtime.refreshTracks()
        assertEquals(listOf(addonSubtitle("en").url), controller.subtitleUrls)

        controller.tracks = embedded
        runtime.refreshTracks()

        assertEquals(0, runtime.selectedSubtitleIndex)
        assertFalse(runtime.useCustomSubtitles)
    }

    @Test
    fun addonPickedInAnEarlierEpisodeIsUsedAgainInsteadOfTheEmbeddedSubtitle() {
        rememberAddonFromEarlierEpisode()
        val controller = RecordingController(embedded)
        val runtime = runtime(controller)
        val other = addonSubtitle("en").copy(id = "other", url = "https://other.example/en.srt", addonName = "Other")
        val same = addonSubtitle("en")
        runtime.isLoadingAddonSubtitles = true

        // Nothing is picked until the remembered add-on answers.
        runtime.refreshTracks()
        runtime.addonSubtitles = listOf(other)
        runtime.refreshTracks()
        assertTrue(controller.subtitleSelections.isEmpty())
        assertTrue(controller.subtitleUrls.isEmpty())

        runtime.addonSubtitles = listOf(other, same)
        runtime.refreshTracks()
        runtime.isLoadingAddonSubtitles = false
        runtime.refreshTracks()

        assertEquals(listOf(same.url), controller.subtitleUrls)
        assertEquals(same.selectionKey, runtime.selectedAddonSubtitleId)
        assertTrue(controller.subtitleSelections.isEmpty())
    }

    @Test
    fun embeddedSubtitleIsUsedWhenNoAddonHasTheRememberedLanguage() {
        rememberAddonFromEarlierEpisode()
        val controller = RecordingController(embedded)
        val runtime = runtime(controller)
        runtime.addonSubtitles = listOf(addonSubtitle("fr"))

        runtime.refreshTracks()

        assertEquals(1, runtime.selectedSubtitleIndex)
        assertTrue(controller.subtitleUrls.isEmpty())
    }

    private fun rememberAddonFromEarlierEpisode() = PlayerTrackPreferenceStorage.save(
        "tt2026",
        PersistedPlayerTrackPreference(
            subtitleType = PersistedSubtitleSelectionType.ADDON,
            subtitleLanguage = "en",
            subtitleName = "en",
            addonSubtitleId = "earlier-episode",
            addonSubtitleUrl = "https://example.com/earlier-episode-en.srt",
            addonSubtitleItemId = "tt2026:1:0|1|0",
            addonSubtitleAddonName = "Test",
        ),
    )

    @Test
    fun movieWithEnglishAudioStartsWithEnglishSubtitlesByDefault() {
        val controller = RecordingController(embedded)
        controller.audio = listOf(AudioTrack(index = 0, id = "1", label = "English", language = "eng", isSelected = true))
        val runtime = runtime(controller)
        runtime.playerSettingsUiState = PlayerSettingsUiState(preferredSubtitleLanguage = "en")

        // The first pass settles the audio track, the next one picks the subtitles.
        runtime.refreshTracks()
        runtime.refreshTracks()

        assertEquals(1, runtime.selectedSubtitleIndex)
    }

    private fun addonSubtitle(language: String) = AddonSubtitle(
        id = "addon-$language",
        url = "https://example.com/episode-1-$language.srt",
        language = language,
        display = language,
        addonName = "Test",
    )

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
        scope = this@PlayerLateSubtitleTracksTest.scope
        // No audio tracks here, so forced subtitles would hold back the automatic pick.
        playerSettingsUiState = PlayerSettingsUiState(
            preferredSubtitleLanguage = "en",
            subtitleStyle = SubtitleStyleState(useForcedSubtitles = false),
        )
        playerController = controller
        trackClock = clock
        embeddedSubtitleWait = 2.seconds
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
        override fun setPlaybackSpeed(speed: Float) = Unit
        override fun applyAudioLanguagePreferences(languages: List<String>) = Unit
        override fun selectAudioTrack(index: Int) = Unit
        override fun clearExternalSubtitle() = Unit
        override fun clearExternalSubtitleAndSelect(trackIndex: Int) = selectSubtitleTrack(trackIndex)
    }
}
