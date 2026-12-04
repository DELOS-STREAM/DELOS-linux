package com.limelight.shell

import androidx.annotation.StringRes
import com.limelight.shell.platform.stringResource
import com.limelight.R
import com.limelight.shell.platform.Activity
import android.view.ViewGroup
import android.widget.LinearLayout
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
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
    /** Actual active SGSR target, null while post-processing is off. */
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
    /** SGSR output only (null otherwise): the frames waiting at the start of a draw, their age and the skipped ones. */
    val frameQueue: FrameQueueStats? = null,
    /** SGSR output only: frame available to display present over the last second; null when the platform gives no present time. */
    val renderLatency: StageSummary? = null,
    /** Variable refresh rate is active for this stream: the panel marks it next to the frame rate. */
    val vrr: Boolean = false,
    /** Frame generation running: the game's own frame rate (repeated frames left out) and the rate shown with the generated frames; -1 otherwise. */
    val gameFps: Float = -1f,
    val shownFps: Float = -1f,
) {
    /** The delay summed up: network round trip, the PC's processing when it reports it, and decoding. */
    val totalMs: Float get() = networkMs + maxOf(hostMs, 0f) + decodeMs + processingMs

    /** A PlayStation stream's own figures (F9), set by the stream activity; null for a PC stream. */
    var console: ConsoleStats? = null
}

/**
 * A console stream's figures since it started: the bitrate the console aims at (CONNECTIONQUALITY, -1 before the first),
 * frames FEC repaired and frames lost, and how often the picture waited for a keyframe.
 */
class ConsoleStats(val targetKbps: Int, val repairedFrames: Long, val lostFrames: Long, val keyframeWaits: Int)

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
 * The Frame queue row of the SGSR output stage: how many decoder frames were waiting when a draw started (1 means it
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
 * The Render latency row: how long a decoded frame took from the moment the SGSR output got it until the display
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
 * at the top center. It lives in the stream's performance overlay container, so showing and hiding it
 * with the overlay setting or the stream menu's Overlay works as before.
 */
class StreamStatsPanel internal constructor(
    private val view: ComposeView,
    private val container: ViewGroup,
    private val position: StatsPosition,
    compact: Boolean,
) {
    private val stats = mutableStateOf<StreamStats?>(null)
    private val compactState = mutableStateOf(compact)

    /** Called from the decoder's thread. */
    fun update(next: StreamStats) {
        view.post { stats.value = next }
    }

    /** Debug previews: sets the numbers without the post to the view. */
    internal fun show(next: StreamStats) {
        stats.value = next
    }

    /** Switches between the full panel and the compact line (the stream menu's Overlay). */
    fun setCompact(compact: Boolean) {
        compactState.value = compact
        applyGravity()
    }

    /** Compact statistics stay at the top, independently of the full panel position. */
    private fun applyGravity() {
        (container.layoutParams as? android.widget.FrameLayout.LayoutParams)?.let {
            it.gravity = if (position.top || compactState.value) android.view.Gravity.TOP else android.view.Gravity.BOTTOM
            container.layoutParams = it
        }
    }

    @Composable
    internal fun Content() {
        val s = stats.value ?: return
        val compact = compactState.value
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 40.px, vertical = if (compact) StreamMenuLayout.STATS_COMPACT_TOP.px else 32.px),
            contentAlignment = when {
                compact -> Alignment.TopCenter
                position.start -> Alignment.TopStart
                else -> Alignment.TopEnd
            },
        ) {
            // Over the stream's video (a SurfaceView) nothing can blur it: the documented fallback is a darker tint (docs/GUI.md, "Glass")
            val shape = RoundedCornerShape(if (compact) 999.px else 18.px)
            val glass = Modifier.clip(shape)
                .background(Color.Black.copy(alpha = .7f))
                .border(1.px, Color.White.copy(alpha = .10f), shape)
            if (compact) CompactLine(s, glass) else FullPanel(s, glass)
        }
    }

    /** The compact Mini-HUD line: FPS, 1% low, bandwidth, network/decode/total delay, and color-coded packet loss. */
    @Composable
    private fun CompactLine(s: StreamStats, modifier: Modifier) {
        // A compact stage narrower than the line breaks it in two: only after a separator, never inside a figure ("Network 11 ms" stays whole)
        val wraps = LocalStage.current.compact
        fun figures(text: String) = if (wraps) keepFigures(text) else text
        val fpsColor = healthColor(CompactStatsHealth.fps(s.renderingFps, s.fps), FPS_GREEN)
        val lowColor = healthColor(CompactStatsHealth.low(s.onePercentLowFps, s.fps))
        val netColor = healthColor(CompactStatsHealth.network(s.networkMs))
        val lossColor = healthColor(CompactStatsHealth.loss(s.lossPercent))
        val lowTemplate = stringResource(R.string.stream_stats_compact_low)
        val tailTemplate = stringResource(R.string.stream_stats_compact_tail)
        BasicText(
            buildAnnotatedString {
                fun appendValues(template: String, vararg values: Pair<String, Color>) {
                    var start = 0
                    for (token in FORMAT_TOKEN.findAll(template)) {
                        append(figures(template.substring(start, token.range.first)))
                        if (token.value == "%%") append("%")
                        else {
                            val (value, color) = values[token.groupValues[1].toInt() - 1]
                            withStyle(SpanStyle(color = color)) { append(value) }
                        }
                        start = token.range.last + 1
                    }
                    append(figures(template.substring(start)))
                }
                withStyle(SpanStyle(color = fpsColor, fontWeight = FontWeight.SemiBold)) { append(figures(fpsText(s) { it.toInt().toString() } + if (s.vrr) " VRR" else "")) } // l10n-ignore
                if (s.onePercentLowFps >= 0f) {
                    append("  ·  ")
                    appendValues(lowTemplate, s.onePercentLowFps.toInt().toString() to lowColor)
                }
                if (s.bandwidthKb >= 0f) append(figures("  ·  ${bandwidth(s.bandwidthKb)}"))
                append("  ·  ")
                appendValues(tailTemplate, s.networkMs.toString() to netColor, format(s.decodeMs) to PANEL_TEXT,
                    format(s.totalMs) to PANEL_TEXT, format(s.lossPercent) to lossColor)
            },
            modifier.padding(horizontal = 24.px, vertical = StreamMenuLayout.STATS_COMPACT_PADDING_Y.px),
            // two balanced, centred lines there, not one figure alone on the second
            style = TextStyle(color = PANEL_TEXT, fontFamily = Figtree, fontSize = StreamMenuLayout.STATS_COMPACT_TEXT_SIZE.tpx, lineHeight = StreamMenuLayout.STATS_COMPACT_LINE_HEIGHT.em, fontFeatureSettings = "tnum")
                .let { if (wraps) it.copy(textAlign = TextAlign.Center, lineBreak = LineBreak.Heading) else it },
        )
    }

    /** "60 FPS", or with frame generation the game's rate and the shown one: "60.0 / 120.0 FPS". */
    private fun fpsText(s: StreamStats, figure: (Float) -> String): String = // l10n-ignore
        if (s.shownFps >= 0f) "${figure(s.gameFps)} / ${figure(s.shownFps)} FPS" else "${figure(s.fps)} FPS" // l10n-ignore

    @Composable
    private fun FullPanel(s: StreamStats, modifier: Modifier) {
        // The same health colours as the compact line (owner, 2026-11-27: in both)
        val fpsColor = healthColor(CompactStatsHealth.fps(s.renderingFps, s.fps), FPS_GREEN)
        Column(modifier.padding(horizontal = 22.px, vertical = 16.px), verticalArrangement = Arrangement.spacedBy(10.px)) {
            BasicText(
                buildAnnotatedString {
                    append("${s.width} × ${s.height} · ")
                    withStyle(SpanStyle(color = fpsColor, fontWeight = FontWeight.SemiBold)) { append(fpsText(s) { format(it) } + if (s.vrr) " VRR" else "") } // l10n-ignore
                    append(" · ${s.codec}${if (s.hdr) " HDR" else ""}")
                },
                style = TextStyle(color = PANEL_TEXT, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 20.tpx, fontFeatureSettings = "tnum"),
            )
            if (s.scaleDescription != null) {
                BasicText(
                    s.scaleDescription,
                    style = TextStyle(color = PANEL_TEXT.copy(alpha = .75f), fontFamily = Figtree,
                        fontSize = 17.tpx, fontFeatureSettings = "tnum"),
                )
            }
            val res = textResources()
            // Rows whose value is coloured by its health, by index
            val tints = HashMap<Int, Color>()
            val renderingLabel = stringResource(R.string.stream_stats_rendering)
            val lowLabel = stringResource(R.string.stream_stats_one_percent_low, 1)
            val networkLabel = stringResource(R.string.stream_stats_network)
            val lostLabel = stringResource(R.string.stream_stats_lost_frames)
            val rows = buildList {
                fun tinted(row: Pair<String, String>, color: Color) { tints[size] = color; add(row) }
                add(stringResource(R.string.stream_stats_decoder) to s.decoder)
                add(stringResource(R.string.stream_stats_incoming) to "${format(s.incomingFps)} FPS") // l10n-ignore
                tinted(renderingLabel to "${format(s.renderingFps)} FPS", fpsColor) // l10n-ignore
                if (s.onePercentLowFps >= 0f) tinted(lowLabel to "${format(s.onePercentLowFps)} FPS", healthColor(CompactStatsHealth.low(s.onePercentLowFps, s.fps))) // l10n-ignore
                tinted(networkLabel to "${s.networkMs} ms ± ${s.networkVarianceMs} ms", healthColor(CompactStatsHealth.network(s.networkMs))) // l10n-ignore
                if (s.hostMs >= 0f) add(stringResource(R.string.stream_stats_pc_processing) to "${format(s.hostMs)} ms (${format(s.hostMinMs)}–${format(s.hostMaxMs)})") // l10n-ignore
                add(stringResource(R.string.stream_stats_decoding) to "${format(s.decodeMs, 2)} ms") // l10n-ignore
                s.console?.let { c ->
                    if (c.targetKbps > 0) add(stringResource(R.string.stream_stats_console_bitrate) to "${format(c.targetKbps / 1000f)} Mb/s") // l10n-ignore
                    add(stringResource(R.string.stream_stats_console_frames) to "${c.repairedFrames} / ${c.lostFrames}") // l10n-ignore
                    add(stringResource(R.string.stream_stats_console_keyframes) to c.keyframeWaits.toString())
                }
                if (s.processingMs > 0f) add(stringResource(R.string.stream_stats_upscaling) to "${format(s.processingMs, 2)} ms") // l10n-ignore
                s.frameQueue?.let { add(stringResource(R.string.stream_stats_frame_queue) to frameQueueText(it)) }
                // PyroWave shows the pass with its backlog, the others next to the other post-processing
                if (s.backlog == null) s.sharpen?.let { add(stringResource(R.string.stream_stats_sharpen_pass) to sharpenPassText(it)) }
                s.renderLatency?.let { add(stringResource(R.string.stream_stats_render_latency) to renderLatencyText(it)) }
                add(stringResource(R.string.stream_stats_total_latency) to "${format(s.totalMs)} ms") // l10n-ignore
                if (s.bandwidthKb >= 0f) add(stringResource(R.string.stream_stats_bandwidth) to bandwidth(s.bandwidthKb))
                tinted(lostLabel to "${format(s.lossPercent, 2)} %", healthColor(CompactStatsHealth.loss(s.lossPercent)))
                com.limelight.diag.StreamEncryption.last?.let { add(stringResource(R.string.stream_stats_encryption) to it.text(res)) }
                s.backlog?.let { b ->
                    add(stringResource(R.string.stream_stats_backlog) to "")
                    add(stringResource(R.string.stream_stats_stall) to "${format(b.stallAvgMs)} / ${format(b.stallMaxMs)} ms avg/max") // l10n-ignore
                    add(stringResource(R.string.stream_stats_frame_age) to "${format(b.submitAgeAvgMs)} / ${format(b.submitAgeMaxMs)} ms avg/max") // l10n-ignore
                    add(stringResource(R.string.stream_stats_receive_to_present) to "${format(b.presentAgeAvgMs)} / ${format(b.presentAgeMaxMs)} ms avg/max") // l10n-ignore
                    add(stringResource(R.string.stream_stats_partial_frames) to "${format(b.partialPerSecond)} /s") // l10n-ignore
                    add(stringResource(R.string.stream_stats_skipped) to "${format(b.skippedPerSecond)} /s") // l10n-ignore
                    s.sharpen?.let { add(stringResource(R.string.stream_stats_sharpen_pass) to sharpenPassText(it)) }
                }
                s.link?.let { l ->
                    add(stringResource(R.string.stream_stats_link) to "")
                    add(stringResource(R.string.stream_stats_receiving) to linkReceivingText(l))
                    add(stringResource(R.string.stream_stats_partial_lost) to "${oneDecimal(l.partialPerSecond)} / ${oneDecimal(l.lostPerSecond)} frames/s") // l10n-ignore
                    add(stringResource(R.string.stream_stats_verdict) to l.text(res))
                }
            }
            val label = TextStyle(color = PANEL_TEXT.copy(alpha = .6f), fontFamily = Figtree, fontSize = 17.tpx, lineHeight = 1.5.em)
            val value = label.copy(color = PANEL_TEXT, fontFeatureSettings = "tnum")
            Row(horizontalArrangement = Arrangement.spacedBy(24.px)) {
                Column { rows.forEach { BasicText(it.first, style = label) } }
                Column { rows.forEachIndexed { i, row -> BasicText(row.second, style = tints[i]?.let { value.copy(color = it) } ?: value) } }
            }
        }
    }

    companion object {
        @JvmStatic
        fun attach(activity: Activity, container: ViewGroup, compact: Boolean): StreamStatsPanel {
            val view = ComposeView(activity)
            val settings = ProfileStore.currentSettings(activity)
            val appearance = AppearanceStore { settings }.appearance.value
            // The corner is a per-game setting: this game's launch values over the profile
            val panel = StreamStatsPanel(view, container, StatsPosition.read(com.limelight.shell.settings.GameSettingsStore.overlay(activity, settings)), compact)
            panel.applyGravity()
            val metrics = activity.resources.displayMetrics
            // The stage the rest of the new UI is laid out on (the stream menu's Stage plans it the same way), so the panel keeps its
            // size and place relative to the menu on every window shape
            val plan = StagePlanner.plan(metrics.widthPixels / metrics.density, metrics.heightPixels / metrics.density)
            view.setContent {
                CompositionLocalProvider(LocalStage provides StageMetrics(plan.dpPerPx, appearance.uiScale / 100f, plan.stageWidth, plan.stageHeight, plan.shape)) {
                    panel.Content()
                }
            }
            container.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return panel
        }

        private fun format(value: Float, decimals: Int = 1) = String.format(Locale.US, "%.${decimals}f", value)

        // Bytes like the classic overlay, and bits like bitrate settings (the KB are KiB)
        private fun bandwidth(kb: Float): String {
            val megabits = kb * 1024f * 8f / 1_000_000f
            val bytes = if (kb >= 1000f) "${format(kb / 1024f)} MB/s" else "${kb.toInt()} KB/s" // l10n-ignore
            val bits = if (megabits >= 100f) "${megabits.toInt()} Mb/s" else "${format(megabits)} Mb/s" // l10n-ignore
            return "$bytes · $bits"
        }

        private val PANEL_TEXT = Color(0xFFE8F0FF)
        private val FPS_GREEN = Color(0xFF7EE2A8)
        private val FORMAT_TOKEN = Regex("""%(?:([1-9])\$[ds]|%)""")
        private fun healthColor(health: CompactStatsHealth.Level, good: Color = PANEL_TEXT) = when (health) {
            CompactStatsHealth.Level.GOOD -> good
            CompactStatsHealth.Level.WARNING -> com.limelight.shell.ui.StatusColors.warn
            CompactStatsHealth.Level.ERROR -> com.limelight.shell.ui.StatusColors.bad
        }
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
