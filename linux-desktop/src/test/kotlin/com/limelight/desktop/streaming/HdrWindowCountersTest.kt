// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.runtime.mutableStateOf
import com.limelight.desktop.nativeapi.NativeHdrPresentation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The HDR stream window's counters in the diagnostic log (DELOS-linux#7): the last interval's frames and their mean timings, the
 * interface's drawings per second and their time, the interface pictures the window took, and what made it draw again most often.
 */
class HdrWindowCountersTest {
    private fun stats(received: Long, presented: Long, dropped: Long, waitNanos: Long, renderNanos: Long, pictures: Long = 0) =
        LongArray(NativeHdrPresentation.STAT_COUNT).also {
            it[NativeHdrPresentation.STAT_RECEIVED] = received
            it[NativeHdrPresentation.STAT_PRESENTED] = presented
            it[NativeHdrPresentation.STAT_HDR_FRAMES] = presented
            it[NativeHdrPresentation.STAT_DROPPED] = dropped
            it[NativeHdrPresentation.STAT_WAIT_NANOS] = waitNanos
            it[NativeHdrPresentation.STAT_RENDER_NANOS] = renderNanos
            it[NativeHdrPresentation.STAT_INTERFACE_PICTURES] = pictures
            it[NativeHdrPresentation.STAT_INTERFACE_NANOS] = pictures * 1_500_000L
        }

    @Test fun aLineEveryFiveSecondsWithTheIntervalsFramesMeanTimesAndInterface() {
        val counters = HdrWindowCounters()
        val second = 1_000_000_000L
        // The first call starts the interval; nothing is logged before five seconds have passed
        assertNull(counters.next(0, stats(100, 0, 0, 0, 0), shown = false))
        assertNull(counters.next(4 * second, stats(460, 0, 0, 0, 0), shown = false))
        // 450 frames presented in the interval, 2 ms frame wait and 8 ms render on average; the interface recorded 6 times in 5 s
        // (1.2 per second) at 3 ms each, 5 of its pictures drawn by the presenter at 1.5 ms each. Five drawings a refresh apart at
        // 90 Hz are an animation at 90 per second; the sixth, 200 ms later, is not part of it
        val clock = mutableStateOf(1)
        val stats = mutableStateOf("a")
        val refresh = 11_111_111L
        repeat(3) {
            clock.value++
            counters.rendered(listOf(clock, clock), 3_000_000L, at = it * refresh)
        }
        counters.rendered(listOf(stats, clock), 3_000_000L, at = 3 * refresh)
        counters.rendered(emptyList(), 3_000_000L, at = 4 * refresh)
        counters.rendered(emptyList(), 3_000_000L, at = 4 * refresh + 200_000_000L)
        // A state is named as it reads now, without its identity, and counted once per drawing however often it changed before it
        assertEquals("HDR window shown: received=+450 presented=+450 dropped=+3 hdrFrames=+450 frameWaitMs=2.00 renderMs=8.00 " +
            "interfaceFps=1.2 interfaceAnimFps=90.0 interfaceMs=3.00 interfacePictures=+5 interfaceDrawMs=1.50 uiLateTicks=+2 " +
            "causes: 4x MutableState(value=4); 2x ${HdrWindowCounters.NO_STATE}; 1x MutableState(value=a)",
            counters.next(5 * second, stats(550, 450, 3, 450 * 2_000_000L, 450 * 8_000_000L, 5), shown = true, skippedTicks = 2))
        // While hidden, nothing is presented: no mean time; an interval without drawings names no causes
        assertEquals("HDR window hidden: received=+90 presented=+0 dropped=+0 hdrFrames=+0 frameWaitMs=- renderMs=- " +
            "interfaceFps=0.0 interfaceAnimFps=- interfaceMs=- interfacePictures=+0 interfaceDrawMs=- uiLateTicks=+0",
            counters.next(10 * second, stats(640, 450, 3, 450 * 2_000_000L, 450 * 8_000_000L, 5), shown = false, skippedTicks = 2))
    }
}
