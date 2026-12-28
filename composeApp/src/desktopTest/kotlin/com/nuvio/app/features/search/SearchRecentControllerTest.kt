package com.nuvio.app.features.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.nuvio.app.controller.ControllerDirection
import com.nuvio.app.controller.ControllerEvent
import com.nuvio.app.controller.ControllerFocusEngine
import com.nuvio.app.controller.ControllerManager
import com.nuvio.app.core.ui.NuvioTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** The d-pad walks through every recent search before it reaches the Discover filters. */
class SearchRecentControllerTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var focusManager: FocusManager

    // Set in memory only: recording searches would write to the user's real history.
    @Suppress("UNCHECKED_CAST")
    private fun <T> stateOf(owner: Any, field: String): MutableStateFlow<T> =
        owner.javaClass.getDeclaredField(field).apply { isAccessible = true }.get(owner) as MutableStateFlow<T>

    private fun show(height: Int = 700, count: Int = 5) {
        SearchHistoryRepository.ensureLoaded()
        ControllerFocusEngine.deferNavigationToCompose = false
        ControllerFocusEngine.isHomeTabActive = false
        ControllerManager.notifyNavigationInput()
        compose.setContent {
            focusManager = LocalFocusManager.current
            NuvioTheme {
                Column(Modifier.requiredSize(1000.dp, height.dp)) {
                    // Something above the field that only Compose can focus.
                    Box(Modifier.clickable {}.fillMaxWidth().height(40.dp))
                    SearchScreen()
                }
            }
        }
        compose.runOnIdle {
            ControllerFocusEngine.clearComposeFocus = { focusManager.clearFocus(force = true) }
            stateOf<List<String>>(SearchHistoryRepository, "_uiState").value = List(count) { "query $it" }
            stateOf<DiscoverUiState>(SearchRepository, "_discoverUiState").value =
                DiscoverUiState(typeOptions = listOf("movie", "series"), selectedType = "movie")
        }
        compose.waitForIdle()
    }

    @AfterTest
    fun reset() {
        compose.runOnIdle {
            stateOf<List<String>>(SearchHistoryRepository, "_uiState").value = emptyList()
            stateOf<DiscoverUiState>(SearchRepository, "_discoverUiState").value = DiscoverUiState()
            ControllerFocusEngine.clearComposeFocus = null
            ControllerFocusEngine.isHomeTabActive = true
            ControllerFocusEngine.clearFocus()
            ControllerManager.forceDeactivateController()
        }
    }

    private fun move(direction: ControllerDirection): String? {
        // Like the desktop focus bridge: the engine first, then Compose's focus search.
        compose.runOnIdle {
            if (!ControllerFocusEngine.handleEvent(ControllerEvent.Navigate(direction))) {
                val moved = focusManager.moveFocus(
                    if (direction == ControllerDirection.Up) FocusDirection.Up else FocusDirection.Down,
                )
                ControllerFocusEngine.onComposeNavigationResult(direction, moved)
            }
        }
        compose.waitForIdle()
        return compose.runOnIdle { ControllerFocusEngine.focusedNodeId.value }
    }

    private fun select(id: String) {
        compose.runOnIdle { ControllerFocusEngine.requestFocus(id, triggerScroll = false) }
        compose.waitForIdle()
    }

    private val recents = List(5) { "search_recent_$it" }

    @Test
    fun downWalksThroughTheRecentSearches() {
        show()
        select("search_field")
        assertEquals(recents + "discover_filter_type", List(6) { move(ControllerDirection.Down) })
    }

    @Test
    fun downWalksThroughTheRecentSearchesAfterTheFieldWasOpened() {
        show()
        compose.runOnIdle { ControllerFocusEngine.focusVisibleTextInput() }
        compose.waitForIdle()
        assertEquals(recents + "discover_filter_type", List(6) { move(ControllerDirection.Down) })
    }

    @Test
    fun aQuickReturnToTheFieldFromAboveStillReachesTheRecentSearches() {
        show()
        select("search_field")
        move(ControllerDirection.Up)
        move(ControllerDirection.Down)
        assertEquals(recents.take(3), List(3) { move(ControllerDirection.Down) })
    }

    private fun assertRightTwiceCollapses() {
        select("search_field")
        assertEquals("search_recent_0", move(ControllerDirection.Down))
        assertEquals("search_recent_0_remove", move(ControllerDirection.Right))
        move(ControllerDirection.Right)
        assertEquals("discover_filter_type", compose.runOnIdle { ControllerFocusEngine.focusedNodeId.value })
        assertFalse(ControllerFocusEngine.requestFocus("search_recent_0"), "the list is still open")
        // Entering the field again opens it again.
        assertEquals("search_field", move(ControllerDirection.Up))
        assertEquals("search_recent_0", move(ControllerDirection.Down))
    }

    @Test
    fun rightFromTheRemoveButtonCollapsesTheList() {
        show()
        assertRightTwiceCollapses()
    }

    @Test
    fun rightCollapsesAListThatPushesTheFiltersOffScreen() {
        show(height = 450, count = 10)
        assertRightTwiceCollapses()
    }

    /** The field is a sticky header: once the list scrolls, it lies over the rows, not between them. */
    @Test
    fun aScrolledListIsWalkedInOrder() {
        show(height = 450, count = 10)
        select("search_field")
        val all = List(10) { "search_recent_$it" }
        assertEquals(all, List(10) { move(ControllerDirection.Down) })
        assertEquals(all.reversed().drop(1) + "search_field", List(10) { move(ControllerDirection.Up) })
        assertEquals(all.take(3), List(3) { move(ControllerDirection.Down) })
    }

    @Test
    fun selectingTheFieldWhileScrolledStartsAtTheFirstRecentSearch() {
        show(height = 450, count = 10)
        select("search_field")
        repeat(7) { move(ControllerDirection.Down) }
        compose.runOnIdle { ControllerFocusEngine.requestFocus("search_field") }
        compose.waitForIdle()
        assertEquals("search_recent_0", move(ControllerDirection.Down))
    }

    /** The list coming back pushes the filters off screen; their old position lay between its rows. */
    @Test
    fun returningToTheFieldFromTheFiltersWalksTheWholeList() {
        show(height = 700, count = 10)
        select("search_field")
        select("search_recent_0_remove")
        move(ControllerDirection.Right)
        assertEquals("discover_filter_type", compose.runOnIdle { ControllerFocusEngine.focusedNodeId.value })
        repeat(2) {
            assertEquals("search_field", move(ControllerDirection.Up))
            assertEquals(List(10) { "search_recent_$it" }, List(10) { move(ControllerDirection.Down) })
            assertEquals("discover_filter_type", move(ControllerDirection.Down))
        }
    }

    @Test
    fun aMouseNudgeOnTheFirstRecentSearchKeepsTheList() {
        show()
        compose.runOnIdle { ControllerFocusEngine.focusVisibleTextInput() }
        compose.waitForIdle()
        assertEquals("search_recent_0", move(ControllerDirection.Down))
        compose.runOnIdle { ControllerManager.forceDeactivateController() }
        compose.waitForIdle()
        compose.runOnIdle { ControllerManager.notifyNavigationInput() }
        compose.waitForIdle()
        assertEquals("search_recent_1", move(ControllerDirection.Down))
    }

    @Test
    fun theFirstArrowPressAfterUsingTheMouseKeepsTheList() {
        show()
        compose.runOnIdle { ControllerFocusEngine.focusVisibleTextInput() }
        compose.waitForIdle()
        compose.runOnIdle { ControllerManager.forceDeactivateController() }
        compose.waitForIdle()
        val visited = List(3) {
            compose.runOnIdle { ControllerManager.dispatchKeyboardNavigation(ControllerDirection.Down) }
            compose.waitForIdle()
            compose.runOnIdle { ControllerFocusEngine.focusedNodeId.value }
        }
        assertEquals(recents.take(3), visited)
    }
}
