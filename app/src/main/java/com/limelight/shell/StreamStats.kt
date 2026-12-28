package com.limelight.shell

import androidx.annotation.StringRes
import com.limelight.shell.platform.stringResource
import com.limelight.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import com.limelight.shell.ui.EaseSpring
import com.limelight.shell.ui.Motion
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import com.limelight.binding.video.PyroWaveBacklog
import com.limelight.binding.video.FrameQueueStats
import com.limelight.binding.video.SharpenCost
import com.limelight.binding.video.StageSummary
import com.limelight.shell.link.LinkReading
import com.limelight.shell.link.oneDecimal
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.compact
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StagePlanner
import com.limelight.shell.ui.px
import com.limelight.shell.ui.textResources
import com.limelight.shell.ui.tpx
import java.util.Locale

/**
 * Where the statistics panel sits (Settings → Display → Statistics position); kept with the profile. [label] is the English name the
 * settings help is keyed by, [labelRes] the text the player reads.
 */
enum class StatsPosition(val label: String, @StringRes val labelRes: Int, val top: Boolean, val start: Boolean) {
    TOP_LEFT("Top left", R.string.settings_native_stats_top_left, true, true), TOP_RIGHT("Top right", R.string.settings_native_stats_top_right, true, false), // l10n-ignore
    BOTTOM_LEFT("Bottom left", R.string.settings_native_stats_bottom_left, false, true), BOTTOM_RIGHT("Bottom right", R.string.settings_native_stats_bottom_right, false, false); // l10n-ignore

    companion object {
        const val KEY = "ui_stats_position"

        fun read(prefs: com.limelight.shell.platform.SharedPreferences): StatsPosition =
            entries.firstOrNull { it.name == prefs.getString(KEY, null) } ?: TOP_LEFT
    }
}

/**
 * How large the statistics overlay is drawn, in percent (owner, 2026-12-19): Settings → Display → Statistics and the stream menu's
 * Overlay page, [MIN] to [MAX] in steps of [STEP]. Like the other stream settings it is kept per game over the profile, and on a console
 * in the PlayStation settings. The overlay is laid out on its own stage zoomed by [scale] (`StageMetrics.zoomed`), so Full and Compact
 * grow as a whole; the menu's boxes for the statistics scale with it (`statsMenuBox`).
 */
object StatsSize {
    const val KEY = "seekbar_stats_size"
    const val MIN = 80
    const val MAX = 120
    const val STEP = 5
    const val DEFAULT = 100

    /** [percent] inside [MIN]..[MAX] on the nearest step: a stored value from elsewhere never draws an odd size. */
    @JvmStatic fun clamp(percent: Int): Int = (percent.coerceIn(MIN, MAX) - MIN + STEP / 2) / STEP * STEP + MIN

    /** The overlay's zoom for [percent]. */
    @JvmStatic fun scale(percent: Int): Float = clamp(percent) / 100f
}

/** The stream's numbers for the Delos statistics panel, filled by the decoder about once a second. */
class StreamStats @JvmOverloads constructor(
    val width: Int,
    val height: Int,
    val fps: Float,
    /** Frames arriving from the network and frames drawn, per second. */
    val incomingFps: Float,
    val renderingFps: Float,
    val codec: String,
    val hdr: Boolean,
    /** The decoder's name on the device. */
    val decoder: String,
    /** Actual active DELOS output target, null while post-processing is off. */
    val scaleDescription: String?,
    val lossPercent: Float,
    val networkMs: Int,
    val networkVarianceMs: Int,
    val decodeMs: Float,
    /** GPU post-processing after decode (upscaling and final presentation shader). */
    val processingMs: Float,
    /** The PC's own processing time per frame; all -1 when the PC does not report it. */
    val hostMinMs: Float,
    val hostMaxMs: Float,
    val hostMs: Float,
    /** Data received and sent in KB per second, -1 when the device does not count it. */
    val bandwidthKb: Float,
    /** The frame rate of the slowest 1% of recent frames, -1 while too few to tell. */
    val onePercentLowFps: Float = -1f,
    /** PyroWave only (null otherwise): where the video thread falls behind; shown in the full panel. */
    val backlog: PyroWaveBacklog? = null,
    /** What the Sharpen only pass cost in the last window; null while that mode is not running. */
    val sharpen: SharpenCost? = null,
    /** PyroWave only: the rolling reading of the link (null for other codecs and before the first sample); shown in the Link block. */
    val link: LinkReading? = null,
    /** DELOS output only (null otherwise): the frames waiting at the start of a draw, their age and the skipped ones. */
    val frameQueue: FrameQueueStats? = null,
    /** DELOS output only: frame available to display present over the last second; null when the platform gives no present time. */
    val renderLatency: StageSummary? = null,
    /** Variable refresh rate is active for this stream: the panel marks it next to the frame rate. */
    val vrr: Boolean = false,
    /** Frame generation running: the game's own frame rate (repeated frames left out) and the rate shown with the generated frames; -1 otherwise. */
    val gameFps: Float = -1f,
    val shownFps: Float = -1f,
) {
    /**
     * The total latency (#191), measured Moonlight's way and the same on every platform and codec: half the network round trip,
     * the PC's processing when it reports it, and the client time ([StreamMeasurements.completeToPresentMs]). Null while the
     * client time is not measured, or while a console whose round trip is not always known ([ConsoleStats.roundTripNeeded]) has none.
     */
    val totalLatencyMs: Float?
        get() {
            if (networkMs < 0 && console?.roundTripNeeded == true) return null
            val client = measurements?.completeToPresentMs?.takeIf { it >= 0f } ?: return null
            return client + maxOf(networkMs, 0) / 2f + maxOf(hostMs, 0f)
        }

    /** A PlayStation stream's own figures (F9), set by the stream activity; null for a PC stream. */
    var console: ConsoleStats? = null

    /** The stream's sound (channels, spatial audio); null while the device plays none. */
    var audio: com.limelight.binding.audio.AudioReading? = null
    var consoleRepairedPerSecond: Float? = null

    /** Optional precise measurement window; unpublished timings remain negative. */
    var measurements: StreamMeasurements? = null
}

data class StreamMeasurements @JvmOverloads constructor(
    val decodedFps: Float,
    val decodeMs: Float,
    val frameWaitMs: Float,
    val handOffMs: Float,
    /**
     * The client time of the total latency (#191), averaged per frame over the window: from the frame complete (its last packet
     * in) until DELOS handed the finished picture to the display, the present or swap call returning (with the output stage,
     * its present of that picture; DELOS Tide's generated frames are not counted). No display or compositor wait is added.
     * -1 while unmeasured.
     */
    val completeToPresentMs: Float,
    val presentedOnePercentLowFps: Float,
    val receiveMbps: Float,
    val jitterMs: Float,
    val refreshHz: Float,
    val presentIntervalsMs: FloatArray? = null,
    val judderPerSecond: Float? = null,
    val queueMs: Float? = null,
    val renderSyncMs: Float? = null,
    val generationMs: Float? = null,
    val colourMs: Float? = null,
    val targetKbps: Int? = null,
    val repairedPerSecond: Float? = null,
)

/**
 * A console stream's figures since it started: the bitrate the console aims at (CONNECTIONQUALITY, -1 before the first),
 * frames FEC repaired and frames lost, and how often the picture waited for a keyframe.
 */
class ConsoleStats(val targetKbps: Int, val repairedFrames: Long, val lostFrames: Long, val keyframeWaits: Int, val roundTripNeeded: Boolean = false)

/**
 * The Link block's receive row: the app's received rate against the bitrate asked for ("212 of 225 Mb/s"). The rate is
 * the whole app's traffic (audio, control and HTTP included), not video alone, so it can read slightly high.
 */
internal fun linkReceivingText(link: LinkReading): String {
    val target = link.targetKbps / 1000
    return if (link.rxKbps < 0f) "unknown of $target Mb/s" else "${(link.rxKbps / 1000f).toInt()} of $target Mb/s" // l10n-ignore
}

/**
 * The Sharpen pass row: the pass's average and worst time per frame, then the preparation the mode adds before
 * it (the frame copy, or PyroWave's colour conversion), and a note when only the CPU time of submitting
 * the draw could be measured (no GPU timer on the device).
 */
internal fun sharpenPassText(cost: SharpenCost): String = buildString {
    append(String.format(Locale.US, "%.2f ms avg / %.2f max", cost.passAvgMs, cost.passMaxMs))
    if (cost.prepareAvgMs >= 0f) append(String.format(Locale.US, " · %s %.2f ms", cost.prepareName, cost.prepareAvgMs))
    if (!cost.gpuTimed) append(" (CPU submit)")
}

/**
 * The Frame queue row of the DELOS output: how many decoder frames were waiting when a draw started (1 means it
 * kept up), how long the newest had waited, and how many older frames were skipped per second because a newer one was
 * ready, and, when the GPU had too much work in flight, how many frames per second waited for it and were replaced
 * without being drawn ("12.0 GPU busy /s" means the GPU work per frame is longer than the frame interval).
 */
internal fun frameQueueText(queue: FrameQueueStats): String = buildString {
    append(String.format(Locale.US, "%.1f avg / %d max waiting", queue.pendingAvg, queue.pendingMax))
    if (queue.ageAvgMs >= 0f) append(String.format(Locale.US, " · age %.1f / %.1f ms", queue.ageAvgMs, queue.ageMaxMs))
    append(String.format(Locale.US, " · %.1f skipped /s", queue.skippedPerSecond()))
    if (queue.busySkipped > 0) append(String.format(Locale.US, " · %.1f GPU busy /s", queue.busySkippedPerSecond()))
}

/**
 * The Render latency row: how long a decoded frame took from the moment the DELOS output got it until the display
 * presented it (average / 95th percentile / maximum over the last second). Shown only when the platform reports the
 * display's present time. It does not include the controller, network, host or decoding, so it is not the delay
 * between a button press and the changed picture.
 */
internal fun renderLatencyText(stage: StageSummary): String =
    String.format(Locale.US, "%.1f / %.1f / %.1f ms avg/p95/max", stage.avgMs, stage.p95Ms, stage.maxMs)

/**
 * The statistics panel of streams started from the new UI (the prototype's `.perf`), with everything the
 * classic overlay shows. Full: a dark glass box in a corner (top left unless chosen otherwise) with the
 * picture (resolution, FPS, codec) and a list of the details. Compact (the classic Lite mode): one line
 * at the top center. This is what the panel draws; the platform's StreamStatsPanel hosts it over the stream
 * (Android: in the stream's performance overlay container, so showing and hiding it with the overlay setting or the stream
 * menu's Overlay works as before).
 */
internal class StreamStatsContent(
    private val position: StatsPosition,
    compact: Boolean,
    private val colors: com.limelight.shell.ui.DelosColors = com.limelight.shell.ui.delosColors(com.limelight.shell.settings.Appearance(), null),
    /** Whether it starts hidden, to appear with [presence] (the stream's panel: once the stream has arrived). */
    hidden: Boolean = false,
) {
    val stats = mutableStateOf<StreamStats?>(null)
    val compactState = mutableStateOf(compact)
    /** Full's roll-up while the stream menu is open (owner, 2026-12-05). */
    val roll = StatsRoll()

    /** The panel appearing and going (owner, 2026-12-05). */
    val presence = StatsPresence(shown = !hidden)

    /** Where the panel stands beside the controls of DELOS Geranos. */
    val placing = StatsPlacing()

    /** Compact's scrolling row; every view of the capsule shows it at the same place. */
    private var ticker = StatsTicker()

    /** Full or Compact; Compact's row starts again from its beginning. */
    fun setCompact(compact: Boolean) {
        if (compact && !compactState.value) ticker = StatsTicker()
        compactState.value = compact
    }

    @Composable
    internal fun Content(windowGlass: Boolean = false) {
        val snapshot = stats.value ?: return
        CompositionLocalProvider(com.limelight.shell.ui.LocalDelosColors provides colors) {
            val place = placing.place
            StatsOverlay(snapshot, if (place != null) !place.full else compactState.value, position, colors, windowGlass, roll, ticker, presence,
                place, placing.shown::value)
        }
    }
}

/**
 * Where Compact's endless row stands (owner, 2026-12-10): it runs left at a steady speed, a swipe moves it by hand, and after the swipe
 * it waits before running on. In stage pixels, shared by every view that draws the capsule (the stream's and the stream menu's copy):
 * each frame advances it by the time since the last one, so two views drawing the same frame do not move it twice.
 *
 * It also keeps the capsule still while its values change: each reading keeps the widest width it has had ([slot]), so a value that
 * gets shorter and longer again from one update to the next ("9.8 ms", "10.2 ms") no longer pushes everything after it back and forth,
 * and when a reading does grow before the part of the row in view, the row moves on with it, so what is in view stays where it was.
 */
internal class StatsTicker {
    private var offset = 0f
    private var lastNs = 0L
    private var holdUntilNs = 0L
    /** A finger is on the row; observable, so the row's clock runs while it moves the row by hand with reduced motion. */
    var dragging by mutableStateOf(false)
    /** The widest each reading has been, by key, in stage pixels. */
    private val widest = HashMap<Int, Float>()
    /** Where each running reading ended in its copy of the row at the last layout, by key, in stage pixels. */
    private val ends = HashMap<Int, Float>()

    /** Moves the row by a swipe of [delta] stage pixels (right is positive). */
    fun drag(delta: Float) { offset -= delta }

    /** The finger is lifted at [nowNs]: the row waits [holdNs] before it runs on. */
    fun release(nowNs: Long, holdNs: Long) {
        dragging = false
        holdUntilNs = nowNs + holdNs
    }

    /** The row's offset at [nowNs] at [speed] stage pixels a second, within one copy of [length] stage pixels. */
    fun advance(nowNs: Long, speed: Float, length: Float): Float {
        if (lastNs != 0L && !dragging && nowNs >= holdUntilNs) offset += (nowNs - maxOf(lastNs, holdUntilNs)) / 1e9f * speed
        lastNs = nowNs
        if (length > 0f) offset = ((offset % length) + length) % length
        return offset
    }

    /**
     * The width (stage pixels) of the reading under [key] whose text is [width] wide: the widest it has been. Growing wider, it moves
     * everything after it right by the difference; when it lies before the part of the row in view ([pinned]: before the row itself;
     * or ending before the row's left edge), the row moves on by as much once it has run, so nothing in view moves.
     */
    fun slot(key: Int, width: Float, pinned: Boolean): Float {
        val old = widest[key]
        if (old != null && width <= old) return old
        widest[key] = width
        if (old != null && lastNs != 0L && (pinned || (ends[key] ?: Float.POSITIVE_INFINITY) <= offset)) offset += width - old
        return width
    }

    /** The running reading under [key] ends [end] stage pixels into its copy of the row. */
    fun placed(key: Int, end: Float) { ends[key] = end }
}

/**
 * The overlay appearing and going (owner, 2026-12-05): [pill] is the panel itself (Compact grows out of its centre on the popover spring,
 * scaling and fading in; Full fades), [readings] Compact's readings, which fade in once the pill has grown and out before it shrinks
 * back. Like [StatsRoll], one clock for every view that draws the panel.
 */
internal class StatsPresence(shown: Boolean) {
    val pill = Animatable(if (shown) 1f else 0f)
    val readings = Animatable(if (shown) 1f else 0f)

    /** Whether the panel is wanted on screen. */
    var shown by mutableStateOf(shown)
        private set

    /** Whether anything of the panel is on screen: wanted, or still going. */
    val visible: Boolean get() = shown || pill.value != 0f

    /** Shows or hides the panel from wherever it is; [replay] starts the entrance again from nothing (Full became Compact). At once with [reduced] motion. */
    suspend fun to(show: Boolean, reduced: Boolean, replay: Boolean = false) = coroutineScope {
        if (replay) {
            pill.snapTo(0f)
            readings.snapTo(0f)
        }
        shown = show
        val target = if (show) 1f else 0f
        if (reduced) {
            pill.snapTo(target)
            readings.snapTo(target)
            return@coroutineScope
        }
        launch { pill.animateTo(target, tween(Motion.POP_IN, if (show) 0 else Motion.ROLL_STEP, EaseSpring)) }
        launch { readings.animateTo(target, tween(Motion.FADE, if (show) Motion.ROLL_STEP else 0, Motion.Ease)) }
    }
}

/**
 * The panel's [place] beside the controls of DELOS Geranos (null: its own place) and its change to another one: a fade-through, so it
 * crosses no control on the way and its readings change while nobody sees them. One clock for every view that draws the panel.
 */
internal class StatsPlacing {
    var place by mutableStateOf<StatsPlace?>(null)
        private set

    /** How far the panel shows at its [place]. */
    val shown = Animatable(1f)

    /** To [next], from wherever the last change is; [atOnce] with reduced motion or while the panel is not on the screen. */
    suspend fun to(next: StatsPlace?, atOnce: Boolean) {
        if (next != place && !atOnce) shown.animateTo(0f, tween(Motion.INFO_OUT, easing = Motion.Ease))
        place = next
        if (atOnce) shown.snapTo(1f) else shown.animateTo(1f, tween(Motion.FADE, easing = Motion.Ease))
    }
}

/**
 * Full's body under its header while the stream menu is open (owner, 2026-12-05): [box] is how far the body is unrolled (1 whole, 0 the
 * header alone; it springs a little past both ends), [bands] how far each band of readings has risen into it (the trace, Cadence with
 * Client path, Link, Format and output). Kept outside every composition and animated on one clock, so each window that draws the panel
 * (the stream's, and the stream menu's above its blur) shows the same frame, and a composition that starts mid-way joins in.
 */
internal class StatsRoll {
    val box = Animatable(1f)
    val bands = List(BANDS) { Animatable(1f) }

    /** Whether the body is wanted: the menu is closed. */
    var shown by mutableStateOf(true)
        private set

    /**
     * Menu closes ([show]): the box springs down, then the readings rise into it one band after the other. Menu opens: the readings sink
     * away from the bottom band up, then the box springs up to the header. From wherever it is; at once with [reduced] motion.
     */
    suspend fun to(show: Boolean, reduced: Boolean) = coroutineScope {
        shown = show
        val target = if (show) 1f else 0f
        if (reduced) {
            box.snapTo(target)
            bands.forEach { it.snapTo(target) }
            return@coroutineScope
        }
        launch { box.animateTo(target, tween(Motion.POP_IN, if (show) 0 else Motion.ROLL_STEP, EaseSpring)) }
        bands.forEachIndexed { i, band ->
            val order = if (show) i else BANDS - 1 - i
            launch { band.animateTo(target, tween(Motion.ROW_IN, (if (show) Motion.ROLL_STEP else 0) + order * Motion.STAGGER_ROW, EaseSpring)) }
        }
    }

    companion object {
        const val BANDS = 4
    }
}

/**
 * [text] with every space made non-breaking except the ones right after a middle dot: the statistics line may then wrap only between
 * two figures, after the separator.
 */
internal fun keepFigures(text: String): String {
    val out = StringBuilder(text.length)
    var afterDot = false
    for (c in text) {
        when {
            c == '\u00B7' -> { out.append(c); afterDot = true }
            c == ' ' -> out.append(if (afterDot) ' ' else '\u00A0')
            else -> { out.append(c); afterDot = false }
        }
    }
    return out.toString()
}
