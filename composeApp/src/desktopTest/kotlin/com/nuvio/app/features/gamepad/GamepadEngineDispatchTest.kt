package com.nuvio.app.features.gamepad

import androidx.compose.ui.geometry.Rect
import com.nuvio.app.controller.ControllerDirection
import com.nuvio.app.controller.ControllerEvent
import com.nuvio.app.controller.ControllerFocusEngine
import com.nuvio.app.controller.ControllerFocusNode
import com.nuvio.app.controller.ControllerFocusZone
import com.nuvio.app.controller.ControllerManager
import com.nuvio.app.controller.DesktopControllerInput.PadState
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import javax.swing.SwingUtilities
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GamepadEngineDispatchTest {
    private val down = ControllerEvent.Navigate(ControllerDirection.Down)
    private val heldDown = ControllerEvent.Navigate(ControllerDirection.Down, isRepeat = true)

    @AfterTest
    fun cleanUp() {
        ControllerManager.inputInterceptor = null
        ControllerFocusEngine.removeNode(PILL)
        ControllerFocusEngine.clearFocus()
    }

    @Test
    fun engineInputRunsOnTheSwingThread() {
        val onSwing = CopyOnWriteArrayList<Boolean>()
        GamepadRouter.postToEngine(down) { onSwing += SwingUtilities.isEventDispatchThread() }
        SwingUtilities.invokeAndWait {}
        assertEquals(listOf(true), onSwing.toList())
    }

    @Test
    fun repeatsDoNotPileUpBehindASlowFrameButPressesAreKept() {
        val seen = CopyOnWriteArrayList<ControllerEvent>()
        val frame = CountDownLatch(1)
        SwingUtilities.invokeLater { frame.await() }
        repeat(20) { GamepadRouter.postToEngine(heldDown) { seen += it } }
        repeat(2) { GamepadRouter.postToEngine(down) { seen += it } }
        frame.countDown()
        SwingUtilities.invokeAndWait {}
        assertEquals(listOf<ControllerEvent>(heldDown, down, down), seen.toList())

        // The next repeat goes through again, also after one that failed.
        GamepadRouter.postToEngine(heldDown) { error("failed") }
        SwingUtilities.invokeAndWait {}
        GamepadRouter.postToEngine(heldDown) { seen += it }
        SwingUtilities.invokeAndWait {}
        assertEquals(4, seen.size)
    }

    @Test
    fun aFailedEventDoesNotReachThePoller() {
        var events = 0
        ControllerManager.inputInterceptor = { events++; error("failed") }
        val pad = PadState()
        pad.update(setOf(ControllerDirection.Down), emptySet(), 0L)
        pad.update(emptySet(), emptySet(), 10L)
        pad.update(setOf(ControllerDirection.Down), emptySet(), 20L)
        assertEquals(2, events)
    }

    @Test
    fun downFromAHeaderArrowWithoutComposedCardsDoesNotFail() {
        val bounds = Rect(100f, 100f, 200f, 140f)
        ControllerFocusEngine.upsertNode(
            ControllerFocusNode(PILL, ControllerFocusZone.Content, "shelf_test", bounds, bounds),
        )
        assertTrue(ControllerFocusEngine.requestFocus(PILL, triggerScroll = false))
        assertTrue(ControllerFocusEngine.handleEvent(down))
    }

    private companion object {
        const val PILL = "view_all_pill_test"
    }
}
