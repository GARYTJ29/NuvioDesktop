package com.nuvio.app.features.streams

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.DesktopEscapeShortcut
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.addons.RawHttpResponse
import kotlinx.coroutines.CompletableDeferred
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.smart_pick_dead_archive
import nuvio.composeapp.generated.resources.smart_pick_play_now
import nuvio.composeapp.generated.resources.smart_pick_trying_next
import org.jetbrains.compose.resources.stringResource
import org.junit.Rule
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SmartPickCardTest {
    @get:Rule
    val compose = createComposeRule()

    private val location = CompletableDeferred<String>()
    private val events = mutableListOf<String>()
    private lateinit var cancel: String
    private lateinit var playNow: String
    private lateinit var tryingNext: String

    private fun source(episode: String, hash: Char) = StreamItem(
        name = "[TB+] Torrentio\n1080p",
        description = "The Simpsons - S02E02 - $episode [1080p] [x265]\n👤 41 💾 412.5 MB ⚙️ 1337x",
        url = "https://torrentio.strem.fun/resolve/torbox/key/${hash.toString().repeat(40)}/file.mkv/71/file.mkv",
        addonName = "Torrentio TB",
        addonId = "addon:tb",
    )

    private var pick by mutableStateOf(SmartPick(source("Simpson and Delilah", 'a'), listOf(source("Simpson and Delilah", 'b'))))

    /** Only the first source leads where the test says; the one after it plays. */
    private suspend fun locationOf(url: String): String =
        if ("a".repeat(40) in url) location.await() else "https://cdn.test/next.mkv"

    private fun show(countdownSeconds: Int) {
        val probe = StreamLinkProbe(
            head = { url, _ -> RawHttpResponse(302, "", url, "", mapOf("location" to locationOf(url))) },
            record = { _, _ -> },
        )
        compose.setContent {
            NuvioTheme {
                cancel = stringResource(Res.string.action_cancel)
                playNow = stringResource(Res.string.smart_pick_play_now)
                tryingNext = stringResource(Res.string.smart_pick_trying_next, stringResource(Res.string.smart_pick_dead_archive))
                Box(Modifier.size(900.dp, 500.dp)) {
                    Box(Modifier.fillMaxSize())
                    SmartPickCard(
                        pick = pick,
                        context = SmartRankingContext(
                            SmartRankingSettings(countdownSeconds = countdownSeconds), isMovie = false, episodeName = "Simpson and Delilah",
                        ),
                        onPlay = { events += "play" },
                        onDead = { reason ->
                            events += "dead $reason"
                            pick = SmartPick(pick.next.first(), emptyList(), 1, reason)
                        },
                        onCancel = { events += "cancel" },
                        modifier = Modifier.align(Alignment.BottomEnd),
                        probe = probe,
                    )
                }
            }
        }
    }

    private fun waitFor(vararg expected: String) {
        compose.waitUntil(8_000) { events.size >= expected.size }
        assertEquals(expected.toList(), events)
    }

    @Test
    fun aLiveSourcePlaysOnceTheCountdownEnds() {
        location.complete("https://cdn.test/v.mkv")
        show(countdownSeconds = 1)
        compose.waitForIdle()
        waitFor("play")
    }

    @Test
    fun playNowSkipsTheCountdownButWaitsForTheLinkCheck() {
        show(countdownSeconds = 60)
        compose.onNode(hasText(playNow) and hasClickAction()).performClick()
        Thread.sleep(300)
        compose.runOnIdle { assertTrue(events.isEmpty()) }
        location.complete("https://cdn.test/v.mkv")
        waitFor("play")
    }

    @Test
    fun aDeadSourceIsReplacedDuringTheCountdown() {
        show(countdownSeconds = 60)
        location.complete("https://torrentio.strem.fun/videos/failed_rar_v3.mp4")
        compose.waitUntil(8_000) { events.isNotEmpty() }
        assertEquals("dead ARCHIVE", events.first())
        compose.onNodeWithText(tryingNext).assertExists()
        val image = compose.onRoot().captureToImage().toAwtImage()
        ImageIO.write(image, "png", File("build/smart-pick-card.png"))
    }

    @Test
    fun cancelIsFocusedAndBackCancelsToo() {
        show(countdownSeconds = 60)
        compose.waitForIdle()
        val button = compose.onNode(hasText(cancel) and hasClickAction())
        button.assertIsFocused()
        button.performClick()
        compose.runOnIdle { assertNotNull(DesktopEscapeShortcut.onBack).invoke() }
        waitFor("cancel", "cancel")
    }
}
