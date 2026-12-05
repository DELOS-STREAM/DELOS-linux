// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.runtime.mutableStateOf
import com.limelight.desktop.nativeapi.NativeHdrPresentation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The HDR stream window's counters in the diagnostic log (DELOS-linux#7): the last interval's frames and their mean timings, the
 * interface's drawings and changed pictures, and what made it draw again most often.
 */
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

    @Test fun aLineEveryFiveSecondsWithTheIntervalsFramesMeanTimesAndInterface() {
        val counters = HdrWindowCounters()
        val second = 1_000_000_000L
        // The first call starts the interval; nothing is logged before five seconds have passed
        assertNull(counters.next(0, stats(100, 0, 0, 0, 0), shown = false))
        assertNull(counters.next(4 * second, stats(460, 0, 0, 0, 0), shown = false))
        // 450 frames presented in the interval, 2 ms frame wait and 8 ms render on average; the interface drawn 6 times, 2 of them a
        // changed picture
        val clock = mutableStateOf(1)
        val stats = mutableStateOf("a")
        repeat(3) {
            clock.value++
            counters.rendered(listOf(clock, clock))
        }
        counters.rendered(listOf(stats, clock))
        repeat(2) { counters.rendered(emptyList()) }
        counters.interfacePictures += 2
        // A state is named as it reads now, without its identity, and counted once per drawing however often it changed before it
        assertEquals("HDR window shown: received=+450 presented=+450 dropped=+3 hdrFrames=+450 frameWaitMs=2.00 renderMs=8.00 " +
            "interfaceRenders=+6 interfacePictures=+2 causes: 4x MutableState(value=4); 2x ${HdrWindowCounters.NO_STATE}; " +
            "1x MutableState(value=a)",
            counters.next(5 * second, stats(550, 450, 3, 450 * 2_000_000L, 450 * 8_000_000L), shown = true))
        // While hidden, nothing is presented: no mean time; an interval without drawings names no causes
        assertEquals("HDR window hidden: received=+90 presented=+0 dropped=+0 hdrFrames=+0 frameWaitMs=- renderMs=- " +
            "interfaceRenders=+0 interfacePictures=+0",
            counters.next(10 * second, stats(640, 450, 3, 450 * 2_000_000L, 450 * 8_000_000L), shown = false))
    }
}
