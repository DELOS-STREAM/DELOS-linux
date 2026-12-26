// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The captured mouse over a pointer whose positions reach the window late, as X's do while the window draws. */
class CapturedPointerTest {
    private val width = 1280
    private val height = 800

    /**
     * The display server's pointer: it moves at once and clamps at the screen's edge, the window reads its positions later. A warp moves
     * it at once too and reports the middle behind the positions still waiting.
     */
    private inner class Display {
        var x = 700
        var y = 300
        val waiting = ArrayDeque<Pair<Int, Int>>()
        var warps = 0
        val pointer = CapturedPointer { toX, toY -> warps++; place(toX, toY) }
        var sentX = 0
        var sentY = 0
        val sent = ArrayList<Int>()

        fun place(toX: Int, toY: Int) {
            x = toX.coerceIn(0, width - 1)
            y = toY.coerceIn(0, height - 1)
            waiting += x to y
        }

        fun move(dx: Int, dy: Int) = place(x + dx, y + dy)

        /** The window reads what waits; [newestOnly]: AWT kept only the newest of the moves in its queue. */
        fun read(now: Long, newestOnly: Boolean = false) {
            if (newestOnly) while (waiting.size > 1) waiting.removeFirst()
            repeat(waiting.size) {
                val (atX, atY) = waiting.removeFirst()
                pointer.moved(atX, atY, width / 2, height / 2, height / 4, now)
                sentX += pointer.dx
                sentY += pointer.dy
                sent += pointer.dx
            }
        }
    }

    @Test fun aLateWindowGetsEveryMotionOnce() {
        for (newestOnly in listOf(false, true)) for (late in 1..6) {
            val display = Display()
            display.move(0, 0)
            display.read(0)
            display.read(0)
            var now = 0L
            repeat(3000) { step ->
                now += 4
                display.move(-5, 2 - step % 5)
                if (step % late == late - 1) display.read(now, newestOnly)
            }
            repeat(3) { display.read(now) }
            assertEquals("late $late, newest only $newestOnly", -15000, display.sentX)
            assertEquals("late $late, newest only $newestOnly", 0, display.sentY)
            assertTrue("a steady motion to the left never goes back", display.sent.all { it <= 0 })
            assertTrue("the pointer went back to the middle", display.warps > 10)
        }
    }

    @Test fun thePointerComingBackFromElsewhereIsNoMotion() {
        val display = Display()
        display.move(0, 0)
        repeat(2) { display.read(0) }
        display.pointer.restart()
        display.place(20, 20)
        repeat(2) { display.read(300) }
        assertEquals(0, display.sentX)
        assertEquals(0, display.sentY)
        display.move(3, -4)
        display.read(304)
        assertEquals(3, display.sentX)
        assertEquals(-4, display.sentY)
    }

    @Test fun aWarpThatDidNotHappenIsAskedForAgain() {
        var warps = 0
        val pointer = CapturedPointer { _, _ -> warps++ }
        pointer.moved(100, 100, 640, 400, 200, 0)
        pointer.moved(101, 100, 640, 400, 200, 100)
        assertEquals(1, warps)
        assertEquals(1, pointer.dx)
        pointer.moved(102, 100, 640, 400, 200, 300)
        assertEquals(2, warps)
    }
}
