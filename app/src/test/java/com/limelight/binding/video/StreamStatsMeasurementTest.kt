package com.limelight.binding.video

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamStatsMeasurementTest {
    @Test fun receiveRateUsesVideoBytesAndJitterUsesCompleteFrameSpacing() {
        val window = StreamReceiveWindow()
        window.record(100_000, 10_000)
        window.record(110_000, 10_000)
        window.record(122_000, 10_000)
        val sample = window.drain(1000)
        assertEquals(.24f, sample.rateMbps(), .001f)
        assertEquals(1f, sample.jitterMs(), .001f)
        assertEquals(-1f, window.drain(1000).rateMbps(), 0f)
    }

    @Test fun anEchoedRenderTimeUsesTheCompositorEstimateOrNothing() {
        // Without an estimate an echoed render time (the requested time itself) is not a presentation
        val plain = AbFrames()
        plain.drain(0)
        plain.onReleased(10_000, 11_000_000, 12_000_000, 13_000_000, 14_000_000)
        plain.onPresented(10_000, 14_000_000)
        assertNull(plain.drain(100_000_000)!!.renderSync)

        // With the compositor's expected presentation of that vsync, the frame counts at that time (release start 12 → 20 ms)
        val frames = AbFrames()
        frames.presentEstimate = java.util.function.LongUnaryOperator { handed -> handed + 6_000_000 }
        frames.drain(0)
        frames.onReleased(10_000, 11_000_000, 12_000_000, 13_000_000, 14_000_000)
        frames.onPresented(10_000, 14_000_000)
        assertEquals(8f, frames.drain(100_000_000)!!.renderSync.avgMs, .001f)

        // A real present time (later than the hand-off) is used as reported
        frames.onReleased(100_000, 101_000_000, 102_000_000, 103_000_000, 104_000_000)
        frames.onPresented(100_000, 106_000_000)
        assertEquals(4f, frames.drain(200_000_000)!!.renderSync.avgMs, .001f)
        assertArrayEquals(floatArrayOf(86f), frames.presentIntervals(), .001f)
    }

    @Test fun theTimelineMapsAHandOffToTheVsyncThatLatchesIt() {
        val timeline = PresentTimelineMath()
        timeline.record(10, 30)
        timeline.record(20, 40)
        timeline.record(30, 50)
        assertEquals(-1L, timeline.estimate(5))
        assertEquals(40L, timeline.estimate(15))
        assertEquals(50L, timeline.estimate(30))
        assertEquals(60L, timeline.estimate(31))
        assertEquals(-1L, timeline.estimate(200))
    }
}
