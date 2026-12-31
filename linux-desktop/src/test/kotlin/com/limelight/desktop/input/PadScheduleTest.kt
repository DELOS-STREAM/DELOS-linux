// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The controllers' loop: every millisecond in a stream, every four otherwise ([PadSchedule]). */
class PadScheduleTest {
    private val schedule = PadSchedule()

    /** The turns' starts in ms with whether each is a whole one, for [ms], while [forwarding] says a stream takes the pads. */
    private fun turns(ms: Long, idle: (Long) -> Boolean = { false }, forwarding: (Long) -> Boolean): List<Pair<Long, Boolean>> {
        val turns = ArrayList<Pair<Long, Boolean>>()
        var now = 0L
        while (now < ms) {
            turns += now to schedule.whole(forwarding(now), idle(now))
            now += schedule.waitMs
        }
        return turns
    }

    @Test fun aStreamsPadsAreReadEveryMillisecondAndTheShellsWorkKeepsItsPace() {
        assertEquals(listOf(0L, 4L, 8L, 12L).map { it to true }, turns(16) { false })
        val stream = turns(40) { true }
        assertEquals((0L until 40L).toList(), stream.map { it.first })
        assertEquals("one whole turn in four", listOf(4L), stream.filter { it.second }.map { it.first }.zipWithNext { a, b -> b - a }.distinct())
    }

    @Test fun aStreamsEndGoesBackToTheWholeTurnAtOnce() {
        val turns = turns(24) { it in 8 until 10 }
        assertEquals(listOf(0L to true, 4L to true, 8L to false, 9L to false, 10L to true, 14L to true, 18L to true, 22L to true), turns)
    }

    @Test fun withoutAControllerAndAStreamTheLoopRestsUntilOneIsThere() {
        assertEquals(listOf(0L, 50L, 100L, 150L, 154L, 158L).map { it to true }, turns(162, idle = { it < 150 }) { false })
        assertEquals("a stream's pads never wait", (0L until 8L).toList(), turns(8, idle = { true }) { true }.map { it.first })
    }

    @Test fun theLogGivesMeanP95AndMaxOfASecondsChanges() {
        val lines = ArrayList<String>()
        val log = InputTimingLog(lines::add)
        log.add(IntArray(0))
        assertTrue("a second without changes says nothing", lines.isEmpty())
        // 100 changes: waited 10 to 1000 µs, sent at once but for one
        log.add(IntArray(200) { if (it % 2 == 0) (100 - it / 2) * 10 else if (it == 1) 1000 else 0 })
        assertEquals(listOf("Controllers to the PC: 100 changes in the last second; since the read before mean 0.51 p95 0.95 max 1.00 ms; " +
            "from SDL's stamp to the send mean 0.01 p95 0.00 max 1.00 ms"), lines)
    }

    /** SDL's own made-up controller, to a stream that takes the pads itself (a console's): no poll between the press and its arrival. */
    @Test fun aPressBetweenTwoPollsReachesTheStreamAtTheNextPump() {
        assumeTrue("The SDL controller bridge is not built here", SdlController.initialize())
        val sink = object : SdlController.PadSink {
            override fun controllerInput(number: Int, activeMask: Int, buttons: Int, leftTrigger: Int, rightTrigger: Int, leftX: Int, leftY: Int,
                                         rightX: Int, rightY: Int) {
                buttonsSeen += buttons
            }
            override fun controllerArrival(number: Int, activeMask: Int, type: Int, buttons: Int, capabilities: Int) = Unit
            override fun controllerTouch(number: Int, eventType: Int, pointerId: Int, x: Float, y: Float, pressure: Float) = Unit
            override fun controllerMotion(number: Int, type: Int, x: Float, y: Float, z: Float) = Unit
        }
        try {
            val instance = SdlController.attachVirtualPad()
            assumeTrue("This SDL has no virtual controllers", instance >= 0)
            SdlController.setPadSink(sink)
            SdlController.setStreamingForwarding(true, "pump")
            assertTrue(SdlController.forwarding)
            SdlController.setInputTiming(true)
            SdlController.poll()
            SdlController.setVirtualButton(ShellKeyMap.SDL_A, true)
            SdlController.pump()
            SdlController.setVirtualButton(ShellKeyMap.SDL_A, false)
            SdlController.pump()
            assertEquals("down, then up", listOf(A_FLAG, 0), buttonsSeen)
            assertEquals("two ints a change", 4, SdlController.inputTimings().size)
            // The shell's records of both changes waited for the whole poll, in order
            assertEquals(listOf(true, false), SdlController.poll().filterIsInstance<PadEvent.Button>()
                .filter { it.instance == instance && it.button == ShellKeyMap.SDL_A }.map { it.down })
            SdlController.setStreamingForwarding(false)
            buttonsSeen.clear()
            SdlController.setVirtualButton(ShellKeyMap.SDL_A, true)
            SdlController.pump()
            assertTrue("no stream, nothing sent", buttonsSeen.isEmpty())
        } finally {
            SdlController.setInputTiming(false)
            SdlController.setStreamingForwarding(false)
            SdlController.setPadSink(null)
            SdlController.detachVirtualPad()
            SdlController.close()
        }
    }

    private val buttonsSeen = ArrayList<Int>()

    private companion object {
        /** ControllerPacket.A_FLAG. */
        const val A_FLAG = 0x1000
    }
}
