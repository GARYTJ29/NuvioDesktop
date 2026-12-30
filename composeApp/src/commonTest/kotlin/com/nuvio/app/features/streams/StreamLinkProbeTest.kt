package com.nuvio.app.features.streams

import com.nuvio.app.features.addons.RawHttpResponse
import com.nuvio.app.features.player.PlayerSettingsUiState
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val HASH = "65b6adffd0c000709bf5facba49330e5dfca6a09"
private const val OTHER_HASH = "9587043b19e45194344ce346ddc94dfd3bff4962"
private const val API_KEY = "secret-api-key"

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class StreamLinkProbeTest {
    private val hour = 60 * 60_000L

    private fun stream(
        host: String = "https://torrentio.strem.fun",
        service: String = "torbox",
        hash: String = HASH,
        index: String = "71",
    ) = StreamItem(
        name = "[TB+] Torrentio\n1080p",
        description = "The Simpsons S02E02 1080p\n👤 10 💾 700 MB",
        url = "$host/resolve/$service/$API_KEY/$hash/The%20Simpsons%20-%20S02E02.mkv/$index/The%20Simpsons%20-%20S02E02.mkv",
        addonName = "Torrentio TB",
        addonId = "addon:torrentio",
    )

    /** Answers on the test's clock: on a real thread, the skipped-over time limit always wins. */
    private fun TestScope.probe(location: String?, status: Int = 302, recorded: MutableList<DeadLinkReason> = mutableListOf()) =
        StreamLinkProbe(
            head = { url, _ -> RawHttpResponse(status, "", url, "", listOfNotNull(location?.let { "location" to it }).toMap()) },
            record = { _, reason -> recorded += reason },
            scope = backgroundScope,
        )

    @Test
    fun `every status clip is recognised`() = runTest {
        val clips = mapOf(
            "downloading_v3" to DeadLinkReason.DOWNLOADING,
            "download_failed_v3" to DeadLinkReason.FAILED,
            "failed_opening_v3" to DeadLinkReason.FAILED,
            "failed_unexpected_v3" to DeadLinkReason.FAILED,
            "failed_rar_v3" to DeadLinkReason.ARCHIVE,
            "failed_too_big_v2" to DeadLinkReason.TOO_BIG,
            "failed_infringement_v3" to DeadLinkReason.REMOVED,
            "failed_unavailable_v1" to DeadLinkReason.REMOVED,
            "failed_access_v3" to DeadLinkReason.ACCOUNT,
            "blocked_access_v2" to DeadLinkReason.ACCOUNT,
            "limits_exceeded_v2" to DeadLinkReason.ACCOUNT,
            "something_new_v9" to DeadLinkReason.FAILED,
        )
        clips.forEach { (clip, reason) ->
            val recorded = mutableListOf<DeadLinkReason>()
            assertEquals(reason, probe("https://torrentio.strem.fun/videos/$clip.mp4", recorded = recorded).deadReason(stream()), clip)
            assertEquals(listOf(reason), recorded)
        }
    }

    @Test
    fun `self hosted addons and relative redirects work too`() = runTest {
        val self = stream(host = "http://192.168.1.5:7000/addon")
        assertEquals(DeadLinkReason.ARCHIVE, probe("/videos/failed_rar_v3.mp4").deadReason(self))
        assertEquals(DeadLinkReason.ARCHIVE, probe("https://my.host/addon/videos/failed_rar_v4.mp4").deadReason(self))
    }

    @Test
    fun `real videos and unclear answers may play`() = runTest {
        assertNull(probe("https://store-1.torbox.app/x/The.Simpsons.S02E02.mkv?token=1").deadReason(stream()))
        assertNull(probe("https://cdn.test/videos/holiday.mp4").deadReason(stream()))
        assertNull(probe(null, status = 200).deadReason(stream()))
        assertNull(probe(null, status = 404).deadReason(stream()))
        val failing = StreamLinkProbe(head = { _, _ -> error("offline") }, record = { _, _ -> }, scope = backgroundScope)
        assertNull(failing.deadReason(stream()))
    }

    @Test
    fun `an answer that never comes is not waited for`() = runTest {
        val hanging = StreamLinkProbe(head = { _, _ -> awaitCancellation() }, record = { _, _ -> }, scope = backgroundScope)
        assertNull(hanging.deadReason(stream()))
        assertEquals(12_000L, currentTime)
    }

    @Test
    fun `only debrid links are asked`() = runTest {
        val asked = mutableListOf<String>()
        val probe = StreamLinkProbe(head = { url, _ -> asked += url; error("unused") }, record = { _, _ -> }, scope = backgroundScope)
        probe.deadReason(StreamItem(url = "https://a.test/resolve/me/video.mkv", addonName = "A", addonId = "a"))
        probe.deadReason(StreamItem(infoHash = HASH, addonName = "A", addonId = "a"))
        assertTrue(asked.isEmpty())
        assertNotNull(stream().debridResolveLink())
    }

    private class Store(var now: Long = 1_000_000L) {
        var saved: String? = null
        fun open() = StreamBlocklist(load = { saved }, save = { saved = it }, now = { now })
    }

    @Test
    fun `a failed file is blocked for a day and stays so after a restart`() {
        val store = Store()
        store.open().record(stream(), DeadLinkReason.FAILED)
        val reopened = store.open()
        assertTrue(reopened.isBlocked(stream()))
        assertFalse(reopened.isBlocked(stream(index = "72")))
        assertFalse(reopened.isBlocked(stream(service = "alldebrid")))
        store.now += 25 * hour
        assertFalse(reopened.isBlocked(stream()))
        assertTrue(store.open().entries.value.isEmpty())
    }

    @Test
    fun `an archive blocks its whole torrent on that service only`() {
        val blocklist = Store().open()
        blocklist.record(stream(), DeadLinkReason.ARCHIVE)
        assertTrue(blocklist.isBlocked(stream(index = "72")))
        assertFalse(blocklist.isBlocked(stream(hash = OTHER_HASH)))
        assertFalse(blocklist.isBlocked(stream(service = "alldebrid")))
    }

    @Test
    fun `an account problem pauses the service without blocking sources`() {
        val store = Store()
        val blocklist = store.open()
        blocklist.record(stream(), DeadLinkReason.ACCOUNT)
        assertTrue(blocklist.isBlocked(stream(hash = OTHER_HASH)))
        assertFalse(blocklist.isBlocked(stream(service = "alldebrid")))
        assertTrue(blocklist.entries.value.isEmpty())
        store.now += 11 * 60_000L
        assertFalse(blocklist.isBlocked(stream()))
    }

    @Test
    fun `stored blocks never hold the api key and can be cleared`() {
        val store = Store()
        val blocklist = store.open()
        blocklist.record(stream(), DeadLinkReason.FAILED)
        val direct = StreamItem(url = "https://a.test/$API_KEY/v.mkv", addonName = "A", addonId = "a")
        blocklist.record(direct, DeadLinkReason.FAILED)
        assertTrue(blocklist.isBlocked(direct))
        assertFalse(API_KEY in store.saved.orEmpty())
        blocklist.clear()
        assertFalse(blocklist.isBlocked(stream()))
        assertFalse(store.open().isBlocked(stream()))
    }

    @Test
    fun `no mode picks a blocked source`() {
        // A torrent of its own, as this one goes through the app's blocklist.
        val dead = stream(hash = "0".repeat(39) + "1")
        val good = stream(hash = OTHER_HASH)
        StreamBlocklistRepository.record(dead, DeadLinkReason.ACCOUNT)
        val other = good.copy(url = good.url!!.replace("/torbox/", "/alldebrid/"))
        listOf(StreamAutoPlayMode.FIRST_STREAM, StreamAutoPlayMode.REGEX_MATCH, StreamAutoPlayMode.SMART_RANKING).forEach { mode ->
            assertEquals(
                other,
                StreamAutoPlaySelector.selectAutoPlayStream(
                    streams = listOf(dead, other), mode = mode, regexPattern = "1080p",
                    source = StreamAutoPlaySource.ALL_SOURCES, installedAddonNames = setOf("Torrentio TB"),
                    selectedAddons = emptySet(), selectedPlugins = emptySet(),
                ),
                mode.name,
            )
        }
    }

    @Test
    fun `smart ranking keeps the list on screen unless it plays at once`() {
        val smart = PlayerSettingsUiState(streamAutoPlayMode = StreamAutoPlayMode.SMART_RANKING)
        assertFalse(StreamsUiState().shouldShowAutoPlayLoading("new", smart, false))
        assertTrue(StreamsUiState().shouldShowAutoPlayLoading("new", smart.withForcedAutoPlay(), false))
        assertTrue(StreamsUiState().shouldShowAutoPlayLoading("new", smart.copy(streamReuseLastLinkEnabled = true), false))
    }
}
