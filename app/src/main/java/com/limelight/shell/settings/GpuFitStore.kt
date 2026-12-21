package com.limelight.shell.settings

import com.limelight.binding.video.GpuFit
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.UpscalerMode
import com.limelight.shell.platform.Context
import kotlin.math.roundToInt

/** The display a benchmark measured for: its landscape size, its highest refresh rate, and whether it shows HDR. */
data class GpuDisplay(val width: Int, val height: Int, val refreshHz: Float, val hdr: Boolean = false)

/** What the stream would run with, from the settings or a stream's configuration. */
data class GpuStream(
    val width: Int, val height: Int, val fps: Float, val hdr: Boolean,
    /** DELOS Pearl is on in its Pearl mode (not Sharpen only). */
    val pearl: Boolean,
    /** The upscaler's mode is Pearl, whether the upscaler is on or not. */
    val pearlMode: Boolean,
    val supersamplingLevel: Int, val frameGenMultiplier: Int,
    /** The benchmark's limits are ignored ([IGNORE_LIMITS_KEY]): an option too slow for the device can be turned on anyway. */
    val ignoreLimits: Boolean = false,
) {
    /** The sizes the benchmark runs at for this stream on [display]. */
    fun size(display: GpuDisplay): GpuFit.Size = GpuFit.Size.of(width, height, display.width, display.height, supersamplingLevel, hdr)

    companion object {
        /** The stream the settings [values] describe; null without a resolution of the form "W x H". */
        fun of(values: Map<String, *>): GpuStream? {
            val (w, h) = (values["list_resolution"] as? String)?.split('x')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 } ?: return null
            val mode = UpscalerMode.fromValue(values["list_sgsr_quality"] as? String ?: UpscalerMode.PEARL.value()) == UpscalerMode.PEARL
            val upscaler = values["checkbox_sgsr"] as? Boolean ?: false
            return GpuStream(w, h, (values["list_fps"] as? String)?.toFloatOrNull() ?: 60f, values["checkbox_enable_hdr"] as? Boolean ?: false,
                upscaler && mode, mode, PreferenceConfiguration.parseSupersamplingLevel(values["list_sgsr_supersampling_level"] as? String ?: "1"),
                PreferenceConfiguration.parseFrameGenMultiplier(values["list_frame_generation"] as? String ?: "1"),
                values[IGNORE_LIMITS_KEY] as? Boolean ?: false)
        }

        /** The stream a configuration starts with. */
        @JvmStatic fun of(config: PreferenceConfiguration): GpuStream = GpuStream(config.width, config.height, config.fps, config.enableHdr,
            config.upscalerEnabled && config.upscalerMode == UpscalerMode.PEARL, config.upscalerMode == UpscalerMode.PEARL,
            config.supersamplingLevel, config.frameGenMultiplier, config.ignoreGpuFitLimits)
    }
}

/** The setting that ignores the benchmark's limits (owner, 2026-12-14): red options stay red but can be turned on. */
const val IGNORE_LIMITS_KEY = "checkbox_ignore_gpu_fit"

/**
 * How well DELOS Pearl and DELOS Tide fit this stream on this device ([GpuFit]): [pearl] and [tide] are FITS while nothing was
 * measured for these sizes yet ([measured] false). [pearlFits] and [tideFits] say whether the option may run: anything but red, or
 * red with the limits ignored ([ignoreLimits]); Tide never runs without room.
 */
data class GpuVerdict(val pearl: GpuFit.Fit, val tideRoom: Boolean, val tide: GpuFit.Fit, val fps: Int, val refreshHz: Int, val lines: Int,
                      val measured: Boolean = true,
                      /** Not measured yet and the benchmark for these sizes is running or waiting its turn. */
                      val testing: Boolean = false,
                      val ignoreLimits: Boolean = false) {
    val pearlFits: Boolean get() = pearl != GpuFit.Fit.TOO_SLOW || ignoreLimits
    val tideFits: Boolean get() = tideRoom && (tide != GpuFit.Fit.TOO_SLOW || ignoreLimits)

    companion object {
        /**
         * The verdict of [stream] on [display] with the benchmark's full-speed [cost] (null: not measured yet), the chip's [slowdown]
         * under sustained load and the measured [baseMs].
         */
        fun of(stream: GpuStream, display: GpuDisplay, cost: GpuFit.Cost?, slowdown: GpuFit.Slowdown, baseMs: Float): GpuVerdict {
            val room = GpuFit.tideRoom(stream.fps, display.refreshHz)
            val slowed = cost?.let { slowdown.apply(it) }
            val pearl = if (cost == null || slowed == null) GpuFit.Fit.FITS
                else GpuFit.fit(GpuFit.pearlLoad(cost, baseMs, stream.fps), GpuFit.pearlLoad(slowed, baseMs, stream.fps))
            val pearlRuns = stream.pearl && (pearl != GpuFit.Fit.TOO_SLOW || stream.ignoreLimits)
            val tide = if (cost == null || slowed == null) GpuFit.Fit.FITS else GpuFit.fit(
                GpuFit.tideLoad(cost, baseMs, stream.fps, display.refreshHz, stream.frameGenMultiplier, pearlRuns),
                GpuFit.tideLoad(slowed, baseMs, stream.fps, display.refreshHz, stream.frameGenMultiplier, pearlRuns))
            return GpuVerdict(pearl, room, if (room) tide else GpuFit.Fit.TOO_SLOW, stream.fps.roundToInt(), display.refreshHz.roundToInt(),
                stream.height, cost != null, ignoreLimits = stream.ignoreLimits)
        }
    }
}

/** The benchmark's result for a row: it fits, it is on the edge, it does not, or the benchmark is still running. */
enum class GpuFitState { FITS, EDGE, TOO_SLOW, TESTING }

/** The benchmark's result as a row and its help show it ([SettingsHelp.gpuFit]): its [state] and the sentence that says so. */
data class GpuFitNote(val state: GpuFitState, val text: String)

/** What Settings knows about this device's GPU for the settings [values] (null: nothing to decide yet). */
fun interface GpuFitHistory {
    fun verdict(values: Map<String, *>): GpuVerdict?

    companion object {
        val NONE = GpuFitHistory { null }
    }
}

/**
 * This device's benchmark results ([GpuFit]), kept until the benchmark's revision changes ([GpuFit.REVISION]): the passes' cost per
 * set of sizes, the display they were measured for, the base cost of a shown frame that streams measured (DELOS for Linux's HDR
 * window), and whether the device benchmark ran or was skipped. Settings runs the benchmark for sizes it has no cost for
 * ([platformGpuBenchmark]) and greys out what does not fit; a stream starts without it.
 */
class GpuFitStore(context: Context) : GpuFitHistory {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    init {
        if (prefs.getInt(REVISION, 0) != GpuFit.REVISION) prefs.edit().clear().putInt(REVISION, GpuFit.REVISION).apply()
    }

    fun cost(size: GpuFit.Size): GpuFit.Cost? = GpuFit.Cost.decode(prefs.getString(COST + size.key(), null))

    /** Keeps [cost] measured at full speed at [size] (a single size measured on its own; the device benchmark's slow-down applies to it). */
    fun record(size: GpuFit.Size, cost: GpuFit.Cost) {
        prefs.edit().putString(COST + size.key(), cost.encode()).apply()
    }

    /**
     * Keeps a whole device benchmark ([GpuBenchmark.runAll]): its full-speed costs, how much slower each pass ran under sustained load,
     * and that it ran; earlier costs are dropped so every size is measured the same way.
     */
    fun recordDeviceBenchmark(costs: Map<String, GpuFit.Cost>, slowdown: GpuFit.Slowdown) {
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith(COST) }.forEach { edit.remove(it) }
        costs.forEach { (key, cost) -> edit.putString(COST + key, cost.encode()) }
        edit.putString(SLOWDOWN, slowdown.encode()).putBoolean(DEVICE_BENCHMARK, true).putBoolean(DEVICE_BENCHMARK_SEEN, true).apply()
    }

    /** How much slower each pass ran under sustained load in the last device benchmark (none before one ran). */
    fun slowdown(): GpuFit.Slowdown = GpuFit.Slowdown.decode(prefs.getString(SLOWDOWN, null))

    /** Whether the device benchmark ran with this revision. */
    fun deviceBenchmarkRan(): Boolean = prefs.getBoolean(DEVICE_BENCHMARK, false)

    /** Whether the device benchmark ran or was skipped with this revision: the start does not offer it again. */
    fun deviceBenchmarkSeen(): Boolean = prefs.getBoolean(DEVICE_BENCHMARK_SEEN, false)

    fun markDeviceBenchmarkSeen() {
        prefs.edit().putBoolean(DEVICE_BENCHMARK_SEEN, true).apply()
    }

    /** The display Settings last measured for, or null. */
    fun display(): GpuDisplay? {
        val w = prefs.getInt(DISPLAY_WIDTH, 0)
        val h = prefs.getInt(DISPLAY_HEIGHT, 0)
        val hz = prefs.getFloat(DISPLAY_HZ, 0f)
        return if (w > 0 && h > 0 && hz > 0f) GpuDisplay(w, h, hz) else null
    }

    fun recordDisplay(display: GpuDisplay) {
        if (display.copy(hdr = false) == display()) return
        prefs.edit().putInt(DISPLAY_WIDTH, display.width).putInt(DISPLAY_HEIGHT, display.height).putFloat(DISPLAY_HZ, display.refreshHz).apply()
    }

    /** The base cost of a shown frame that streams measured ([tenBit]: HDR), 0 when none did. */
    fun base(tenBit: Boolean): Float = prefs.getFloat(if (tenBit) BASE_HDR else BASE_SDR, 0f)

    fun recordBase(tenBit: Boolean, ms: Float) {
        if (ms > 0f && ms.isFinite()) prefs.edit().putFloat(if (tenBit) BASE_HDR else BASE_SDR, ms).apply()
    }

    /** The verdict of [stream] on the measured display; null before Settings measured one. */
    fun verdict(stream: GpuStream): GpuVerdict? {
        val display = display() ?: return null
        return GpuVerdict.of(stream, display, cost(stream.size(display)), slowdown(), base(stream.hdr))
    }

    override fun verdict(values: Map<String, *>): GpuVerdict? = GpuStream.of(values)?.let { verdict(it) }

    /**
     * A stream starts with what Settings shows: DELOS Pearl or DELOS Tide greyed out for its configuration do not run ([config]
     * changed in place). Tide without room runs, as it makes no frames there.
     */
    fun applyTo(config: PreferenceConfiguration) {
        val verdict = verdict(GpuStream.of(config)) ?: return
        if (config.upscalerEnabled && config.upscalerMode == UpscalerMode.PEARL && !verdict.pearlFits) config.upscalerEnabled = false
        if (config.frameGenMultiplier > 1 && verdict.tideRoom && !verdict.tideFits) config.frameGenMultiplier = 1
    }

    companion object {
        const val FILE = "delos_gpu_fit"
        private const val REVISION = "revision"
        private const val COST = "cost:"
        private const val DISPLAY_WIDTH = "display_width"
        private const val DISPLAY_HEIGHT = "display_height"
        private const val DISPLAY_HZ = "display_hz"
        private const val BASE_SDR = "base_sdr"
        private const val BASE_HDR = "base_hdr"
        private const val SLOWDOWN = "slowdown"
        private const val DEVICE_BENCHMARK = "device_benchmark"
        private const val DEVICE_BENCHMARK_SEEN = "device_benchmark_seen"
    }
}
