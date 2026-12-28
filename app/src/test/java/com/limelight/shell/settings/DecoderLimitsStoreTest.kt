package com.limelight.shell.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.R
import com.limelight.binding.video.DecoderFallback
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.PreferenceConfiguration.FormatOption
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The decoder trials' results over time, what Settings makes of them and the mode a stream then starts in, on the TCL TV's decoders. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en", shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class DecoderLimitsStoreTest {
    private lateinit var context: Context
    private var time = 1_000_000L
    private val decoders = VideoCodec.entries.map { codec ->
        VideoDecoder("c2.mtk.$codec", codec, codec != VideoCodec.H264) { it.width <= 3840 && it.fps <= 60 }
    }
    private val values = mapOf("list_resolution" to "3840x2160", "list_fps" to "120", "video_format" to "forceav1", "checkbox_enable_hdr" to true,
        AspectRatios.KEY to "16:9")
    private val request = VideoRequest.of(values, true)!!
    private val mode = VideoMode(VideoCodec.AV1, true, 3840, 2160, 120)
    private val runs: (VideoMode) -> Boolean = { it.width < 3840 || it.fps <= 60 }

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(DecoderLimitsStore.FILE, Context.MODE_PRIVATE).edit().clear().commit()
        GpuBenchmarkGate.stream(false)
    }

    private fun store(build: String = "tv/14") = DecoderLimitsStore(context, decoders, build) { time }

    private fun trials(trial: (VideoMode) -> Boolean) = runBlocking { DecoderTrials.run({ store() }, request, now = { time }, trial = trial) }

    @Test fun `results outlive the app and a new system build forgets them`() {
        trials(runs)
        assertEquals(Decoding.CANNOT, store().limits().verdict(mode))
        assertEquals(Decoding.UNKNOWN, store("tv/15").limits().verdict(mode))
        // The old build's results are gone, not only hidden
        assertEquals(Decoding.UNKNOWN, store().limits().verdict(mode))
    }

    @Test fun `a decoder held by something else is not remembered`() {
        var tries = 0
        trials { tries++; false }
        // The mode and the small picture that tells a shortage from a limit
        assertEquals(2, tries)
        assertEquals(Decoding.UNKNOWN, store().limits().verdict(mode))
        trials(runs)
        assertEquals(Decoding.CANNOT, store().limits().verdict(mode))
    }

    @Test fun `a refusal is forgotten when the decoder takes the mode later`() {
        trials(runs)
        var tries = 0
        trials { tries++; true }
        assertEquals(0, tries)
        time += 3_600_000
        assertEquals(Decoding.WORKS, trials { true }.verdict(mode))
    }

    @Test fun `a trial that takes the app down is not repeated at the next start`() {
        val first = store()
        context.getSharedPreferences(DecoderLimitsStore.FILE, Context.MODE_PRIVATE).edit()
            .putString("trying", "c2.mtk.AV1|${mode.key()}").commit()
        assertEquals(Decoding.UNKNOWN, first.limits().verdict(mode))
        assertEquals(Decoding.CANNOT, store().limits().verdict(mode))
        assertNull(store().limits().nextTrial(request.copy(allowed = setOf(VideoCodec.AV1)), emptyList(), emptyList(), time, setOf(mode.copy(codec = VideoCodec.HEVC))))
        // A store opened during a running trial does not take it for a crash
        val hevc = mode.copy(codec = VideoCodec.HEVC)
        store().guarded(hevc) { store() }
        assertEquals(Decoding.UNKNOWN, store().limits().verdict(hevc))
    }

    @Test fun `no trial runs beside a trailer`() = runBlocking {
        TrailerDecoders.hold()
        val tried = CompletableDeferred<Unit>()
        val run = async { DecoderTrials.run({ store() }, request, now = { time }) { tried.complete(Unit); runs(it) } }
        assertNull(withTimeoutOrNull(150) { tried.await() })
        TrailerDecoders.release()
        assertEquals(Decoding.CANNOT, run.await().verdict(mode))
    }

    @Test fun `Settings leaves out the frame rates the decoder refuses, keeps the size and says why`() {
        val res = context.resources
        val catalog = SettingsCatalog(context)
        fun spec(key: String) = catalog.all.first { it.key == key }
        val caps = SettingsCapabilities(listOf(NativeResolution(3840, 2160)), 3840, 120f, hdr = true, brokenHdr = false, hevc = true, av1 = true,
            hidden = emptySet(), nativeWidth = 3840, nativeHeight = 2160, decoding = trials(runs))
        fun offered(key: String, v: Map<String, *> = values) = caps.choices(res, spec(key), v).map { it.value }
        assertFalse("120" in offered("list_fps"))
        assertTrue("60" in offered("list_fps"))
        assertTrue("120" in offered("list_fps", values + ("list_resolution" to "1920x1080")))
        assertTrue("3840x2160" in offered("list_resolution"))
        // PyroWave has its own decoder
        assertTrue("120" in offered("list_fps", values + ("video_format" to "pyrowave")))
        val used = "3840 × 2160 · AV1 · 60 FPS · HDR"
        val note = context.getString(R.string.help_note_decoder, "3840 × 2160 · AV1 · 120 FPS · HDR", used)
        assertEquals(note, caps.decoderNote(res, "list_fps", values))
        assertNull(caps.decoderNote(res, "frame_pacing", values))
        assertNull(caps.decoderNote(res, "list_fps", values + ("list_fps" to "60")))
        val help = SettingsHelp.details(res, spec("list_fps"), values, caps.choices(res, spec("list_fps"), values), decoderNote = note)
        assertTrue(help.startsWith(note))
        assertFalse(res.getString(R.string.help_note_unavailable) in help)
        // The profile keeps its value: Settings only marks it
        val prefs = context.getSharedPreferences("profile", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("list_resolution", "3840x2160").putString("list_fps", "120").putString("video_format", "forceav1")
            .putBoolean("checkbox_enable_hdr", true).commit()
        val stream = StreamSettingsStore(catalog) { prefs }
        stream.normalize(res, caps)
        assertEquals("120", prefs.getString("list_fps", null))
        assertEquals("3840x2160", prefs.getString("list_resolution", null))
        stream.close()
    }

    private fun config(format: FormatOption, fps: Float = 120f) = PreferenceConfiguration().apply {
        width = 3840; height = 2160; this.fps = fps; enableHdr = true; videoFormat = format
    }

    private fun fallback(config: PreferenceConfiguration, codecs: Set<VideoCodec> = DecoderFallback.PC) = DecoderFallback(context, config, codecs, store())

    private fun PreferenceConfiguration.mode() = listOf(videoFormat, enableHdr, width, height, fps)

    @Test fun `a stream starts in the closest known mode and says so`() {
        trials(runs)
        val config = config(FormatOption.FORCE_AV1)
        assertEquals(context.getString(R.string.stream_decoder_lowered, "3840 × 2160 · AV1 · 60 FPS · HDR"), fallback(config).atStart())
        assertEquals(listOf(FormatOption.FORCE_AV1, true, 3840, 2160, 60f), config.mode())
        assertNull(fallback(config).atStart())
    }

    @Test fun `a refused start steps down once and is remembered when the lower mode runs`() {
        val config = config(FormatOption.FORCE_AV1)
        val fallback = fallback(config)
        assertNull(fallback.atStart())
        assertFalse(fallback.takeRestart())
        val offered = MoonBridge.VIDEO_FORMAT_H264 or MoonBridge.VIDEO_FORMAT_H265_MAIN10 or MoonBridge.VIDEO_FORMAT_AV1_MAIN10
        assertNotNull(fallback.afterRefusal(MoonBridge.VIDEO_FORMAT_AV1_MAIN10, offered, true))
        assertEquals(listOf(FormatOption.FORCE_AV1, true, 3840, 2160, 60f), config.mode())
        assertTrue(fallback.takeRestart())
        assertFalse(fallback.takeRestart())
        // Until a lower mode runs the decoder may just be taken
        assertEquals(Decoding.UNKNOWN, store().limits().verdict(mode))
        fallback.onStarted(MoonBridge.VIDEO_FORMAT_AV1_MAIN10, 3840, 2160)
        assertEquals(Decoding.CANNOT, store().limits().verdict(mode))
    }

    @Test fun `a host that did not take AV1 is not asked for it again`() {
        val config = config(FormatOption.FORCE_AV1)
        val offered = MoonBridge.VIDEO_FORMAT_H264 or MoonBridge.VIDEO_FORMAT_H265_MAIN10 or MoonBridge.VIDEO_FORMAT_AV1_MAIN10
        fallback(config).afterRefusal(MoonBridge.VIDEO_FORMAT_H265_MAIN10, offered, true)
        assertEquals(listOf(FormatOption.FORCE_HEVC, true, 3840, 2160, 60f), config.mode())
    }

    @Test fun `a start whose every mode is refused ends`() {
        val config = config(FormatOption.FORCE_HEVC)
        val fallback = fallback(config)
        var steps = 0
        while (true) {
            val format = when (config.videoFormat) {
                FormatOption.FORCE_AV1 -> if (config.enableHdr) MoonBridge.VIDEO_FORMAT_AV1_MAIN10 else MoonBridge.VIDEO_FORMAT_AV1_MAIN8
                FormatOption.FORCE_HEVC -> if (config.enableHdr) MoonBridge.VIDEO_FORMAT_H265_MAIN10 else MoonBridge.VIDEO_FORMAT_H265
                else -> MoonBridge.VIDEO_FORMAT_H264
            }
            fallback.afterRefusal(format, 0, config.enableHdr) ?: break
            steps++
        }
        assertEquals(3, steps)
        assertEquals(Decoding.UNKNOWN, store().limits().verdict(mode))
    }

    @Test fun `a PS4 stream stays H264 and a PS5 is never asked for AV1`() {
        val ps4 = config(FormatOption.FORCE_HEVC, 60f).apply { width = 1920; height = 1080 }
        val fallback = fallback(ps4, setOf(VideoCodec.H264))
        assertNull(fallback.atStart())
        fallback.afterRefusal(MoonBridge.VIDEO_FORMAT_H264, 0, false)
        assertEquals(listOf(FormatOption.FORCE_H264, false, 1280, 720, 60f), ps4.mode())
        val ps5 = config(FormatOption.FORCE_HEVC, 60f).apply { width = 1920; height = 1080; enableHdr = false }
        fallback(ps5, setOf(VideoCodec.HEVC, VideoCodec.H264)).afterRefusal(MoonBridge.VIDEO_FORMAT_H265, 0, false)
        assertEquals(listOf(FormatOption.FORCE_H264, false, 1920, 1080, 60f), ps5.mode())
    }
}
