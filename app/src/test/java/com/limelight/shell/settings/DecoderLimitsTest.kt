package com.limelight.shell.settings

import com.limelight.shell.settings.VideoCodec.AV1
import com.limelight.shell.settings.VideoCodec.H264
import com.limelight.shell.settings.VideoCodec.HEVC
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which video modes a device's decoders run, what is tried, and what a stream starts with instead. */
class DecoderLimitsTest {
    private val hour = 3_600_000L

    /** A decoder whose performance points are [points] (width, height, fps); a point holds smaller sizes, never a higher rate, as Android's. */
    private fun decoder(codec: VideoCodec, vararg points: Triple<Int, Int, Int>, tenBit: Boolean = codec != H264, automatic: Boolean = true,
                        measured: Float? = null) =
        VideoDecoder("c2.$codec", codec, tenBit, automatic, measuredFps = { measured }) { mode ->
            points.takeIf { it.isNotEmpty() }?.any { (w, h, fps) -> mode.width <= w && mode.height <= h && mode.fps <= fps }
        }

    private val uhd60 = Triple(3840, 2160, 60)
    /** The TCL TV's MediaTek MT9689: every codec reports 4K at 60 fps and nothing faster. */
    private val mt9689 = listOf(decoder(AV1, uhd60), decoder(HEVC, uhd60), decoder(H264, uhd60))

    private fun request(codec: VideoCodec?, width: Int, height: Int, fps: Int, hdr: Boolean = true) = VideoRequest(codec, hdr, width, height, fps.toFloat())
    private val uhd120 = request(AV1, 3840, 2160, 120)
    private fun refused(times: Int = 1, at: Long = 0) = TrialRecord(false, times, at)
    private val started = TrialRecord(true, 0, 0)

    /** Every trial a run makes for [request] where [runs] says what the chip takes, and the limits after it. */
    private fun tryAll(decoders: List<VideoDecoder>, request: VideoRequest, rates: List<Float> = emptyList(), sizes: List<Pair<Int, Int>> = emptyList(),
                       runs: (VideoMode) -> Boolean): Pair<List<VideoMode>, DecoderLimits> {
        val records = HashMap<VideoMode, TrialRecord>()
        val tried = LinkedHashSet<VideoMode>()
        while (true) {
            val mode = DecoderLimits(decoders, records.toMap()).nextTrial(request, rates, sizes, 0, tried) ?: break
            tried += mode
            records[mode] = if (runs(mode)) started else refused()
        }
        return tried.toList() to DecoderLimits(decoders, records)
    }

    @Test fun `the MT9689 loses 4K at 120 fps and keeps 4K at 60 with AV1 and HDR`() {
        val (tried, limits) = tryAll(mt9689, uhd120, listOf(30f, 60f, 120f), listOf(1920 to 1080, 3840 to 2160)) { it.width < 3840 || it.fps <= 60 }
        assertEquals(Decoding.CANNOT, limits.runs(uhd120))
        assertEquals(Decoding.WORKS, limits.runs(uhd120.copy(fps = 60f)))
        assertEquals(Decoding.WORKS, limits.runsAtAnyRate(uhd120, 3840, 2160))
        assertEquals(VideoChoice(AV1, true, 3840, 2160, 60f), limits.closest(uhd120))
        // Only what the decoder does not report is tried: the mode itself and the other codec that keeps HDR
        assertEquals(listOf(VideoMode(AV1, true, 3840, 2160, 120), VideoMode(HEVC, true, 3840, 2160, 120)), tried)
    }

    @Test fun `a decoder that reports less than it does keeps its modes`() {
        val untried = DecoderLimits(mt9689, emptyMap())
        assertEquals(Decoding.UNKNOWN, untried.runs(uhd120))
        assertNull(untried.closest(uhd120))
        val (_, limits) = tryAll(mt9689, uhd120) { true }
        assertEquals(Decoding.WORKS, limits.runs(uhd120))
        assertNull(limits.closest(uhd120))
    }

    @Test fun `a decoder without performance points is tried above 1080p60 only`() {
        val silent = listOf(decoder(HEVC), decoder(H264))
        val small = request(HEVC, 1920, 1080, 60)
        assertNull(DecoderLimits(silent, emptyMap()).nextTrial(small, listOf(30f), listOf(1280 to 720), 0, emptySet()))
        assertEquals(Decoding.UNKNOWN, DecoderLimits(silent, emptyMap()).runs(small))
        val large = request(HEVC, 2560, 1440, 120)
        val (tried, limits) = tryAll(silent, large) { it.fps <= 60 }
        assertEquals(VideoMode(HEVC, true, 2560, 1440, 120), tried.first())
        // What a stream starts with instead was tried too, so it is known to work
        assertEquals(VideoChoice(HEVC, true, 2560, 1440, 60f), limits.closest(large))
        assertEquals(Decoding.WORKS, limits.runs(large.copy(fps = 60f)))
    }

    @Test fun `a snapdragon that reports its modes is never tried and starts as asked`() {
        val points = arrayOf(Triple(3840, 2160, 120), Triple(1920, 1080, 240))
        val limits = DecoderLimits(listOf(decoder(HEVC, *points), decoder(H264, *points), decoder(AV1, *points)), emptyMap())
        for (codec in listOf(null, HEVC, H264, AV1)) for (hdr in listOf(false, true)) {
            val request = request(codec, 1920, 1080, 120, hdr)
            assertNull(limits.nextTrial(request, listOf(30f, 60f, 90f, 120f), listOf(1280 to 720, 3840 to 2160), 0, emptySet()))
            assertEquals(Decoding.WORKS, limits.runs(request))
            assertNull(limits.closest(request))
        }
    }

    @Test fun `a refusal is tried again later and less often each time`() {
        val mode = VideoMode(AV1, true, 3840, 2160, 120)
        fun next(times: Int, now: Long) = DecoderLimits(mt9689.take(1), mapOf(mode to refused(times))).nextTrial(uhd120, emptyList(), emptyList(), now, emptySet())
        assertNull(next(1, hour / 10))
        assertEquals(mode, next(1, hour / 5))
        assertNull(next(2, 23 * hour))
        assertEquals(mode, next(2, 24 * hour))
        assertNull(next(9, 6 * 24 * hour))
        assertEquals(mode, next(9, 7 * 24 * hour))
        // A clock set back does not keep it for ever
        assertEquals(mode, DecoderLimits(mt9689.take(1), mapOf(mode to refused(at = hour))).nextTrial(uhd120, emptyList(), emptyList(), 0, emptySet()))
    }

    @Test fun `one refusal of a mode that is proven or reported may be a shortage, two are not`() {
        val reported = VideoMode(AV1, true, 3840, 2160, 60)
        val proven = reported.copy(fps = 120)
        fun verdict(mode: VideoMode, record: TrialRecord) = DecoderLimits(mt9689, mapOf(mode to record)).verdict(mode)
        assertEquals(Decoding.WORKS, verdict(reported, refused()))
        assertEquals(Decoding.CANNOT, verdict(reported, refused(2)))
        assertEquals(Decoding.UNKNOWN, verdict(proven, TrialRecord(true, 1, 0)))
        assertEquals(Decoding.CANNOT, verdict(proven, TrialRecord(true, 2, 0)))
    }

    @Test fun `a refused mode rules out larger, faster and deeper ones and a later start brings them back`() {
        val eight = VideoMode(HEVC, false, 2560, 1440, 120)
        val limits = DecoderLimits(mt9689, mapOf(eight to refused(at = 5)))
        assertEquals(Decoding.CANNOT, limits.verdict(VideoMode(HEVC, true, 3840, 2160, 144)))
        assertEquals(Decoding.UNKNOWN, limits.verdict(eight.copy(width = 1920, height = 1080)))
        assertEquals(Decoding.UNKNOWN, limits.verdict(eight.copy(codec = AV1)))
        val larger = VideoMode(HEVC, true, 3840, 2160, 120)
        assertEquals(Decoding.WORKS, DecoderLimits(mt9689, mapOf(eight to refused(at = 5), larger to started.copy(at = 6))).verdict(eight))
    }

    @Test fun `a start proves no speed, so a slower measurement leaves the mode open`() {
        val slow = listOf(decoder(HEVC, uhd60, measured = 75f))
        val mode = VideoMode(HEVC, true, 3840, 2160, 120)
        val limits = DecoderLimits(slow, mapOf(mode to started))
        assertEquals(Decoding.UNKNOWN, limits.verdict(mode))
        assertNull(limits.closest(request(HEVC, 3840, 2160, 120)))
        assertNull(limits.nextTrial(request(HEVC, 3840, 2160, 120), emptyList(), emptyList(), 0, emptySet()))
    }

    @Test fun `Automatic offers what any codec runs and names the one to use`() {
        val hevcRefuses = DecoderLimits(mt9689, mapOf(VideoMode(HEVC, false, 1920, 1080, 120) to refused(), VideoMode(H264, false, 1920, 1080, 120) to started))
        val sdr = request(null, 1920, 1080, 120, hdr = false)
        assertEquals(Decoding.WORKS, hevcRefuses.runs(sdr))
        assertEquals(VideoChoice(H264, false, 1920, 1080, 120f), hevcRefuses.closest(sdr))
        // H.264 has no HDR here, so with HDR it does not count while AV1 may still do it
        assertEquals(Decoding.UNKNOWN, hevcRefuses.runs(sdr.copy(hdr = true)))
        assertEquals(VideoChoice(AV1, true, 1920, 1080, 120f), hevcRefuses.closest(sdr.copy(hdr = true)))
        // HEVC, its first choice, runs: nothing to say
        assertNull(DecoderLimits(mt9689, mapOf(VideoMode(H264, false, 3840, 2160, 120) to refused())).closest(request(null, 3840, 2160, 120, false)))
        // An HEVC decoder off the whitelist comes after H.264
        val untrusted = DecoderLimits(listOf(decoder(HEVC, uhd60, automatic = false), decoder(H264, uhd60)), mapOf(VideoMode(H264, false, 3840, 2160, 120) to refused()))
        assertNull(untrusted.closest(request(null, 1920, 1080, 60, false)))
        assertEquals(HEVC, untrusted.closest(request(null, 3840, 2160, 120, false))!!.codec)
    }

    @Test fun `a stream steps down by codec, then rate, then size, and gives HDR up last`() {
        fun first(vararg bad: VideoMode) = DecoderLimits(mt9689, bad.associateWith { refused(2) }).closest(uhd120)
        val av1 = VideoMode(AV1, true, 3840, 2160, 120)
        val hevc = av1.copy(codec = HEVC)
        assertEquals(VideoChoice(HEVC, true, 3840, 2160, 120f), first(av1))
        assertEquals(VideoChoice(AV1, true, 3840, 2160, 60f), first(av1, hevc))
        assertEquals(VideoChoice(HEVC, true, 3840, 2160, 60f), first(av1.copy(fps = 60), hevc))
        // 60 fps in a smaller picture before 30 in the large one
        assertEquals(VideoChoice(AV1, true, 2560, 1440, 120f), first(av1.copy(fps = 60), hevc.copy(fps = 60)))
        // Without any 10-bit mode the same order runs again in SDR
        assertEquals(VideoChoice(AV1, false, 3840, 2160, 120f), first(VideoMode(AV1, true, 1, 1, 1), VideoMode(HEVC, true, 1, 1, 1)))
        // Nothing smooth is left: 30 fps
        assertEquals(VideoChoice(AV1, true, 3840, 2160, 30f), first(*VideoCodec.entries.map { VideoMode(it, false, 1, 1, 60) }.toTypedArray()))
        assertNull(first(*VideoCodec.entries.map { VideoMode(it, false, 1, 1, 1) }.toTypedArray()))
    }

    @Test fun `a lower size keeps the shape and even sides, upright pictures too`() {
        val bad = mapOf(VideoMode(HEVC, false, 2400, 1080, 60) to refused(2))
        val limits = DecoderLimits(listOf(decoder(HEVC, uhd60)), bad)
        assertEquals(VideoChoice(HEVC, false, 1600, 720, 60f), limits.closest(request(HEVC, 2400, 1080, 60, false)))
        assertEquals(VideoChoice(HEVC, false, 720, 1600, 60f), limits.closest(request(HEVC, 1080, 2400, 60, false)))
    }

    @Test fun `a refusal in the start goes to a proven mode of the same size, within what the host sends`() {
        val limits = DecoderLimits(mt9689, emptyMap())
        val failed = VideoMode(AV1, true, 3840, 2160, 120)
        // HEVC at 120 fps is unknown: a second refusal would cost the player another start
        assertEquals(VideoChoice(AV1, true, 3840, 2160, 60f), limits.afterRefusal(uhd120, failed))
        val noAv1 = uhd120.copy(allowed = setOf(HEVC, H264))
        assertEquals(VideoChoice(HEVC, true, 3840, 2160, 60f), limits.afterRefusal(noAv1, failed.copy(codec = HEVC)))
        // Even a mode the decoder reports is left when it was just refused
        assertEquals(VideoChoice(HEVC, true, 3840, 2160, 60f), limits.afterRefusal(uhd120.copy(fps = 60f), failed.copy(fps = 60)))
        assertNull(DecoderLimits(listOf(decoder(H264)), emptyMap()).afterRefusal(request(H264, 640, 360, 30), VideoMode(H264, false, 640, 360, 30)))
    }

    @Test fun `without a decoder list nothing is hidden and a missing codec cannot`() {
        assertEquals(Decoding.UNKNOWN, DecoderLimits.NONE.runs(uhd120))
        assertNull(DecoderLimits.NONE.closest(uhd120))
        assertEquals(Decoding.CANNOT, DecoderLimits(listOf(decoder(HEVC)), emptyMap()).verdict(VideoMode(AV1, false, 1280, 720, 30)))
        assertEquals(Decoding.CANNOT, DecoderLimits(listOf(decoder(H264)), emptyMap()).verdict(VideoMode(H264, false, 5120, 2160, 30)))
    }

    @Test fun `modes and settings read back as written`() {
        val mode = VideoMode.of(HEVC, true, 1080, 2400, 59.94f)
        assertEquals(VideoMode(HEVC, true, 2400, 1080, 60), mode)
        assertEquals(mode, VideoMode.parse(mode.key()))
        assertNull(VideoMode.parse("VP9|8|1x1@1"))
        assertNull(VideoMode.parse("nonsense"))
        val values = mapOf("list_resolution" to "3840x2160", "list_fps" to "120", "checkbox_enable_hdr" to true)
        assertEquals(uhd120, VideoRequest.of(values + ("video_format" to "forceav1"), hdrDisplay = true))
        assertEquals(HEVC, VideoRequest.of(values + ("video_format" to "forceh265"), true)!!.codec)
        assertEquals(H264, VideoRequest.of(values + ("video_format" to "neverh265"), true)!!.codec)
        assertTrue(VideoRequest.of(values, hdrDisplay = false)!!.let { it.codec == null && !it.hdr })
        assertNull(VideoRequest.of(values + ("video_format" to "pyrowave"), true))
        assertNull(VideoRequest.of(mapOf("list_resolution" to "native"), true))
    }
}
