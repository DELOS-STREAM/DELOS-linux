package com.limelight.shell.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.R
import com.limelight.binding.video.GpuFit
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.UpscalerMode
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a measured GPU greys out in Settings, why, and what a stream then starts with. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en", shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class GpuFitStoreTest {
    private lateinit var context: Context
    private lateinit var store: GpuFitStore
    private val display = GpuDisplay(1920, 1080, 120f)
    private val pearlTide = mapOf("list_resolution" to "1920x1080", "list_fps" to "120", "checkbox_sgsr" to true,
        "list_sgsr_quality" to "pearl", "list_sgsr_supersampling_level" to "1", "list_frame_generation" to "2")

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(GpuFitStore.FILE, Context.MODE_PRIVATE).edit().clear().commit()
        store = GpuFitStore(context)
        store.recordDisplay(display)
    }

    private fun measure(values: Map<String, *>, cost: GpuFit.Cost) = store.record(GpuStream.of(values)!!.size(display), cost)

    private fun note(key: String, values: Map<String, *>) = SettingsHelp.gpuFit(context.resources, key, values, store.verdict(values))

    @Test fun `nothing is greyed out before a measurement`() {
        val verdict = store.verdict(pearlTide)!!
        assertTrue(verdict.pearlFits)
        assertNull(note("checkbox_sgsr", pearlTide))
        assertFalse(verdict.measured)
    }

    @Test fun `a slow GPU greys Pearl out with the stream's resolution`() {
        measure(pearlTide, GpuFit.Cost(7.92f, 10f, 2.6f, 1f))
        assertFalse(store.verdict(pearlTide)!!.pearlFits)
        assertEquals(GpuFitNote(GpuFitState.TOO_SLOW, context.getString(R.string.help_note_gpu_pearl, context.getString(R.string.help_gpu_stream_size, 1080, 120))), note("checkbox_sgsr", pearlTide))
        assertNull(note("checkbox_sgsr", pearlTide + ("list_sgsr_quality" to "sharpen")))
    }

    @Test fun `a GPU that keeps up says so for Pearl and Tide`() {
        val sixty = pearlTide + ("list_fps" to "60")
        measure(sixty, GpuFit.Cost(0.5f, 1f, 0.5f, 0.2f))
        assertEquals(GpuFitNote(GpuFitState.FITS, context.getString(R.string.help_note_gpu_pearl_fits, context.getString(R.string.help_gpu_stream_size, 1080, 60))), note("checkbox_sgsr", sixty))
        assertEquals(GpuFitNote(GpuFitState.FITS, context.getString(R.string.help_note_gpu_tide_fits, context.getString(R.string.help_gpu_stream_size, 1080, 60))), note("list_frame_generation", sixty))
    }

    @Test fun `Tide without room says so whatever the GPU`() {
        val ninety = pearlTide + ("list_fps" to "60")
        store.recordDisplay(GpuDisplay(1920, 1080, 90f))
        assertEquals(GpuFitNote(GpuFitState.TOO_SLOW, context.getString(R.string.help_note_tide_no_room, 60, 90)), note("list_frame_generation", ninety))
    }

    @Test fun `settings turn off a Pearl and Tide that no longer fit, a fitting one stays on`() {
        val prefs = context.getSharedPreferences("gpu_fit_turn_off", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("list_resolution", "1920x1080").putBoolean("checkbox_sgsr", true)
            .putString("list_sgsr_quality", "pearl").putString("list_frame_generation", "2").commit()
        val stream = StreamSettingsStore(SettingsCatalog(context)) { prefs }
        stream.turnOffWhatDoesNotFit(GpuVerdict(pearl = GpuFit.Fit.FITS, tideRoom = true, tide = GpuFit.Fit.FITS, fps = 60, refreshHz = 120, lines = 1080))
        assertTrue(prefs.getBoolean("checkbox_sgsr", false))
        assertEquals("2", prefs.getString("list_frame_generation", null))
        // Not measured yet: nothing changes, except Tide without room
        stream.turnOffWhatDoesNotFit(GpuVerdict(pearl = GpuFit.Fit.FITS, tideRoom = true, tide = GpuFit.Fit.FITS, fps = 60, refreshHz = 120, lines = 1080, measured = false))
        assertTrue(prefs.getBoolean("checkbox_sgsr", false))
        stream.turnOffWhatDoesNotFit(GpuVerdict(pearl = GpuFit.Fit.TOO_SLOW, tideRoom = true, tide = GpuFit.Fit.TOO_SLOW, fps = 60, refreshHz = 120, lines = 1440))
        assertFalse(prefs.getBoolean("checkbox_sgsr", true))
        assertEquals("1", prefs.getString("list_frame_generation", null))
    }

    @Test fun `Sharpen only stays on when Pearl does not fit, Tide without room turns off before a measurement`() {
        val prefs = context.getSharedPreferences("gpu_fit_turn_off_sharpen", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("list_resolution", "1920x1080").putBoolean("checkbox_sgsr", true)
            .putString("list_sgsr_quality", UpscalerMode.SHARPEN_ONLY.value()).putString("list_frame_generation", "3").commit()
        val stream = StreamSettingsStore(SettingsCatalog(context)) { prefs }
        stream.turnOffWhatDoesNotFit(GpuVerdict(pearl = GpuFit.Fit.TOO_SLOW, tideRoom = false, tide = GpuFit.Fit.TOO_SLOW, fps = 120, refreshHz = 120,
            lines = 1080, measured = false))
        assertTrue(prefs.getBoolean("checkbox_sgsr", false))
        assertEquals("1", prefs.getString("list_frame_generation", null))
    }

    @Test fun `settings without a usable resolution give no verdict, a broken base cost is not kept`() {
        assertNull(store.verdict(pearlTide + ("list_resolution" to "native")))
        assertNull(store.verdict(pearlTide - "list_resolution"))
        store.recordBase(false, Float.NaN)
        store.recordBase(true, -1f)
        assertEquals(0f, store.base(false))
        assertEquals(0f, store.base(true))
    }

    @Test fun `settings with only a resolution describe a plain 60 fps SDR stream with Pearl's mode and nothing on`() {
        assertEquals(GpuStream(1280, 720, 60f, hdr = false, pearl = false, pearlMode = true, supersamplingLevel = 1, frameGenMultiplier = 1),
            GpuStream.of(mapOf("list_resolution" to "1280x720")))
        assertNull(GpuStream.of(mapOf("list_resolution" to "1280x720x2")))
        assertNull(GpuStream.of(mapOf("list_resolution" to 720)))
    }

    @Test fun `a stream starts without what does not fit`() {
        measure(pearlTide + ("list_fps" to "60"), GpuFit.Cost(16f, 16f, 2.6f, 1f))
        val config = PreferenceConfiguration().apply {
            width = 1920; height = 1080; fps = 60f; upscalerEnabled = true; upscalerMode = UpscalerMode.PEARL
            supersamplingLevel = 1; frameGenMultiplier = 2
        }
        store.applyTo(config)
        assertFalse(config.upscalerEnabled)
        assertEquals(1, config.frameGenMultiplier)
    }

    @Test fun `results are kept per set of sizes`() {
        measure(pearlTide, GpuFit.Cost(7.92f, 10f, 2.6f, 1f))
        assertTrue(store.verdict(pearlTide + ("list_resolution" to "1280x720"))!!.pearlFits)
    }

    @Test fun `greyed rows follow the verdict, Sharpen only and a feature that is on stay open`() {
        val prefs = context.getSharedPreferences("gpu_fit_rows", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("list_resolution", "1920x1080").putBoolean("checkbox_sgsr", false)
            .putString("list_sgsr_quality", "pearl").putString("list_frame_generation", "1").commit()
        val catalog = SettingsCatalog(context)
        val stream = StreamSettingsStore(catalog) { prefs }
        fun enabled(key: String, gpu: GpuVerdict?) = stream.enabled(catalog.all.first { it.key == key }, null, gpu)
        val slow = GpuVerdict(pearl = GpuFit.Fit.TOO_SLOW, tideRoom = true, tide = GpuFit.Fit.TOO_SLOW, fps = 60, refreshHz = 120, lines = 1080)
        assertFalse(enabled("checkbox_sgsr", slow))
        assertFalse(enabled("list_pearl_net", slow))
        assertTrue(enabled("list_sgsr_quality", slow))
        assertFalse(enabled("list_frame_generation", slow))
        assertTrue(enabled("checkbox_sgsr", null))
        // On (from before the benchmark, or another device), Pearl and Tide can still be turned off
        prefs.edit().putBoolean("checkbox_sgsr", true).putString("list_frame_generation", "2").commit()
        assertTrue(enabled("checkbox_sgsr", slow))
        assertTrue(enabled("list_frame_generation", slow))
        prefs.edit().putBoolean("checkbox_sgsr", false).putString("list_sgsr_quality", "sharpen").commit()
        assertTrue(enabled("checkbox_sgsr", slow))
        assertTrue(enabled("list_sgsr_quality", slow))
        // Sharpen only on: the Mode row cannot go back to a Pearl that does not fit until the upscaler is off
        prefs.edit().putBoolean("checkbox_sgsr", true).commit()
        assertFalse(enabled("list_sgsr_quality", slow))
        assertTrue(enabled("list_sgsr_quality", null))
        prefs.edit().putBoolean("checkbox_sgsr", false).commit()
        // PyroWave runs DELOS Pearl and DELOS Tide in the same output stage: the same verdict greys them out
        prefs.edit().putString("list_frame_generation", "1").putString("list_sgsr_quality", "pearl").putString("video_format", "pyrowave").commit()
        assertFalse(enabled("list_frame_generation", slow))
        assertFalse(enabled("checkbox_sgsr", slow))
        assertFalse(enabled("list_pearl_net", slow))
    }

    @Test fun `Tide that does not fit says so for every codec, unmeasured rows say nothing`() {
        val slow = GpuVerdict(pearl = GpuFit.Fit.FITS, tideRoom = true, tide = GpuFit.Fit.TOO_SLOW, fps = 60, refreshHz = 120, lines = 1440)
        val res = context.resources
        val tooSlow = GpuFitNote(GpuFitState.TOO_SLOW, context.getString(R.string.help_note_gpu_tide, context.getString(R.string.help_gpu_stream_size, 1440, 60)))
        assertEquals(tooSlow, SettingsHelp.gpuFit(res, "list_frame_generation", pearlTide, slow))
        assertEquals(tooSlow, SettingsHelp.gpuFit(res, "list_frame_generation", pearlTide + ("video_format" to "pyrowave"), slow))
        assertNull(SettingsHelp.gpuFit(res, "list_frame_generation", pearlTide, null))
        assertNull(SettingsHelp.gpuFit(res, "list_fps", pearlTide, slow))
    }

    @Test fun `a measured HDR base counts, a broken one is ignored`() {
        val hdr = pearlTide + ("list_fps" to "60") + ("checkbox_enable_hdr" to true)
        measure(hdr, GpuFit.Cost(7.92f, 10f, 2.6f, 1f))
        assertTrue(store.verdict(hdr)!!.pearlFits)
        store.recordBase(true, Float.NaN)
        assertTrue(store.verdict(hdr)!!.pearlFits)
        store.recordBase(true, 9.5f)
        assertFalse(store.verdict(hdr)!!.pearlFits)
        assertTrue(store.verdict(pearlTide + ("list_fps" to "60"))!!.pearlFits)
    }

    @Test fun `on the edge stays allowed and says so in yellow`() {
        val sixty = pearlTide + ("list_fps" to "60")
        // Pearl 1 + 13 ms of a 16.7 ms frame (0.84); Tide alone 1 × 2 + 12 ms (0.84)
        measure(sixty, GpuFit.Cost(13f, 12f, 1f, 1f))
        val verdict = store.verdict(sixty)!!
        assertEquals(GpuFit.Fit.EDGE, verdict.pearl)
        assertTrue(verdict.pearlFits)
        val size = context.getString(R.string.help_gpu_stream_size, 1080, 60)
        assertEquals(GpuFitNote(GpuFitState.EDGE, context.getString(R.string.help_note_gpu_pearl_edge, size)), note("checkbox_sgsr", sixty))
        val tideAlone = sixty + ("checkbox_sgsr" to false)
        assertEquals(GpuFitNote(GpuFitState.EDGE, context.getString(R.string.help_note_gpu_tide_edge, size)), note("list_frame_generation", tideAlone))
    }

    @Test fun `ignoring the limits lets a red Pearl and Tide run, Tide without room still does not`() {
        val ignoring = pearlTide + (IGNORE_LIMITS_KEY to true)
        store.recordDisplay(GpuDisplay(1920, 1080, 240f))
        store.record(GpuStream.of(ignoring)!!.size(GpuDisplay(1920, 1080, 240f)), GpuFit.Cost(7.92f, 10f, 2.6f, 1f))
        val verdict = store.verdict(ignoring)!!
        assertEquals(GpuFit.Fit.TOO_SLOW, verdict.pearl)
        assertTrue(verdict.pearlFits)
        assertTrue(verdict.tideFits)
        val config = PreferenceConfiguration().apply {
            width = 1920; height = 1080; fps = 120f; upscalerEnabled = true; upscalerMode = UpscalerMode.PEARL
            supersamplingLevel = 1; frameGenMultiplier = 2; ignoreGpuFitLimits = true
        }
        store.applyTo(config)
        assertTrue(config.upscalerEnabled)
        assertEquals(2, config.frameGenMultiplier)
        store.recordDisplay(GpuDisplay(1920, 1080, 120f))
        assertFalse(store.verdict(ignoring)!!.tideFits)
    }

    @Test fun `the device benchmark replaces earlier costs and keeps its slow-down, which later single sizes are judged with`() {
        val size = GpuStream.of(pearlTide)!!.size(display)
        val small = pearlTide + ("list_resolution" to "1280x720")
        val smallSize = GpuStream.of(small)!!.size(display)
        measure(small, GpuFit.Cost(1f, 1f, 1f, 1f))
        assertFalse(store.deviceBenchmarkRan())
        val slowdown = GpuFit.Slowdown(2.2f, 1.5f, 1.6f, 1.5f)
        store.recordDeviceBenchmark(mapOf(size.key() to GpuFit.Cost(4f, 5f, 1f, 0.5f)), slowdown)
        assertTrue(store.deviceBenchmarkRan())
        assertEquals(slowdown, GpuFitStore(context).slowdown())
        assertNull(store.cost(smallSize))
        assertEquals(4f, store.cost(size)!!.pearlMs, 0.001f)
        // Pearl 1 + 4 ms of an 8.3 ms frame (120 fps) fits at full speed; slowed (1.5 + 8.8 ms) it does not: yellow, still allowed to run
        measure(small, GpuFit.Cost(4f, 5f, 1f, 1f))
        assertEquals(4f, store.cost(smallSize)!!.pearlMs, 0.001f)
        val verdict = store.verdict(small)!!
        assertEquals(GpuFit.Fit.EDGE, verdict.pearl)
        assertTrue(verdict.pearlFits)
    }

    @Test fun `results outlive an app update, a new benchmark revision measures again and offers the benchmark again`() {
        measure(pearlTide, GpuFit.Cost(7.92f, 10f, 2.6f, 1f))
        store.markDeviceBenchmarkSeen()
        assertTrue(GpuFitStore(context).verdict(pearlTide)!!.measured)
        assertTrue(GpuFitStore(context).deviceBenchmarkSeen())
        context.getSharedPreferences(GpuFitStore.FILE, Context.MODE_PRIVATE).edit().putInt("revision", GpuFit.REVISION - 1).commit()
        val fresh = GpuFitStore(context)
        assertNull(fresh.display())
        assertNull(fresh.verdict(pearlTide))
        assertFalse(fresh.deviceBenchmarkSeen())
    }

    @Test fun `settings without a resolution decide nothing`() {
        assertNull(store.verdict(mapOf("list_fps" to "60")))
        assertNull(GpuStream.of(mapOf("list_resolution" to "native")))
    }
}
