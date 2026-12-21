package com.limelight.shell

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class StatsMetricTest {


    @Test fun nullAndInvalidValuesAreNotMeasuredZero() {
        assertEquals("—", statsNumber(null, 1, 999, " ms", Locale.US))
        assertEquals("—", statsNumber(Double.NaN, 1, 999, " ms", Locale.US))
        assertEquals("—", statsNumber(-1, 1, 999, " ms", Locale.US))
        assertEquals("0.0 ms", statsNumber(0, 1, 999, " ms", Locale.US))
    }

    @Test fun decimalsUseTheLocaleAndOverflowStaysWithinTheRttSlot() {
        assertEquals("10,2 ms", statsNumber(10.2, 1, 999, " ms", Locale.GERMANY))
        val capped = statsNumber(1200, 1, 999, " ms", Locale.US)
        assertEquals("≥999 ms", capped)
        assertEquals(true, capped.length <= StatsMetric.RTT.slots)
    }

    @Test fun decoderNamesFitTheirSlot() {
        assertEquals("Qualcomm", statsDecoderName("c2.qti.av1.decoder"))
        assertEquals("Qualcomm", statsDecoderName("c2.qti.hevc.decoder.low_latency"))
        assertEquals("Samsung", statsDecoderName("OMX.Exynos.hevc.dec"))
        assertEquals("MediaTek", statsDecoderName("c2.mtk.avc.decoder"))
        assertEquals("Android", statsDecoderName("c2.android.av1.decoder"))
        assertEquals("Acme", statsDecoderName("c2.acme.hevc.decoder"))
        // TV boxes, tablets and PCs: each maker by any of its MediaCodec prefixes
        mapOf(
            "OMX.qcom.video.decoder.avc" to "Qualcomm", "c2.sec.hevc.decoder" to "Samsung", "OMX.MTK.VIDEO.DECODER.HEVC" to "MediaTek",
            "c2.google.av1.decoder" to "Android", "OMX.amlogic.hevc.decoder.awesome2" to "Amlogic", "c2.rk.hevc.decoder" to "Rockchip",
            "OMX.rockchip.avc.decoder" to "Rockchip", "OMX.realtek.video.decoder" to "Realtek", "c2.rtk.hevc.decoder" to "Realtek",
            "OMX.Nvidia.h265.decode" to "NVIDIA", "OMX.hisi.video.decoder.hevc" to "HiSilicon", "c2.unisoc.avc.decoder" to "Unisoc",
            "OMX.sprd.h264.decoder" to "Unisoc", "c2.imx.hevc.decoder" to "NXP", "OMX.brcm.video.h264.decoder" to "Broadcom",
            "c2.broadcom.hevc.decoder" to "Broadcom", "c2.intel.hevc.decoder" to "Intel", "c2.mediatek.av1.decoder" to "MediaTek",
            "c2.exynos.hevc.decoder" to "Samsung",
        ).forEach { (codec, maker) -> assertEquals(codec, maker, statsDecoderName(codec)) }
    }

    @Test fun readingsUseThePrototypeFormatsAndDashesForWhatWasNotMeasured() {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try { formats() } finally { Locale.setDefault(previous) }
    }

    private fun formats() {
        val s = StreamStats(1920, 1080, 120f, 120f, 119.6f, "HEVC", true, "c2.qti.hevc.decoder.low_latency", null, -1f, 3, 1, 1.4f, 0f,
            -1f, -1f, -1f, 150000f, gameFps = 60f, shownFps = 120f)
        s.measurements = StreamMeasurements(120f, 1.414f, .79f, .29f, 10.44f, -1f, 148.2f, .53f, 120f, targetKbps = 200000)
        val v = statsValues(s, "On", "Off", null)
        assertEquals("120 fps", v[StatsMetric.DRAWN.ordinal])
        assertEquals("—", v[StatsMetric.LOW.ordinal])
        assertEquals("0.53 ms", v[StatsMetric.JITTER.ordinal])
        assertEquals("1.41 ms", v[StatsMetric.DECODE.ordinal])
        // The client's 10.44 ms plus half the 3 ms round trip; the PC reports no processing time here
        assertEquals("11.9 ms", v[StatsMetric.TOTAL.ordinal])
        assertEquals("—", v[StatsMetric.HOST.ordinal])
        assertEquals("—", v[StatsMetric.LOSS.ordinal])
        assertEquals("200 Mb/s", v[StatsMetric.TARGET.ordinal])
        assertEquals("148.2 Mb/s", v[StatsMetric.RECEIVE_RATE.ordinal])
        assertEquals("60 / 120 fps", v[StatsMetric.GAME_SHOWN.ordinal])
        assertEquals("Qualcomm", v[StatsMetric.DECODER.ordinal])
        assertEquals("—", v[StatsMetric.ENCRYPTION.ordinal])
        for (metric in StatsMetric.entries) assertEquals(metric.name, true, v[metric.ordinal].length <= metric.slots)
    }

    @Test fun beforeTheFirstMeasurementEveryMeasuredReadingIsADash() {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try {
            // An SDR stream on a VRR panel, encrypted, whose renderer has not measured anything yet and that runs no frame generation
            val s = StreamStats(1280, 720, 60f, 59f, 58f, "H.264", false, "OMX.amlogic.avc.decoder", null, 0f, 12, 2, 3.2f, 0f,
                -1f, -1f, -1f, -1f, vrr = true)
            val v = statsValues(s, "Active", "Off", "AES")
            for (metric in listOf(StatsMetric.LOW, StatsMetric.JITTER, StatsMetric.DECODE, StatsMetric.TARGET, StatsMetric.RECEIVE_RATE,
                StatsMetric.GAME_SHOWN, StatsMetric.HOST)) assertEquals(metric.name, "—", v[metric.ordinal])
            assertEquals("59 fps", v[StatsMetric.RECEIVED.ordinal])
            assertEquals("12.0 ms", v[StatsMetric.RTT.ordinal])
            assertEquals("0.00 %", v[StatsMetric.LOSS.ordinal])
            assertEquals("1280×720", v[StatsMetric.RESOLUTION.ordinal])
            assertEquals("SDR", v[StatsMetric.RANGE.ordinal])
            assertEquals("Amlogic", v[StatsMetric.DECODER.ordinal])
            // The VRR word is cut to its slot; the encryption label stands as given
            assertEquals("Acti", v[StatsMetric.VRR.ordinal])
            assertEquals("AES", v[StatsMetric.ENCRYPTION.ordinal])
            for (metric in StatsMetric.entries) assertEquals(metric.name, true, v[metric.ordinal].length <= metric.slots)
        } finally { Locale.setDefault(previous) }
    }

    @Test fun pinsAndTheRowShowEveryReadingExactlyOnce() {
        val shown = StatsMetric.pins + statsRow { true }.flatMap { it.second }
        assertEquals(StatsMetric.entries.size, shown.size)
        assertEquals(StatsMetric.entries.toSet(), shown.toSet())
    }

    @Test fun theRowRunsOnAfterASwipeHoldAndWrapsWithinOneCopy() {
        val ticker = StatsTicker()
        val s = 1_000_000_000L
        ticker.advance(0L + 1, 50f, 400f)
        assertEquals(50f, ticker.advance(s + 1, 50f, 400f), .01f)
        // A swipe right by 80 goes back past the start: the row wraps to the end of the copy
        ticker.dragging = true
        ticker.drag(80f)
        assertEquals(370f, ticker.advance(2 * s, 50f, 400f), .01f)
        // Lifted at 2 s: it waits five seconds, then runs on
        ticker.release(2 * s, 5 * s)
        assertEquals(370f, ticker.advance(6 * s, 50f, 400f), .01f)
        assertEquals(20f, ticker.advance(8 * s, 50f, 400f), .01f)
    }

    @Test fun readingsThatChangeLengthNeverMoveWhatIsInView() {
        val ticker = StatsTicker()
        val s = 1_000_000_000L
        // Before the row has run, a pinned reading growing ("—" becoming "60") does not start it part-way along
        assertEquals(20f, ticker.slot(StatsMetric.DRAWN.ordinal, 20f, pinned = true), .01f)
        assertEquals(33f, ticker.slot(StatsMetric.DRAWN.ordinal, 33f, pinned = true), .01f)
        assertEquals(60f, ticker.slot(StatsMetric.TARGET.ordinal, 60f, pinned = false), .01f)
        ticker.placed(StatsMetric.TARGET.ordinal, 100f)
        assertEquals(40f, ticker.slot(StatsMetric.DECODE.ordinal, 40f, pinned = false), .01f)
        ticker.placed(StatsMetric.DECODE.ordinal, 300f)
        assertEquals(0f, ticker.advance(1L, 50f, 1000f), .01f)
        assertEquals(200f, ticker.advance(4 * s + 1, 50f, 1000f), .01f)
        // A value that gets shorter keeps its width, so nothing after it moves back
        assertEquals(60f, ticker.slot(StatsMetric.TARGET.ordinal, 47f, pinned = false), .01f)
        assertEquals(200f, ticker.advance(4 * s + 1, 50f, 1000f), .01f)
        // Growing wider before the left edge (it ends at 100, the row stands at 200), the row moves on with it
        assertEquals(73f, ticker.slot(StatsMetric.TARGET.ordinal, 73f, pinned = false), .01f)
        assertEquals(213f, ticker.advance(4 * s + 1, 50f, 1013f), .01f)
        // A reading in view that grows does not move the row
        assertEquals(53f, ticker.slot(StatsMetric.DECODE.ordinal, 53f, pinned = false), .01f)
        assertEquals(213f, ticker.advance(4 * s + 1, 50f, 1026f), .01f)
        // A pinned reading that grows pushes the row's window right: the row moves on by as much
        assertEquals(46f, ticker.slot(StatsMetric.DRAWN.ordinal, 46f, pinned = true), .01f)
        assertEquals(226f, ticker.advance(4 * s + 1, 50f, 1026f), .01f)
    }

    @Test fun readingsAStreamCannotHaveAreLeftOutAndTheirEmptyGroupWithThem() {
        // A PC stream without the output stage, DELOS Tide, PyroWave or a host processing report
        val pc = StreamStats(1920, 1080, 60f, 60f, 60f, "AV1", false, "c2.qti.av1.decoder", null, 0f, 3, 1, 1.4f, 0f,
            -1f, -1f, -1f, 150000f)
        val hidden = StatsMetric.entries.filterNot { statsApplicable(it, pc, encrypted = false) }.toSet()
        assertEquals(setOf(StatsMetric.HOST, StatsMetric.UPSCALE, StatsMetric.GENERATION, StatsMetric.PYROWAVE, StatsMetric.COLOUR,
            StatsMetric.SHARPEN, StatsMetric.REPAIRS, StatsMetric.KEYFRAME_WAITS, StatsMetric.GAME_SHOWN, StatsMetric.ENCRYPTION, StatsMetric.AUDIO), hidden)
        val row = statsRow { it !in hidden }
        // Every reading the stream can have, in order, besides the pins
        assertEquals(StatsMetric.pages.flatten().filterNot { it in hidden }, row.flatMap { it.second })
        // The three timing sections are one group under the first one's tag; the console's group has nothing left
        assertEquals(listOf(0, 1, 4, 6, 7), row.map { it.first })

        // The same stream from a PlayStation with DELOS Tide: the console's figures and Tide's readings come back
        val ps = StreamStats(1920, 1080, 120f, 60f, 120f, "HEVC", true, "c2.qti.hevc.decoder", null, 0f, 3, 1, 1.4f, 0f,
            2f, 4f, 3f, 150000f, gameFps = 60f, shownFps = 120f).apply { console = ConsoleStats(30000, 0, 0, 0) }
        for (metric in listOf(StatsMetric.HOST, StatsMetric.GENERATION, StatsMetric.GAME_SHOWN, StatsMetric.REPAIRS, StatsMetric.KEYFRAME_WAITS))
            assertEquals(metric.name, true, statsApplicable(metric, ps, encrypted = true))
    }

}
