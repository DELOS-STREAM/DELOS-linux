// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The DELOS window's frame budget window: undrawn pictures and late Tide steps are missed, a long gap starts over. */
class LinuxFrameBudgetMeterTest {
    private val ms = 1_000_000L

    @Test fun undrawnPicturesAndLateStepsAreMissed() {
        val meter = LinuxFrameBudgetMeter()
        // 60 pictures a second, every 10th never drawn (a newer one took its draw); one redraw repeats an id
        var t = 0L
        for (id in 1L..60L) {
            t = id * 16 * ms
            if (id % 10 != 0L) meter.drew(id, t)
        }
        meter.drew(59L, t)
        meter.tideStep(late = false)
        meter.tideStep(late = true)
        assertNull(meter.close(t))
        val window = meter.close(t + 100 * ms)!!
        assertEquals(60 + 2 - 1, window.expected) // picture 60 itself was never drawn
        assertEquals(5 + 1, window.missed)
    }

    @Test fun aLongGapStartsOverInsteadOfCountingMisses() {
        val meter = LinuxFrameBudgetMeter()
        meter.drew(1L, ms)
        meter.drew(500L, 2_001 * ms)
        assertEquals(LinuxFrameBudgetMeter.Window(2f, 2, 0), meter.close(2_001 * ms))
    }
}
