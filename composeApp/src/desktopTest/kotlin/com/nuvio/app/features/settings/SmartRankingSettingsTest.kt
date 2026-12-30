package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsStorage
import com.nuvio.app.features.streams.DeadLinkReason
import com.nuvio.app.features.streams.SmartRankingCriterion
import com.nuvio.app.features.streams.SmartRankingSettings
import com.nuvio.app.features.streams.StreamBlocklistRepository
import com.nuvio.app.features.streams.StreamItem
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import org.junit.Rule
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SmartRankingSettingsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun rulesAreEditedAndStored() {
        lateinit var text: Map<String, String>
        compose.setContent {
            NuvioTheme {
                text = mapOf(
                    "priority" to stringResource(Res.string.smart_ranking_priority),
                    "words" to stringResource(Res.string.smart_ranking_excluded_words),
                    "cached" to stringResource(Res.string.smart_ranking_cached_only),
                    "clear" to stringResource(Res.string.smart_ranking_clear_blocked),
                    "down" to stringResource(Res.string.usenet_ranking_down),
                    "done" to stringResource(Res.string.action_done),
                    "save" to stringResource(Res.string.action_save),
                )
                val state by PlayerSettingsRepository.uiState.collectAsState()
                Column(Modifier.size(900.dp, 1000.dp).verticalScroll(rememberScrollState())) {
                    SmartRankingSettingsSection(true, state.smartRanking, listOf("Comet", "Torrentio AD", "Torrentio TB"))
                }
            }
        }
        fun rules() = PlayerSettingsRepository.uiState.value.smartRanking
        try {
            compose.waitForIdle()
            ImageIO.write(compose.onRoot().captureToImage().toAwtImage(), "png", File("build/smart-ranking-settings.png"))

            compose.onNodeWithText(text.getValue("priority")).performClick()
            compose.onAllNodesWithContentDescription(text.getValue("down")).onFirst().performClick()
            compose.onNodeWithText(text.getValue("done")).performClick()
            compose.runOnIdle {
                assertEquals(listOf(SmartRankingCriterion.QUALITY, SmartRankingCriterion.ADDON), rules().fullPriority.take(2))
            }

            compose.onNodeWithText(text.getValue("words")).performScrollTo().performClick()
            compose.onNode(hasSetTextAction()).performTextReplacement("cam, dubbed, ,cam")
            compose.onNodeWithText(text.getValue("save")).performClick()
            compose.runOnIdle { assertEquals(listOf("cam", "dubbed"), rules().excludedWords) }

            compose.onNodeWithText(text.getValue("cached")).performScrollTo().performClick()
            compose.runOnIdle {
                assertEquals(false, rules().cachedOnly)
                assertTrue("dubbed" in PlayerSettingsStorage.loadSmartRanking().orEmpty())
            }

            StreamBlocklistRepository.record(
                StreamItem(url = "https://a.test/v.mkv", addonName = "A", addonId = "a"), DeadLinkReason.FAILED,
            )
            compose.onNodeWithText(text.getValue("clear")).performScrollTo().performClick()
            compose.runOnIdle { assertTrue(StreamBlocklistRepository.entries.value.isEmpty()) }
        } finally {
            PlayerSettingsRepository.updateSmartRanking { SmartRankingSettings() }
            StreamBlocklistRepository.clear()
        }
    }
}
