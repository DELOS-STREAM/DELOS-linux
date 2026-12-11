// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.HdrFramePacer
import com.limelight.desktop.nativeapi.WindowPacingMode
import com.limelight.binding.video.LinuxPresentTimes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HdrCompletionTest {
    @Test fun hdrSamplesUseTheCompletionOfTheirOwnPacedPicture() {
        val pacer = HdrFramePacer(WindowPacingMode.LATENCY, 60, 60)
        try {
            assertTrue(pacer.published(0, 100, 10_000_000L))
            assertTrue(pacer.published(1, 200, 30_000_000L))
            val presents = LinuxPresentTimes()
            presents.presented(2, 34_000_000L, 37_000_000L, 40_000_000L, pacer.completeNanos(2))
            assertEquals(10f, presents.take()!!.completeToPresentMs, 0.001f)
            assertEquals(10_000_000L, pacer.completeNanos(1))
            assertEquals(0L, pacer.completeNanos(3))
        } finally { pacer.close() }
    }
}
