package com.limelight.shell

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.limelight.R
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.OVER_VIDEO_PLATE
import com.limelight.shell.ui.*
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val labels = listOf(
    R.string.stats_overlay_received, R.string.stats_overlay_decoded, R.string.stats_overlay_drawn, R.string.stats_overlay_low,
    R.string.stats_overlay_jitter, R.string.stats_overlay_judder, R.string.stats_overlay_total, R.string.stats_overlay_host,
    R.string.stats_overlay_decode, R.string.stats_overlay_queue, R.string.stats_overlay_wait, R.string.stats_overlay_handoff,
    R.string.stats_overlay_render, R.string.stats_overlay_upscale, R.string.stats_overlay_generation, R.string.stats_overlay_pyrowave,
    R.string.stats_overlay_colour, R.string.stats_overlay_sharpen, R.string.stats_overlay_rtt, R.string.stats_overlay_variation,
    R.string.stats_overlay_loss, R.string.stats_overlay_target, R.string.stats_overlay_rate, R.string.stats_overlay_repairs,
    R.string.stats_overlay_keyframe, R.string.stats_overlay_resolution, R.string.stats_overlay_codec, R.string.stats_overlay_range,
    R.string.stats_overlay_decoder, R.string.stats_overlay_display, R.string.stats_overlay_vrr, R.string.stats_overlay_game,
    R.string.stats_overlay_encryption, R.string.stats_overlay_audio,
)

/** The tags of Compact's row groups, by [StatsMetric.pages] section; the three timing sections share one. */
@Composable
private fun pageTag(section: Int): String = when (section) {
    0 -> stringResource(R.string.stats_overlay_page_cadence)
    1, 2, 3 -> stringResource(R.string.stats_overlay_page_timing)
    4 -> stringResource(R.string.stats_overlay_link)
    5 -> stringResource(R.string.stats_overlay_recovery)
    6 -> stringResource(R.string.stats_overlay_picture)
    else -> stringResource(R.string.stats_overlay_output)
}

/**
 * Where the full statistics stand beside the controls of DELOS Geranos ([controls], pixels of the overlay's stage) for the stream's readings
 * [s]; null at their own place ([statsPlace]), as the [compact] ones always are. [scale]: the overlay's size, by which [stage] is zoomed.
 */
@Composable
internal fun rememberStatsPlace(s: StreamStats?, compact: Boolean, position: StatsPosition, controls: List<StageBox>, stage: StageMetrics,
                                scale: Float): StatsPlace? {
    if (s == null || compact || controls.isEmpty()) return null
    val words = statsWords(tide = s.gameFps >= 0f && s.shownFps >= 0f)
    val encrypted = com.limelight.diag.StreamEncryption.last != null
    val height = remember(s, encrypted) { fullStatsHeight(StatsMetric.entries.filterTo(HashSet()) { statsApplicable(it, s, encrypted) }) }
    return remember(position, stage, controls, height, words) {
        statsPlace(position, stage, STATS_CONTROL_AIR / scale, controls, height, words)
    }
}

@Composable
private fun statsWords(tide: Boolean) = StatsWords(stringResource(R.string.stats_overlay_sign), StatsMetric.pins.map { stringResource(labels[it.ordinal]) },
    compactPinShortLabels(), tide)

/** [compactStatsRoom] in the player's language, pixels of the overlay's [stage]; none before that has a size. */
@Composable
internal fun rememberCompactRoom(stage: StageMetrics, scale: Float): StatsRoom {
    val words = statsWords(tide = false)
    return remember(stage, scale, words) { if (stage.stageWidth <= 0f) StatsRoom.None else compactStatsRoom(stage, scale, words) }
}

/**
 * The statistics overlay as approved in `build/stats-proto` (#162): Full is the C panel (660 stage px, flat 72 % plate with an
 * accent wash, frame-time trace, grouped two-column readings), Compact the F capsule (sign, four pins, one cross-fading page of
 * fixed slots spread over the remaining width, page marker). Every reading has a fixed JetBrains Mono slot.
 * [place]: where it stands beside the controls of DELOS Geranos ([compact] is then the place's form), null at its own place; [placed] is
 * how far it shows there ([StatsPlacing]).
 */
@Composable
internal fun StatsOverlay(s: StreamStats, compact: Boolean, position: StatsPosition, colors: DelosColors, windowGlass: Boolean,
                          roll: StatsRoll = remember { StatsRoll() }, ticker: StatsTicker = remember { StatsTicker() },
                          presence: StatsPresence = remember { StatsPresence(shown = true) },
                          place: StatsPlace? = null, placed: () -> Float = { 1f }) {
    if (place?.none == true) return
    val safe = LocalStage.current.safe
    val tv = rememberTv()
    val margin = StreamMenuLayout.STATS_EDGE_INSET
    val vertical = StreamMenuLayout.STATS_EDGE_INSET
    // The Compact notch hangs from the top edge whatever the corner setting; Full keeps its corner's edge inset
    val atTop = compact || position.top
    val placement = if (windowGlass) Modifier.fillMaxWidth() else if (place != null) Modifier.standAt(place, position.top) else Modifier.fillMaxWidth().absolutePadding(
        left = margin.px + safe.left.px, right = margin.px + safe.right.px,
        top = if (compact) safe.top.px else if (atTop) vertical.px + safe.top.px else 0.px,
        bottom = if (atTop) 0.px else vertical.px + safe.bottom.px,
    )
    val locale = Locale.forLanguageTag(androidx.compose.ui.text.intl.Locale.current.toLanguageTag())
    // Jitter is the standard deviation of frame spacing: the symbol is JetBrains Mono's own, not a translated word
    val names = labels.mapIndexed { i, id -> stringResource(id) + if (i == StatsMetric.JITTER.ordinal) " σ" else "" } // l10n-ignore: σ symbol
    val active = stringResource(R.string.stats_overlay_active)
    val inactive = stringResource(R.string.stats_overlay_inactive)
    val resource = textResources()
    val encrypt = com.limelight.diag.StreamEncryption.last?.shortText(resource)
    val spatial = stringResource(R.string.stats_overlay_audio_spatial)
    val values = remember(s, active, inactive, encrypt, spatial) { statsValues(s, active, inactive, encrypt, spatial) }
    // Readings this stream cannot have stay out of both overlays instead of showing a dash
    val shown = remember(s, encrypt) { StatsMetric.entries.filter { statsApplicable(it, s, encrypt != null) }.toSet() }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val base = TextStyle(color = colors.text, fontFamily = JetBrainsMono, fontSize = (if (compact) 15 else 16).fixedTpx,
        lineHeight = (if (compact) 1.15 else 1.24).em,
        shadow = if (compact) null else Shadow(colors.bg, Offset(0f, with(density) { 1.px.toPx() }), with(density) { 2.px.toPx() }))
    val zero = remember(base, measurer) { measurer.measure("0", base).size.width }
    fun slot(metric: StatsMetric) = with(density) { (zero * metric.slots).toDp() }
    val valueWeight = FontWeight(if (compact) 650 else 550)

    @Composable
    fun Value(metric: StatsMetric, size: androidx.compose.ui.unit.TextUnit = base.fontSize) {
        val text = values[metric.ordinal]
        val unavailable = text == "—" // l10n-ignore: unavailable data marker
        BasicText(text, Modifier.width(slot(metric)), base.copy(fontSize = size, textAlign = TextAlign.Right,
            fontWeight = if (unavailable) FontWeight.Normal else valueWeight,
            color = if (unavailable) colors.text2 else statsColor(metric, s, colors)), maxLines = 1, softWrap = false)
    }

    Box(placement, contentAlignment = if (compact) Alignment.Center else if (position.start) Alignment.CenterStart else Alignment.CenterEnd) {
        if (compact) {
            val fit = place?.fit ?: rememberCompactStatsFit()
            val shape = compactNotchShape(fit, hangs = place?.hangs != false)
            val wash = Brush.horizontalGradient(0f to colors.accent.copy(alpha = STATS_WASH_ALPHA), .42f to Color.Transparent)
            // Appearing, the notch slides down out of the top edge on the popover spring (no overshoot past its place: it stays on the
            // edge), then its readings slide in after it, fading; going, the reverse. In its own blurred window the window itself
            // slides (CompactStatsGlass), so the blur never lies outside the notch. Away from the edge it has nothing to slide out of: it fades.
            val plate = Modifier.graphicsLayer {
                    if (!windowGlass) {
                        if (place?.hangs != false) translationY = -(1f - presence.pill.value.coerceAtMost(1f)) * size.height
                        else alpha = presence.pill.value.coerceIn(0f, 1f)
                        if (place != null) alpha *= placed()
                    }
                }
                // Over the stream there is nothing for Compose to blur (the picture is another window's): the tint alone, a TV's plate
                .clip(shape).let { if (windowGlass) it else it.background(colors.bg.copy(alpha = OVER_VIDEO_PLATE).let { c -> if (tv) tvPlate(c) else c }) }
                .background(wash)
                .let { if (place?.hangs == false) it.border(1.px, colors.line, shape) else it.notchBorder(shape, colors.line) }
            CompactStrip(plate, fit, place, s, values, names, shown, colors, locale, ticker) { presence.readings.value }
        } else {
            val shape = RoundedCornerShape(18.px)
            val plate = Modifier.graphicsLayer { alpha = presence.pill.value.coerceIn(0f, 1f) * placed() }
                .width(StreamMenuLayout.STATS_FULL_WIDTH.px).clip(shape).background(colors.bg.copy(alpha = OVER_VIDEO_PLATE))
                .background(Brush.verticalGradient(0f to colors.accent.copy(alpha = STATS_WASH_ALPHA), 1f to Color.Transparent, endY = with(density) { 58.px.toPx() }))
                .border(1.px, colors.line, shape).padding(horizontal = 16.px, vertical = 12.px)
            FullPanel(plate, s, base, names, shown, { m, size -> Value(m, size) }, colors, locale, roll)
        }
    }
}

/**
 * Lays the overlay out at [place] on a box as high as the stage, whichever edge its container keeps to. Full in a bottom corner stands on its
 * box's lower edge: [fullStatsHeight] may be a little more than it needs.
 */
@Composable
private fun Modifier.standAt(place: StatsPlace, top: Boolean): Modifier {
    val stage = LocalStage.current
    return layout { measurable, constraints ->
        val px = stage.dpPerPx * density
        val width = ((place.box.right - place.box.left) * px).roundToInt()
        val panel = measurable.measure(Constraints(minWidth = width, maxWidth = width))
        val y = if (place.full && !top) (place.box.bottom * px).roundToInt() - panel.height else (place.box.top * px).roundToInt()
        layout(constraints.maxWidth, (place.stageHeight * px).roundToInt()) { panel.place((place.box.left * px).roundToInt(), y) }
    }
}

/** The Compact notch: square where it meets the top edge, fully round below (owner, 2026-12-06). */
internal val CompactNotchShape = RoundedCornerShape(topStartPercent = 0, topEndPercent = 0, bottomEndPercent = 50, bottomStartPercent = 50)

/**
 * The notch's shape for its [fit]: [CompactNotchShape] for one line; two lines keep their bottom corners at [CompactStatsFit.radius]. One that
 * does not hang from the top edge ([hangs]) is round on every side.
 */
@Composable
internal fun compactNotchShape(fit: CompactStatsFit, hangs: Boolean = true) = if (!hangs) RoundedCornerShape(fit.radius.px)
    else if (!fit.twoLines) CompactNotchShape
    else RoundedCornerShape(topStart = 0.px, topEnd = 0.px, bottomEnd = fit.radius.px, bottomStart = fit.radius.px)

/**
 * The Compact notch's layout on this stage ([compactStatsFit]): the notch is the stage less [StreamMenuLayout.STATS_EDGE_INSET] and
 * the safe inset on each side. The overlay, its blurred window and the desktop's backdrop all read it, so they agree on its size.
 */
@Composable
internal fun rememberCompactStatsFit(): CompactStatsFit {
    val stage = LocalStage.current
    val width = stage.stageWidth - 2 * StreamMenuLayout.STATS_EDGE_INSET - stage.safe.left - stage.safe.right
    val sign = stringResource(R.string.stats_overlay_sign)
    val long = StatsMetric.pins.map { stringResource(labels[it.ordinal]) }
    val short = compactPinShortLabels()
    return remember(width, sign, long, short) { compactStatsFit(width, sign, long, short) }
}

/** The pins' short labels ([StatsMetric.pins] order) for the two-line notch where the long ones do not fit. */
@Composable
private fun compactPinShortLabels() = listOf("FPS", // l10n-ignore: FPS is the same in every language
    stringResource(R.string.stats_overlay_rtt), stringResource(R.string.stats_overlay_total_short),
    stringResource(R.string.stats_overlay_loss_short))

/** The notch's outline along its sides and bottom: none where it meets the top edge. */
private fun Modifier.notchBorder(shape: Shape, color: Color): Modifier = drawWithContent {
    drawContent()
    val width = 1f.coerceAtLeast(density)
    val outline = shape.createOutline(size, layoutDirection, this)
    clipRect(top = width) { drawOutline(outline, color, style = Stroke(width)) }
}

/** The accent wash at the start of both overlays' plates: a hint of the theme's colour (owner, 2026-12-06: was .1, too strong). */
private const val STATS_WASH_ALPHA = .05f

@Composable
private fun Kicker(text: String, size: Int, spacing: Float, color: Color, locale: Locale) {
    BasicText(text.uppercase(locale), style = TextStyle(color = color, fontFamily = JetBrainsMono, fontSize = size.fixedTpx,
        fontWeight = FontWeight(650), letterSpacing = spacing.em), maxLines = 1, softWrap = false)
}

@Composable
private fun FullPanel(modifier: Modifier, s: StreamStats, base: TextStyle, names: List<String>, shown: Set<StatsMetric>,
                      value: @Composable (StatsMetric, androidx.compose.ui.unit.TextUnit) -> Unit, colors: DelosColors, locale: Locale,
                      roll: StatsRoll) {
    @Composable
    fun Datum(metric: StatsMetric, rule: Boolean = false) {
        Row(Modifier.fillMaxWidth().let { if (rule) it.drawBehind {
                drawLine(colors.line, Offset(0f, size.height - .5f), Offset(size.width, size.height - .5f), 1f) } else it }
            .padding(vertical = 1.px), horizontalArrangement = Arrangement.spacedBy(8.px), verticalAlignment = Alignment.Bottom) {
            BasicText(names[metric.ordinal], Modifier.weight(1f), base.copy(color = colors.text2), maxLines = 1, softWrap = false,
                overflow = TextOverflow.Ellipsis)
            value(metric, base.fontSize)
        }
    }
    @Composable
    fun Group(title: Int, metrics: List<StatsMetric>, modifier: Modifier = Modifier, rules: Boolean = false) {
        val visible = metrics.filter { it in shown }
        if (visible.isEmpty()) return
        Column(modifier.fillMaxWidth()) {
            Box(Modifier.padding(bottom = 2.px)) { Kicker(stringResource(title), 12, .08f, colors.accent2Text, locale) }
            visible.forEach { Datum(it, rules) }
        }
    }
    // Menu opens: the readings sink away band by band, then the box springs up to its header; menu closes: the box springs down, then
    // the readings rise into it band by band (owner, 2026-12-05; StatsRoll). Read in layout and drawing only, so no frame recomposes.
    val density = LocalDensity.current
    val bounce = with(density) { Motion.ROLL_BOUNCE.px.toPx() }
    val rise = with(density) { Motion.RISE.px.toPx() }
    // Past either end the box goes ROLL_BOUNCE at the spring's peak, whatever its height
    fun past(over: Float) = (over / Motion.SPRING_PEAK).coerceIn(0f, 1f) * bounce
    fun Modifier.band(i: Int) = graphicsLayer {
        val risen = roll.bands[i].value
        alpha = risen.coerceIn(0f, 1f)
        translationY = (1f - risen) * rise
    }
    // Rolling up, the plate springs a little above the header's foot (into its own padding) before it settles
    Column(modifier.layout { measurable, constraints ->
        val panel = measurable.measure(constraints)
        layout(panel.width, (panel.height - past(-roll.box.value).roundToInt()).coerceAtLeast(constraints.minHeight)) { panel.place(0, 0) }
    }) {
        // Header: kicker and the drawn FPS
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Symbol(Symbols.OVERLAY, 20.fixedTpx, colors.accentText)
            Spacer(Modifier.width(10.px))
            Box(Modifier.weight(1f)) { Kicker(stringResource(R.string.stats_overlay_title), 12, .075f, colors.accentText, locale) }
            val drawn = s.renderingFps.takeIf { it >= 0f }?.let { Math.round(it).coerceAtMost(999).toString() } ?: "—" // l10n-ignore: unavailable data marker
            val lead = base.copy(fontSize = 27.fixedTpx, lineHeight = 1.em, fontWeight = FontWeight(650), shadow = null)
            val three = with(LocalDensity.current) { (rememberTextMeasurer().measure("000", lead).size.width).toDp() }
            // The total latency beside the drawn frame rate (owner, 2026-12-10: the reading that matters most, in plain words)
            val total = s.totalLatencyMs?.let { Math.round(it).coerceAtMost(999).toString() } ?: "—" // l10n-ignore: unavailable data marker
            BasicText(total, Modifier.width(three).alignByBaseline(), lead.copy(textAlign = TextAlign.Right), maxLines = 1)
            Spacer(Modifier.width(10.px))
            BasicText(stringResource(R.string.stats_overlay_ms_latency), Modifier.alignByBaseline(),
                base.copy(fontSize = 13.fixedTpx, color = colors.text2, fontWeight = FontWeight(450)), maxLines = 1)
            Spacer(Modifier.width(18.px))
            BasicText(drawn, Modifier.width(three).alignByBaseline(), lead.copy(textAlign = TextAlign.Right), maxLines = 1)
            Spacer(Modifier.width(10.px))
            BasicText(stringResource(R.string.stats_overlay_fps_drawn), Modifier.alignByBaseline(),
                base.copy(fontSize = 13.fixedTpx, color = colors.text2, fontWeight = FontWeight(450)), maxLines = 1)
        }
        val unrolled by remember(roll) { derivedStateOf { roll.shown || roll.box.value != 0f } }
        if (unrolled) Column(Modifier.fillMaxWidth().clipToBounds().layout { measurable, constraints ->
            val body = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
            val open = roll.box.value
            val height = (body.height * open.coerceIn(0f, 1f) + past(open - 1f)).roundToInt()
            layout(body.width, height.coerceIn(constraints.minHeight, constraints.maxHeight)) { body.place(0, 0) }
        }) {
        // The rule under the header
        Spacer(Modifier.fillMaxWidth().height(8.px).drawBehind {
            drawLine(colors.line, Offset(0f, size.height - .5f), Offset(size.width, size.height - .5f), 1f) })
        Spacer(Modifier.height(6.px))
        // Frame time trace: the last 42 real presentation intervals around the target line; nothing drawn without present feedback
        val intervals = s.measurements?.presentIntervalsMs?.takeIf { it.size >= 2 }
        // With DELOS Tide the measured presents are the game's pictures: their target is the game's own interval
        val cadence = if (s.gameFps > 0f) s.gameFps else s.fps
        val target = if (cadence > 0f) 1000f / cadence else 0f
        val small = base.copy(fontSize = 12.fixedTpx, color = colors.text2)
        Column(Modifier.fillMaxWidth().band(0).padding(top = 4.px, bottom = 5.px)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 2.px), horizontalArrangement = Arrangement.SpaceBetween) {
                BasicText(stringResource(R.string.stats_overlay_trace), style = small, maxLines = 1)
                BasicText(if (intervals != null && target > 0f) stringResource(R.string.stats_overlay_chart_target,
                    String.format(locale, "%.1f", target)) else stringResource(R.string.stats_overlay_unmeasured), style = small, maxLines = 1)
            }
            Canvas(Modifier.fillMaxWidth().height(30.px)) {
                val unit = size.height / 43f
                val axis = 28f * unit
                drawLine(colors.line, Offset(0f, axis), Offset(size.width, axis), 1f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * unit, 3 * unit)))
                if (intervals != null && target > 0f) {
                    val step = size.width / 41f
                    val first = 42 - intervals.size
                    val path = Path()
                    intervals.forEachIndexed { i, v ->
                        // Held inside the chart: a long gap must not cross the text above it
                        val point = Offset((first + i) * step, (28f - (v - target) * 1.48f).coerceIn(1f, 42f) * unit)
                        if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                    }
                    drawPath(path, colors.accent2Text, style = Stroke(1.55f * unit * 43f / 30f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.px)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.px)) {
                Group(R.string.stats_overlay_cadence, StatsMetric.entries.subList(0, 6), Modifier.band(1))
                Group(R.string.stats_overlay_link, StatsMetric.entries.subList(18, 25), Modifier.band(2))
            }
            // The total latency leads the header, not this list
            Box(Modifier.weight(1f).band(1)) { Group(R.string.stats_overlay_timing, StatsMetric.entries.subList(7, 18), rules = true) }
        }
        Spacer(Modifier.height(6.px))
        Column(Modifier.fillMaxWidth().band(3)) {
            Box(Modifier.padding(bottom = 2.px)) { Kicker(stringResource(R.string.stats_overlay_format), 12, .08f, colors.accent2Text, locale) }
            val format = (StatsMetric.pages[6] + StatsMetric.pages[7]).filter { it in shown }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.px)) {
                for (column in 0..1) Column(Modifier.weight(1f)) {
                    format.filterIndexed { i, _ -> i % 2 == column }.forEach { Datum(it) }
                }
            }
        }
        }
    }
}


/** How fast Compact's row runs, in stage pixels per second (owner, 2026-12-10: "medium"). */
private const val STATS_ROW_SPEED = 55f

/** How long Compact's row waits after a swipe before it runs on (owner, 2026-12-10). */
private const val STATS_ROW_HOLD_NS = 5_000_000_000L

/** How far each end of Compact's row fades out, in stage pixels. */
private const val STATS_ROW_FADE = 64f

/**
 * The shortest time between two moves of Compact's row (30 a second, about 1.8 stage px at its speed): the notch lies over the
 * running stream, and moving it at every refresh made the system draw the notch again at the display's full rate (2026-12-13,
 * DELOS Tide judder on the iPad).
 */
private const val STATS_ROW_FRAME_NS = 1_000_000_000L / 30

/**
 * How long the row's clock sleeps after a move before it waits for frames again: a refresh short of [STATS_ROW_FRAME_NS] at
 * 120 Hz, so the next move lands on the first frame due (one wake a move at 60, 90 and 120 Hz) instead of the clock waking at
 * every refresh only to skip it (2026-12-13, StatsBenchActivity on a 120 Hz emulator: the main thread's 110-135 ms a second
 * for the running row fell to 60-80, with the row moving an even 30 times a second instead of 26).
 */
private const val STATS_ROW_SLEEP_MS = 25L

/** A frame this much earlier than [STATS_ROW_FRAME_NS] after the last move still moves the row: frame times jitter a little. */
private const val STATS_ROW_SLACK_NS = 2_000_000L

/**
 * The F capsule at its fixed stage size: a 64 px pill, labels 16 px, readings 22 px and the four pinned readings 24 px, each
 * reading 8 px after its label and 32 px (pins 20 px) before the next. Every other reading the stream can have runs in one endless row to the left, faded at both ends
 * (owner, 2026-12-10, instead of the five-second pages); a swipe moves it either way, and it runs on [STATS_ROW_HOLD_NS] after.
 * Where the row would keep less than [COMPACT_STATS_MIN_RUN] ([fit]), the notch takes two lines: the sign and the pins (short labels
 * where the long ones do not fit), the running row under them across the full width (audit P1 #24, owner 2026-12-15).
 * Beside the controls of DELOS Geranos it shows what [place] has room for.
 */
@Composable
private fun CompactStrip(modifier: Modifier, fit: CompactStatsFit, place: StatsPlace?, s: StreamStats, values: List<String>,
                         names: List<String>, shown: Set<StatsMetric>, colors: DelosColors, locale: Locale, ticker: StatsTicker, readings: () -> Float) {
    val density = LocalDensity.current
    val stagePx = with(density) { 1.px.toPx() }
    val reduceMotion = LocalReducedMotion.current
    val label = TextStyle(color = colors.text2, fontFamily = JetBrainsMono, fontSize = 16.fixedTpx, lineHeight = 1.15.em)
    val reading = label.copy(fontSize = 22.fixedTpx, fontWeight = FontWeight(650))
    val pinned = reading.copy(fontSize = 24.fixedTpx)

    val short = if (fit.shortPins) compactPinShortLabels() else null

    @Composable
    fun Datum(metric: StatsMetric, pin: Boolean, shortLabel: String? = null) {
        // With DELOS Tide the drawn pin reads the game's rate and the shown one, "FPS 60 / 120" (owner, 2026-12-10)
        val tide = pin && metric == StatsMetric.DRAWN && s.gameFps >= 0f && s.shownFps >= 0f
        val text = if (tide) "${statsNumber(s.gameFps, 0, 999, "", locale)} / ${statsNumber(s.shownFps, 0, 999, "", locale)}"
            else values[metric.ordinal]
        val unavailable = text == "—" // l10n-ignore: unavailable data marker
        val style = if (pin) pinned else reading
        Row(Modifier.let { row -> if (pin) row else row.onPlaced { ticker.placed(metric.ordinal, (it.positionInParent().x + it.size.width) / stagePx) } },
            horizontalArrangement = Arrangement.spacedBy(8.px), verticalAlignment = Alignment.CenterVertically) {
            BasicText(if (tide) "FPS" else shortLabel ?: names[metric.ordinal], // l10n-ignore: FPS is the same in every language
                style = label.copy(color = if (pin) colors.accentText else colors.text2), maxLines = 1, softWrap = false)
            // Every reading takes its own width: 8 px after its label, 32 px before the next one (owner, 2026-12-10). It keeps the
            // widest it has been, right-aligned in it, so a value that changes length each update never jerks the row (StatsTicker.slot)
            BasicText(text, Modifier.layout { measurable, constraints ->
                    val value = measurable.measure(constraints.copy(minWidth = 0))
                    val width = maxOf(value.width, (ticker.slot(metric.ordinal, value.width / stagePx, pin) * stagePx).roundToInt())
                    layout(width, value.height) { value.place(width - value.width, 0) }
                }, style = style.copy(fontWeight = if (unavailable) FontWeight.Normal else style.fontWeight,
                color = if (unavailable) colors.text2 else statsColor(metric, s, colors)), maxLines = 1, softWrap = false)
        }
    }
    @Composable
    fun Divider() = Box(Modifier.width(1.px).height(28.px).background(colors.line))

    val tagStyle = TextStyle(fontFamily = JetBrainsMono, fontSize = 13.fixedTpx, fontWeight = FontWeight(650), letterSpacing = .045.em,
        color = colors.accent2Text)
    val signStyle = TextStyle(fontFamily = JetBrainsMono, fontSize = 15.fixedTpx, fontWeight = FontWeight(650), letterSpacing = .07.em)
    val groups = remember(shown) { statsRow { it in shown } }
    val tags = groups.map { (section, _) -> pageTag(section).uppercase(locale) }
    var unitWidth by remember { mutableIntStateOf(0) }
    var windowWidth by remember { mutableIntStateOf(0) }
    val runs = unitWidth > windowWidth && windowWidth > 0
    // One clock for every view that draws the notch: only the layer redraws, at most every STATS_ROW_FRAME_NS, nothing recomposes.
    // It sleeps between two moves (STATS_ROW_SLEEP_MS) and stops while the row stands still (reduced motion, no finger on it)
    var frame by remember { mutableLongStateOf(0L) }
    if (runs && (!reduceMotion || ticker.dragging)) LaunchedEffect(Unit) {
        while (true) {
            val now = withFrameNanos { it }
            if (now - frame >= STATS_ROW_FRAME_NS - STATS_ROW_SLACK_NS) {
                frame = now
                delay(STATS_ROW_SLEEP_MS)
            }
        }
    }
    val rise = with(density) { Motion.RISE.px.toPx() }
    val layer = Modifier.graphicsLayer {
        val shown = readings()
        alpha = shown.coerceIn(0f, 1f)
        translationY = -(1f - shown.coerceAtMost(1f)) * rise
    }

    @Composable
    fun SignAndPins() {
        if (place?.sign != false) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.px)) {
                Symbol(Symbols.OVERLAY, 24.fixedTpx, colors.accentText)
                BasicText(stringResource(R.string.stats_overlay_sign), style = signStyle.copy(color = colors.accentText), maxLines = 1)
            }
            Divider()
        }
        Row(horizontalArrangement = Arrangement.spacedBy((place?.gap ?: 20f).px), verticalAlignment = Alignment.CenterVertically) {
            StatsMetric.pins.forEachIndexed { i, metric -> if (place == null || i < place.pins) Datum(metric, pin = true, shortLabel = short?.get(i)) }
        }
    }

    @Composable
    fun RunningRow(place: Modifier) {
        val stage = LocalStage.current
        Box(place.clipToBounds()
                .onSizeChanged { windowWidth = it.width }
                .pointerInput(ticker) {
                    detectHorizontalDragGestures(
                        onDragStart = { ticker.dragging = true },
                        onDragEnd = { ticker.release(System.nanoTime(), STATS_ROW_HOLD_NS) },
                        onDragCancel = { ticker.release(System.nanoTime(), STATS_ROW_HOLD_NS) },
                    ) { change, amount ->
                        change.consume()
                        ticker.drag(amount / stagePx)
                    }
                }
                // Both ends of the running ticker fade (and dissolve, EdgeDissolve) over STATS_ROW_FADE
                .let { box -> if (!runs) box else box.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .edgeFade(stage, vertical = false, FadeSpec.Live(STATS_ROW_FADE, STATS_ROW_FADE, { it }, { it })) },
            contentAlignment = Alignment.CenterStart) {
            Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).graphicsLayer {
                    if (runs) {
                        frame // redraw at each move of the clock (STATS_ROW_FRAME_NS)
                        translationX = -ticker.advance(System.nanoTime(), if (reduceMotion) 0f else STATS_ROW_SPEED,
                            unitWidth / stagePx) * stagePx
                    }
                }, verticalAlignment = Alignment.CenterVertically) {
                // Two copies end to end: the second fills in behind the first, so the row has no end
                for (copy in 0 until if (runs) 2 else 1) {
                    Row(Modifier.padding(end = 32.px).let { if (copy == 0) it.onSizeChanged { size -> unitWidth = size.width } else it },
                        horizontalArrangement = Arrangement.spacedBy(32.px), verticalAlignment = Alignment.CenterVertically) {
                        groups.forEachIndexed { i, (_, metrics) ->
                            BasicText(tags[i], style = tagStyle, maxLines = 1, softWrap = false)
                            metrics.forEach { Datum(it, pin = false) }
                        }
                    }
                }
            }
        }
    }

    val side = (place?.padding ?: 28f).px
    if (fit.twoLines) {
        // B: 6 above, the sign and the pins on a 52 px line, the running row on the next 52 px line, 4 below (prototype stats-notch)
        Column(modifier.fillMaxWidth().height(fit.height.px).padding(start = side, end = side, top = 6.px, bottom = 4.px).then(layer)) {
            Row(Modifier.height(52.px), horizontalArrangement = Arrangement.spacedBy(20.px), verticalAlignment = Alignment.CenterVertically) {
                SignAndPins()
            }
            RunningRow(Modifier.fillMaxWidth().height(52.px))
        }
    } else if (place?.sign == false) {
        // The pinned readings alone, in the middle of the plate
        Row(modifier.fillMaxWidth().height(fit.height.px).then(layer), horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically) { SignAndPins() }
    } else {
        Row(modifier.fillMaxWidth().heightIn(min = StreamMenuLayout.STATS_COMPACT_HEIGHT.px).padding(horizontal = 28.px).then(layer),
            horizontalArrangement = Arrangement.spacedBy(20.px), verticalAlignment = Alignment.CenterVertically) {
            SignAndPins()
            Divider()
            RunningRow(Modifier.weight(1f).height(StreamMenuLayout.STATS_COMPACT_HEIGHT.px))
        }
    }
}

private fun statsColor(metric: StatsMetric, s: StreamStats, colors: DelosColors) = when (when (metric) {
    StatsMetric.DRAWN -> CompactStatsHealth.fps(s.renderingFps, s.shownFps.takeIf { it > 0 } ?: s.fps)
    StatsMetric.LOW -> s.measurements?.presentedOnePercentLowFps?.takeIf { it >= 0 }?.let { CompactStatsHealth.low(it, s.fps) }
    StatsMetric.RTT -> s.networkMs.takeIf { it >= 0 }?.let { CompactStatsHealth.network(it) }
    StatsMetric.LOSS -> s.lossPercent.takeIf { it >= 0 }?.let { CompactStatsHealth.loss(it) }
    else -> null
}) {
    CompactStatsHealth.Level.GOOD -> StatusColors.ok
    CompactStatsHealth.Level.WARNING -> StatusColors.warn
    CompactStatsHealth.Level.ERROR -> StatusColors.bad
    null -> colors.text
}

internal fun statsValues(s: StreamStats, active: String, inactive: String, encryption: String?, spatial: String = ""): List<String> { // l10n-ignore
    val m = s.measurements
    val locale = Locale.getDefault() // l10n-ignore: called outside composition, with the display locale
    fun number(value: Number?, unit: String = "", decimals: Int = 0, cap: Int = 999) = statsNumber(value, decimals, cap, unit, locale)
    fun ms(value: Number?) = number(value, " ms", 1)
    fun fine(value: Number?) = number(value, " ms", 2)
    fun fps(value: Number?) = number(value, " fps")
    fun bitrate(value: Float?, decimals: Int) = number(value, " Mb/s", decimals, 9999)
    return listOf(
        fps(s.incomingFps), fps(m?.decodedFps), fps(s.renderingFps), fps(m?.presentedOnePercentLowFps), fine(m?.jitterMs),
        number(m?.judderPerSecond, " /s"), ms(s.totalLatencyMs), ms(s.hostMs), fine(m?.decodeMs), fine(m?.queueMs),
        fine(m?.frameWaitMs), fine(m?.handOffMs), fine(m?.renderSyncMs), fine(s.processingMs.takeIf { s.scaleDescription != null }),
        fine(m?.generationMs), fine(s.decodeMs.takeIf { s.backlog != null }), fine(m?.colourMs), fine(s.sharpen?.takeIf { it.gpuTimed }?.passAvgMs),
        ms(s.networkMs), ms(s.networkVarianceMs), number(s.lossPercent, " %", 2, 100),
        bitrate((s.console?.targetKbps ?: m?.targetKbps)?.div(1000f), 0), bitrate(m?.receiveMbps, 1), number(s.consoleRepairedPerSecond, " /s"),
        number(s.console?.keyframeWaits, cap = 99999), "${s.width}×${s.height}", s.codec, if (s.hdr) "HDR" else "SDR",
        statsDecoderName(s.decoder), number(m?.refreshHz, " Hz"),
        (if (s.vrr) active else inactive).take(4),
        if (s.gameFps >= 0 && s.shownFps >= 0) "${number(s.gameFps)} / ${fps(s.shownFps)}" else "—", encryption ?: "—",
        s.audio?.text(spatial) ?: "—",
    )
}

/** A stable short decoder label for the 14-character slot: the codec framework prefix and the ".decoder" suffix dropped. */
/** The decoder's maker, not its MediaCodec name ("c2.qti.hevc.decoder" → "Qualcomm"; owner, 2026-12-10: no code-like names). */
internal fun statsDecoderName(name: String): String { // l10n-ignore: maker names are proper nouns
    val vendor = name.lowercase(Locale.ROOT).removePrefix("c2.").removePrefix("omx.").substringBefore('.')
    return when (vendor) {
        "qti", "qcom" -> "Qualcomm" // l10n-ignore: maker name
        "exynos", "sec" -> "Samsung" // l10n-ignore: maker name
        "mtk", "mediatek" -> "MediaTek" // l10n-ignore: maker name
        "android", "google" -> "Android" // l10n-ignore: maker name
        "amlogic" -> "Amlogic" // l10n-ignore: maker name
        "rk", "rockchip" -> "Rockchip" // l10n-ignore: maker name
        "realtek", "rtk" -> "Realtek" // l10n-ignore: maker name
        "nvidia" -> "NVIDIA" // l10n-ignore: maker name
        "hisi" -> "HiSilicon" // l10n-ignore: maker name
        "unisoc", "sprd" -> "Unisoc" // l10n-ignore: maker name
        "imx" -> "NXP" // l10n-ignore: maker name
        "brcm", "broadcom" -> "Broadcom" // l10n-ignore: maker name
        "intel" -> "Intel" // l10n-ignore: maker name
        else -> vendor.replaceFirstChar { it.titlecase(Locale.ROOT) }
    }
}
