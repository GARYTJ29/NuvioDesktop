package com.nuvio.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.nuvio.app.controller.ControllerDirection
import com.nuvio.app.controller.ControllerEvent
import com.nuvio.app.controller.ControllerFocusEngine
import com.nuvio.app.controller.ControllerManager
import com.nuvio.app.controller.XboxButton
import com.nuvio.app.controller.controllerFocusable
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The sidebar opens while focus is inside it, so no focus may stay there once a poster is selected. */
class SidebarControllerFocusTest {
    @get:Rule val compose = createComposeRule()

    private var sidebarHasFocus = false
    private var cards by mutableStateOf(listOf("card_a", "card_b"))
    private val settingsRow = FocusRequester()
    private var settingsRowFocused = false
    private val selected = mutableListOf<AppScreenTab>()
    private lateinit var focusManager: FocusManager

    private fun show() {
        ControllerFocusEngine.deferNavigationToCompose = false
        ControllerManager.notifyNavigationInput()
        compose.setContent {
            focusManager = LocalFocusManager.current
            NuvioTheme {
                Row(Modifier.size(900.dp, 600.dp)) {
                    DesktopHoverSidebar(
                        selectedTab = AppScreenTab.Home,
                        onTabSelected = { selected += it },
                        onProfileSelected = {},
                        onAddProfileRequested = {},
                        modifier = Modifier.onFocusChanged { sidebarHasFocus = it.hasFocus },
                    )
                    cards.forEach { id ->
                        Box(Modifier.controllerFocusable(id = id, onSelect = {}).clickable {}.size(160.dp, 240.dp))
                    }
                    if (cards.isEmpty()) {
                        // A Settings row: focusable, but not an engine stop.
                        Box(
                            Modifier.focusRequester(settingsRow)
                                .onFocusChanged { settingsRowFocused = it.isFocused }
                                .clickable {}
                                .size(300.dp, 600.dp),
                        )
                    }
                }
            }
        }
        compose.runOnIdle {
            ControllerFocusEngine.clearComposeFocus = { focusManager.clearFocus(force = true) }
        }
    }

    @AfterTest
    fun reset() {
        compose.runOnIdle {
            ControllerFocusEngine.clearComposeFocus = null
            ControllerFocusEngine.clearFocus()
            ControllerManager.forceDeactivateController()
        }
    }

    @Test
    fun selectingAPosterTakesComposeFocusOutOfTheProfileButton() {
        show()
        compose.runOnIdle {
            ControllerFocusEngine.clearFocus()
            focusManager.clearFocus(force = true)
            // The profile button is the first focusable of the sidebar.
            assertTrue(focusManager.moveFocus(FocusDirection.Next))
        }
        compose.runOnIdle {
            assertTrue(sidebarHasFocus)
            assertTrue(ControllerFocusEngine.requestFocus("card_a", triggerScroll = false))
        }
        compose.runOnIdle { assertFalse(sidebarHasFocus) }
    }

    @Test
    fun aDirectionDuringFocusRestoreSelectsAPosterInsteadOfLeakingToCompose() {
        show()
        compose.runOnIdle {
            ControllerFocusEngine.onRouteOrTabChanged("sidebar_test:Home")
            assertTrue(ControllerFocusEngine.requestFocus("card_a", triggerScroll = false))
            ControllerFocusEngine.onRouteOrTabChanged("sidebar_test:Search")
        }
        // The remembered card is gone when Home comes back.
        cards = listOf("card_b")
        compose.waitForIdle()
        compose.runOnIdle {
            ControllerFocusEngine.onRouteOrTabChanged("sidebar_test:Home")
            assertTrue(ControllerFocusEngine.handleEvent(ControllerEvent.Navigate(ControllerDirection.Right)))
            assertEquals("card_b", ControllerFocusEngine.focusedNodeId.value)
            assertFalse(ControllerFocusEngine.isNavigationZoneExpanded.value)
        }
    }

    /** Moves like the desktop focus bridge: the engine first, then Compose's focus search. */
    private fun move(direction: ControllerDirection) {
        compose.runOnIdle {
            if (!ControllerFocusEngine.handleEvent(ControllerEvent.Navigate(direction))) {
                val moved = focusManager.moveFocus(
                    when (direction) {
                        ControllerDirection.Left -> FocusDirection.Left
                        ControllerDirection.Right -> FocusDirection.Right
                        ControllerDirection.Up -> FocusDirection.Up
                        ControllerDirection.Down -> FocusDirection.Down
                    },
                )
                ControllerFocusEngine.onComposeNavigationResult(direction, moved)
            }
        }
        compose.waitForIdle()
    }

    private fun focused() = compose.runOnIdle { ControllerFocusEngine.focusedNodeId.value }

    private fun showSettings() {
        cards = emptyList()
        show()
        compose.runOnIdle {
            ControllerFocusEngine.onRouteOrTabChanged("sidebar_test:Settings")
            settingsRow.requestFocus()
        }
        compose.waitForIdle()
    }

    @Test
    fun theSidebarShowsItsFocusAndSelectsHomeFromSettings() {
        showSettings()
        move(ControllerDirection.Left)
        assertTrue(focused().orEmpty().startsWith("sidebar_"), "no ring in the sidebar: ${focused()}")
        repeat(5) { if (focused() != "sidebar_home") move(ControllerDirection.Up) }
        if (focused() == "sidebar_profile_trigger") move(ControllerDirection.Down)
        assertEquals("sidebar_home", focused())
        compose.runOnIdle {
            assertTrue(ControllerFocusEngine.handleEvent(ControllerEvent.ButtonPressed(XboxButton.A)))
        }
        assertEquals(listOf(AppScreenTab.Home), selected)
    }

    @Test
    fun rightLeavesTheSidebarForSettingsAndClosesIt() {
        showSettings()
        move(ControllerDirection.Left)
        move(ControllerDirection.Up)
        repeat(6) { move(ControllerDirection.Down) }
        assertEquals("sidebar_settings", focused())
        move(ControllerDirection.Right)
        assertEquals(null, focused())
        compose.runOnIdle {
            assertTrue(settingsRowFocused)
            assertFalse(sidebarHasFocus)
            assertFalse(ControllerFocusEngine.isNavigationZoneExpanded.value)
        }
    }

    @Test
    fun aTabLeftThroughTheSidebarDoesNotReopenItOnReturn() {
        showSettings()
        move(ControllerDirection.Left)
        compose.runOnIdle {
            ControllerFocusEngine.onRouteOrTabChanged("sidebar_test:Other")
            ControllerFocusEngine.onRouteOrTabChanged("sidebar_test:Settings")
            assertEquals(null, ControllerFocusEngine.focusedNodeId.value)
            assertFalse(ControllerFocusEngine.isNavigationZoneExpanded.value)
        }
    }
}
