package com.nuvio.app.features.playlist

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class PlaylistDialogTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun draggingOneOfTwoRowsKeepsTheListHeightAndBothRows() {
        var entries by mutableStateOf(listOf(entry("First"), entry("Second")))
        rule.setContent {
            NuvioTheme {
                Column(Modifier.height(700.dp)) {
                    PlaylistEntryList(
                        entries = entries,
                        watchedKeys = emptySet(),
                        onClick = {},
                        onRemove = {},
                        onMove = { from, to -> entries = entries.moved(from, to) ?: entries },
                        modifier = Modifier.weight(1f, fill = false).testTag("list"),
                    )
                }
            }
        }
        fun height() = rule.onNodeWithTag("list").getUnclippedBoundsInRoot().run { bottom - top }
        val before = height()

        fun assertIntact() {
            rule.waitForIdle()
            assertEquals(before, height())
            rule.onNodeWithText("First").assertIsDisplayed()
            rule.onNodeWithText("Second").assertIsDisplayed()
        }

        val handle = rule.onAllNodesWithContentDescription("Reorder")[0]
        handle.performTouchInput { down(center) }
        repeat(10) {
            handle.performTouchInput { moveBy(Offset(0f, 10.dp.toPx())) }
            assertIntact()
        }
        handle.performTouchInput { up() }
        assertIntact()
        assertEquals(listOf("Second", "First"), entries.map { it.title })
    }

    @Test
    fun glanceStartsAtTheFirstUnwatchedTitleAfterThreeSeconds() {
        val entries = listOf(entry("First"), entry("Second"))
        val played = mutableListOf<String>()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            NuvioTheme {
                PlaylistGlance("Mix", entries, setOf(entries[0].key), onPlay = { played += it }, onDismiss = {})
            }
        }
        rule.mainClock.advanceTimeBy(2_500L)
        rule.onNodeWithText("Second").assertExists()
        assertEquals(emptyList(), played)
        rule.mainClock.advanceTimeBy(1_000L)
        assertEquals(listOf(entries[1].key), played)
    }

    private fun entry(title: String) =
        PlaylistEntry(contentId = title, contentType = "movie", videoId = title, title = title)
}
