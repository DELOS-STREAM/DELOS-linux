// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.desktop.nativeapi.NativeHdrPresentation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The HDR stream window's counters in the diagnostic log (DELOS-linux#7): the last interval's frames and their mean timings. */
class HdrWindowCountersTest {
    private fun stats(received: Long, presented: Long, dropped: Long, waitNanos: Long, renderNanos: Long) =
        LongArray(NativeHdrPresentation.STAT_COUNT).also {
            it[NativeHdrPresentation.STAT_RECEIVED] = received
            it[NativeHdrPresentation.STAT_PRESENTED] = presented
            it[NativeHdrPresentation.STAT_HDR_FRAMES] = presented
            it[NativeHdrPresentation.STAT_DROPPED] = dropped
            it[NativeHdrPresentation.STAT_WAIT_NANOS] = waitNanos
            it[NativeHdrPresentation.STAT_RENDER_NANOS] = renderNanos
        }

    @Test fun aLineEveryFiveSecondsWithTheIntervalsFramesAndMeanTimes() {
        val counters = HdrWindowCounters()
        val second = 1_000_000_000L
        // The first call starts the interval; nothing is logged before five seconds have passed
        assertNull(counters.next(0, stats(100, 0, 0, 0, 0), shown = false))
        assertNull(counters.next(4 * second, stats(460, 0, 0, 0, 0), shown = false))
        // 450 frames presented in the interval, 2 ms frame wait and 8 ms render on average, the interface drawn twice
        counters.interfacePictures += 2
        assertEquals("HDR window shown: received=+450 presented=+450 dropped=+3 hdrFrames=+450 frameWaitMs=2.00 renderMs=8.00 " +
            "interfacePictures=+2", counters.next(5 * second, stats(550, 450, 3, 450 * 2_000_000L, 450 * 8_000_000L), shown = true))
        // While hidden, nothing is presented: no mean time
        assertEquals("HDR window hidden: received=+90 presented=+0 dropped=+0 hdrFrames=+0 frameWaitMs=- renderMs=- interfacePictures=+0",
            counters.next(10 * second, stats(640, 450, 3, 450 * 2_000_000L, 450 * 8_000_000L), shown = false))
    }
}
