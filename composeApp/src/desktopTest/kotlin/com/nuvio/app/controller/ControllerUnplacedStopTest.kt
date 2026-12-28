package com.nuvio.app.controller

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A lazy list keeps items just off screen composed but unplaced; they must not be stops. */
class ControllerUnplacedStopTest {
    @get:Rule val compose = createComposeRule()

    private var showMiddle by mutableStateOf(true)

    @AfterTest
    fun reset() {
        compose.runOnIdle {
            ControllerFocusEngine.clearFocus()
            ControllerManager.forceDeactivateController()
        }
    }

    private fun downFromFirst(): String? {
        compose.runOnIdle {
            ControllerFocusEngine.requestFocus("first", triggerScroll = false)
            ControllerFocusEngine.handleEvent(ControllerEvent.Navigate(ControllerDirection.Down))
        }
        return compose.runOnIdle { ControllerFocusEngine.focusedNodeId.value }
    }

    @Test
    fun anUnplacedStopIsSkippedUntilItIsPlacedAgain() {
        ControllerFocusEngine.deferNavigationToCompose = false
        ControllerManager.notifyNavigationInput()
        compose.setContent {
            NuvioTheme {
                Layout(
                    content = {
                        listOf("first", "middle", "last").forEach { id ->
                            Box(Modifier.controllerFocusable(id = id, groupKey = id, onSelect = {}).size(200.dp, 50.dp))
                        }
                    },
                ) { measurables, constraints ->
                    val items = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        items.forEachIndexed { index, item ->
                            if (index != 1 || showMiddle) item.place(0, index * item.height * 2)
                        }
                    }
                }
            }
        }
        assertEquals("middle", downFromFirst())
        showMiddle = false
        compose.waitForIdle()
        assertEquals("last", downFromFirst())
        showMiddle = true
        compose.waitForIdle()
        assertEquals("middle", downFromFirst())
    }
}
