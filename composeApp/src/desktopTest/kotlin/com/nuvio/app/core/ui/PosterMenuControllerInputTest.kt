package com.nuvio.app.core.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.nuvio.app.AppScreenTab
import com.nuvio.app.controller.ControllerDirection
import com.nuvio.app.controller.ControllerEvent
import com.nuvio.app.controller.ControllerFocusEngine
import com.nuvio.app.controller.ControllerManager
import com.nuvio.app.controller.ControllerNavigationHost
import com.nuvio.app.controller.RegisterControllerVerticalScroll
import com.nuvio.app.controller.XboxButton
import com.nuvio.app.controller.controllerFocusable
import com.nuvio.app.controller.ControllerFocusZone
import com.nuvio.app.navigation.TabsRoute
import dev.chrisbanes.haze.HazeState
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The options menu of a movie/series on Home (X on a card) takes all controller input while open. */
class PosterMenuControllerInputTest {
    @get:Rule val compose = createComposeRule()

    private val pageScroll = ScrollState(0)
    private var anchor by mutableStateOf<PosterZoomAnchor?>(null)
    private val opened = mutableListOf<String>()
    private val chosen = mutableListOf<String>()

    private fun showHomeWithMenuOpen() {
        compose.setContent {
            NuvioTheme {
                ControllerNavigationHost(TabsRoute, AppScreenTab.Home, onBack = { false })
                Box(Modifier.size(900.dp, 600.dp)) {
                    Box(
                        Modifier.size(40.dp).controllerFocusable(
                            id = "sidebar",
                            zone = ControllerFocusZone.Navigation,
                            onSelect = { opened += "sidebar" },
                        ),
                    )
                    Column(
                        Modifier.size(900.dp, 600.dp)
                            .then(RegisterControllerVerticalScroll(scrollState = pageScroll))
                            .verticalScroll(pageScroll),
                    ) {
                        repeat(6) { row ->
                            Row {
                                repeat(3) { column ->
                                    val id = "card_${row}_$column"
                                    Box(
                                        Modifier.posterCardClickable(
                                            onClick = { opened += id },
                                            onLongClick = { anchor = PosterZoomAnchorHolder.consume() },
                                            focusId = id,
                                        ).size(160.dp, 240.dp),
                                    )
                                }
                            }
                        }
                    }
                    anchor?.let {
                        NuvioPosterZoomActionOverlay(
                            imageUrl = null,
                            title = "Movie",
                            subtitle = null,
                            anchor = it,
                            actions = listOf("first", "second").map { name ->
                                PosterZoomOverlayAction(Icons.Default.Add, name) { chosen += name }
                            },
                            hazeState = HazeState(),
                            onDismissed = { anchor = null },
                        )
                    }
                }
            }
        }
        compose.runOnIdle {
            ControllerManager.notifyNavigationInput()
            assertTrue(ControllerFocusEngine.requestFocus(CARD, triggerScroll = false))
        }
        press(XboxButton.X)
        assertEquals(FIRST_ROW, focused())
    }

    private fun focused() = compose.runOnIdle { ControllerFocusEngine.focusedNodeId.value }

    /** Sends [event]; one the engine does not take would go on to the screen behind the menu. */
    private fun send(event: ControllerEvent) {
        compose.runOnIdle {
            assertTrue(ControllerFocusEngine.handleEvent(event), "$event reached the screen behind the menu")
        }
        compose.waitForIdle()
    }

    private fun press(button: XboxButton) = send(ControllerEvent.ButtonPressed(button))

    private fun move(direction: ControllerDirection) = send(ControllerEvent.Navigate(direction))

    @AfterTest
    fun reset() {
        compose.runOnIdle {
            anchor = null
            ControllerFocusEngine.clearFocus()
            ControllerManager.forceDeactivateController()
        }
    }

    @Test
    fun directionsStayInTheMenuAtItsEdges() {
        showHomeWithMenuOpen()
        move(ControllerDirection.Up)
        move(ControllerDirection.Left)
        move(ControllerDirection.Right)
        assertEquals(FIRST_ROW, focused())
        move(ControllerDirection.Down)
        assertEquals(SECOND_ROW, focused())
        move(ControllerDirection.Down)
        press(XboxButton.DPadDown)
        assertEquals(SECOND_ROW, focused())
    }

    @Test
    fun otherButtonsAndTheRightStickDoNotReachHome() {
        showHomeWithMenuOpen()
        listOf(
            XboxButton.X, XboxButton.Y, XboxButton.LB, XboxButton.RB, XboxButton.LT, XboxButton.RT,
            XboxButton.View, XboxButton.Menu, XboxButton.LS, XboxButton.RS,
        ).forEach { button ->
            press(button)
            assertEquals(FIRST_ROW, focused(), "$button")
        }
        send(ControllerEvent.AnalogScroll(0f, 1f))
        assertEquals(0, compose.runOnIdle { pageScroll.value })
        assertEquals(emptyList(), opened)
    }

    @Test
    fun aPicksOnlyTheMenuRowAndFocusReturnsToTheCard() {
        showHomeWithMenuOpen()
        move(ControllerDirection.Down)
        press(XboxButton.A)
        assertEquals(listOf("second"), chosen)
        assertEquals(emptyList(), opened)
        assertNull(anchor)
        assertEquals(CARD, focused())
    }

    @Test
    fun bClosesTheMenuAndHomeTakesInputAgain() {
        showHomeWithMenuOpen()
        press(XboxButton.B)
        assertNull(anchor)
        assertEquals(CARD, focused())
        press(XboxButton.A)
        assertEquals(listOf(CARD), opened)
        assertEquals(emptyList(), chosen)
    }

    private companion object {
        const val CARD = "card_0_0"
        const val FIRST_ROW = "poster_zoom_action_0"
        const val SECOND_ROW = "poster_zoom_action_1"
    }
}
