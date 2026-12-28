package com.nuvio.app.controller

import com.nuvio.app.controller.DesktopControllerInput.PadState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ControllerRepeatAccelerationTest {
    /** Moves made in each second of holding [direction]. */
    private fun movesPerSecond(direction: ControllerDirection, accelerate: Boolean = true): List<Int> {
        val moves = IntArray(3)
        var now = 0L
        val pad = PadState(accelerate = { accelerate }, dispatch = { moves[(now / 1_000L).toInt()]++ })
        while (now < 3_000L) {
            pad.update(setOf(direction), emptySet(), now)
            now++
        }
        return moves.toList()
    }

    @Test
    fun holdingSidewaysKeepsGettingFaster() {
        val (first, second, third) = movesPerSecond(ControllerDirection.Right)
        assertTrue(first < second && second < third, "$first, $second, $third")
        assertTrue(third >= 24, "$third")
    }

    @Test
    fun verticalStopsAtTheMiddleSpeed() {
        val (first, second, third) = movesPerSecond(ControllerDirection.Down)
        assertTrue(first < second)
        assertTrue(third <= second + 1)
    }

    @Test
    fun speedIsConstantWhereDirectionsDoNotBrowse() {
        val (_, second, third) = movesPerSecond(ControllerDirection.Right, accelerate = false)
        assertTrue(second <= 10 && third <= 10)
    }

    @Test
    fun releasingStartsOverSlowly() {
        var moves = 0
        val pad = PadState(dispatch = { moves++ })
        val held = setOf(ControllerDirection.Right)
        for (now in 0L..2_500L) pad.update(held, emptySet(), now)
        pad.update(emptySet(), emptySet(), 2_501L)
        moves = 0
        for (now in 2_502L..2_800L) pad.update(held, emptySet(), now)
        assertEquals(1, moves)
    }
}
