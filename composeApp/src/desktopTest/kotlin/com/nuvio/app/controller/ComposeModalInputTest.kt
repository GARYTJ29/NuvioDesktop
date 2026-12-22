package com.nuvio.app.controller

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** While a dialog, sheet or menu is open, the screen behind it takes no controller input. */
class ComposeModalInputTest {
    private val opened = mutableListOf<Any>()

    private fun open(onBack: () -> Unit = {}): Any {
        val token = Any()
        opened += token
        ControllerFocusEngine.pushComposeModal(token, onBack)
        return token
    }

    @AfterTest
    fun closeAll() {
        opened.forEach(ControllerFocusEngine::popComposeModal)
        opened.clear()
    }

    @Test
    fun directionsAndAGoToComposeFocusInsideTheModal() {
        open()
        ControllerDirection.entries.forEach { direction ->
            assertFalse(ControllerFocusEngine.handleEvent(ControllerEvent.Navigate(direction)), "$direction")
        }
        listOf(XboxButton.A, XboxButton.DPadUp, XboxButton.DPadDown, XboxButton.DPadLeft, XboxButton.DPadRight)
            .forEach { button ->
                assertFalse(ControllerFocusEngine.handleEvent(ControllerEvent.ButtonPressed(button)), "$button")
            }
    }

    @Test
    fun otherButtonsAndTheRightStickAreSwallowed() {
        open()
        listOf(
            XboxButton.X, XboxButton.Y, XboxButton.LB, XboxButton.RB, XboxButton.LT, XboxButton.RT,
            XboxButton.View, XboxButton.Menu, XboxButton.LS, XboxButton.RS,
        ).forEach { button ->
            assertTrue(ControllerFocusEngine.handleEvent(ControllerEvent.ButtonPressed(button)), "$button")
        }
        assertTrue(ControllerFocusEngine.handleEvent(ControllerEvent.AnalogScroll(0f, 1f)))
        assertFalse(ControllerFocusEngine.scrollActivePage(down = true))
    }

    @Test
    fun bClosesOnlyTheTopmostModal() {
        val closed = mutableListOf<String>()
        open { closed += "outer" }
        val inner = open { closed += "inner" }

        assertTrue(ControllerFocusEngine.handleEvent(ControllerEvent.ButtonPressed(XboxButton.B)))
        assertEquals(listOf("inner"), closed)

        ControllerFocusEngine.popComposeModal(inner)
        assertTrue(ControllerFocusEngine.handleEvent(ControllerEvent.ButtonPressed(XboxButton.B)))
        assertEquals(listOf("inner", "outer"), closed)
    }

    @Test
    fun closingTheLastModalReleasesInput() {
        val token = open()
        assertTrue(ControllerFocusEngine.hasComposeModal)
        ControllerFocusEngine.popComposeModal(token)
        assertFalse(ControllerFocusEngine.hasComposeModal)
        // With nothing registered, LB is no longer swallowed: it goes on to the screen's handlers.
        assertFalse(ControllerFocusEngine.handleEvent(ControllerEvent.ButtonPressed(XboxButton.LB)))
    }
}
