package com.limelight.shell.screens

import androidx.compose.foundation.background
import com.limelight.shell.ui.GlassRole
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.StageMetrics
import kotlin.math.roundToInt
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import com.limelight.shell.ui.fadeEdges
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
import com.limelight.R
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellText
import com.limelight.shell.platform.platformDeviceDetails
import com.limelight.shell.settings.DeviceDetails
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.InitialFocus
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.compact
import com.limelight.shell.ui.headingSize
import com.limelight.shell.ui.PillButton
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.glassHalo
import com.limelight.shell.ui.px
import com.limelight.shell.ui.popEntrance
import com.limelight.shell.ui.staggerEntrance
import com.limelight.shell.ui.textResources
import com.limelight.shell.ui.tpx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.contentAreaPadding

/** The device's facts ([platformDeviceDetails]), read once off the main thread (a GL context the first time and a few files); null while reading. */
@Composable
internal fun rememberDeviceDetails(): DeviceDetails? {
    val context = LocalContext.current
    val details by produceState<DeviceDetails?>(null, context) {
        value = withContext(Dispatchers.Default) { runCatching { platformDeviceDetails(context) }.getOrNull() }
    }
    return details
}

/** The words of the values in the player's language. */
private fun units(res: ShellText) = DeviceDetails.Units(
    cores = { res.getQuantityString(R.plurals.device_details_cores, it, it) },
    gigabytes = { res.getString(R.string.device_details_gigabytes, it) },
    hertz = { res.getString(R.string.device_details_hertz, it) },
    hdr = res.getString(R.string.device_benchmark_hdr_short),
)

private fun DeviceDetails.Row.label(): Int = when (this) {
    DeviceDetails.Row.DEVICE -> R.string.device_details_device
    DeviceDetails.Row.PLATFORM -> R.string.device_details_platform
    DeviceDetails.Row.PROCESSOR -> R.string.device_details_processor
    DeviceDetails.Row.GRAPHICS_CHIP -> R.string.device_details_graphics_chip
    DeviceDetails.Row.GRAPHICS_DRIVER -> R.string.device_details_graphics_driver
    DeviceDetails.Row.DISPLAY -> R.string.device_details_display
    DeviceDetails.Row.MEMORY -> R.string.device_details_memory
}

/** The prototype's icons: a device, a stack, a chip, an image, a terminal, a monitor and a database (the existing glyphs of these code points). */
private fun DeviceDetails.Row.icon(): String = when (this) {
    DeviceDetails.Row.DEVICE -> Symbols.DEVICE_MODEL
    DeviceDetails.Row.PLATFORM -> Symbols.UPSCALER_MODE
    DeviceDetails.Row.PROCESSOR -> Symbols.MEMORY
    DeviceDetails.Row.GRAPHICS_CHIP -> Symbols.IMAGE
    DeviceDetails.Row.GRAPHICS_DRIVER -> Symbols.TERMINAL
    DeviceDetails.Row.DISPLAY -> Symbols.MONITOR
    DeviceDetails.Row.MEMORY -> Symbols.PROVIDER_IGDB
}

/** The label column and the value column of the table, as in the prototype; the values narrower on a compact stage. */
private const val LABEL_COLUMN = 320f
private const val VALUE_COLUMN = 620f

/** The table card's padding at its sides and at its top and bottom. */
private const val CARD_PADDING_X = 40f
private const val CARD_PADDING_Y = 8f

/** The value column on [stage]: [VALUE_COLUMN], narrower where the stage is. */
private fun valueColumn(stage: StageMetrics): Float = minOf(VALUE_COLUMN, stage.stageWidth - 2f * Compact.SIDE - 2f * CARD_PADDING_X - LABEL_COLUMN)

/** The table's columns, the card's padding at its sides and the rows' least height; [DetailsColumns.low]: beside the heading on a phone. */
private class DetailsColumns(val label: Float, val value: Float, val pad: Float, val row: Float) {
    companion object {
        fun of(stage: StageMetrics) = DetailsColumns(LABEL_COLUMN, valueColumn(stage), CARD_PADDING_X, 74f)

        fun low(stage: StageMetrics, area: Float, head: Float) =
            DetailsColumns(DeviceDetailsFit.LOW_LABEL, DeviceDetailsFit.lowValue(area, head, valueColumn(stage)), DeviceDetailsFit.LOW_PAD, DeviceDetailsFit.LOW_ROW)
    }
}

/** The rows the page is measured with while the facts are read: one line each, as most facts are (the table keeps its place, unseen). */
private val PLACEHOLDER_ROWS = DeviceDetails.Row.entries.map { it to " " }

/** The result's glass card around the table or the pager. */
@Composable
private fun Modifier.detailsCard(columns: DetailsColumns): Modifier {
    val colors = LocalDelosColors.current
    val shape = RoundedCornerShape(34.px)
    return glassHalo(shape).clip(shape).glass(GlassRole.PANEL, colors.surface, shape).border(1.px, colors.line, shape).padding(horizontal = columns.pad.px, vertical = CARD_PADDING_Y.px)
}

/** The line between two rows, as wide as the table. */
@Composable
private fun RowLine(columns: DetailsColumns) {
    Box(Modifier.width((columns.label + columns.value).px).height(1.px).background(LocalDelosColors.current.line))
}

/** One row of the table: the accent2 icon and the label in text2, the value beside them (at most two lines). */
@Composable
private fun DetailsRow(row: DeviceDetails.Row, text: String, columns: DetailsColumns) {
    val colors = LocalDelosColors.current
    val res = textResources()
    Row(Modifier.heightIn(min = columns.row.px).padding(vertical = 8.px), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(columns.label.px), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px)) {
            Symbol(row.icon(), 28.tpx, colors.accent2Text)
            BasicText(res.getString(row.label()), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx))
        }
        BasicText(text, Modifier.width(columns.value.px), style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 25.tpx),
            maxLines = 2)
    }
}

/** The [rows] in the benchmark result's glass table: icon and label in text2, the value beside them. */
@Composable
private fun DetailsTable(rows: List<Pair<DeviceDetails.Row, String>>, columns: DetailsColumns, modifier: Modifier = Modifier) {
    Column(modifier.detailsCard(columns)) {
        rows.forEachIndexed { index, (row, text) ->
            if (index > 0) RowLine(columns)
            DetailsRow(row, text, columns)
        }
    }
}

/**
 * The table in pages of [DeviceDetailsFit.PAGE_ROWS] rows in the same card (owner, 2026-12-15; prototype `p2-device.html`, A on a compact
 * stage): a strip at its top (the benchmark pager's arrows around a position bar per page, [PagerCorner]) and, clipped to one page, the
 * pages side by side, as high as the fullest one, moved to [page] on the geometry spring and fading at the clip's sides and page by page
 * while they turn (the benchmark pager's turn, [PagerTurn]). [onPage] null: composed only to be measured.
 */
@Composable
private fun DetailsPager(rows: List<Pair<DeviceDetails.Row, String>>, page: Int, onPage: ((Int) -> Unit)?, modifier: Modifier = Modifier) {
    val stage = LocalStage.current
    val reduced = LocalReducedMotion.current
    val columns = DetailsColumns.of(stage)
    val width = columns.label + columns.value
    val pages = rows.chunked(DeviceDetailsFit.PAGE_ROWS)
    val at = animateFloatAsState(page.toFloat(), if (reduced || onPage == null) snap<Float>()
        else spring(dampingRatio = Motion.GEO_DAMPING, stiffness = Motion.GEO_STIFFNESS, visibilityThreshold = .001f), label = "detailsPage")
    val turn = PagerTurn(at = { at.value }, rest = page.toFloat())
    Column(modifier.detailsCard(columns)) {
        if (pages.size > 1) {
            Box(Modifier.width(width.px).height(DeviceDetailsFit.STRIP.px), contentAlignment = Alignment.Center) { PagerCorner(pages.size, page, onPage) }
            RowLine(columns)
        }
        Box(Modifier.width(width.px).pagerClip(turn, stage)) {
            Layout(content = {
                pages.forEachIndexed { i, shown ->
                    Column(Modifier.graphicsLayer { alpha = turn.alpha(i) }) {
                        shown.forEachIndexed { index, (row, text) ->
                            if (index > 0) RowLine(columns)
                            DetailsRow(row, text, columns)
                        }
                    }
                }
            }) { measurables, constraints ->
                val pageWidth = constraints.maxWidth
                val placeables = measurables.map { it.measure(Constraints(minWidth = pageWidth, maxWidth = pageWidth)) }
                layout(pageWidth, placeables.maxOf { it.height }) {
                    // Read while placing: a turn moves the pages without measuring them again
                    placeables.forEachIndexed { i, placeable -> placeable.place(((i - at.value) * pageWidth).roundToInt(), 0) }
                }
            }
        }
    }
}

/** The parts rise in one after another, 80 ms apart, like the benchmark result. */
private const val ENTRANCE_STEP = 80

/**
 * The fade at a page's cut edges while its last layout scrolls because no layout fits (L12): the device page, the benchmark's result
 * slide, "Who's playing?".
 */
internal const val OVERFLOW_FADE = 32f

/** The title: 56, or [small] the size of the small heading ([headingSize]: the benchmark's result slide on a low stage). */
@Composable
private fun titleStyle(start: Boolean, small: Boolean = false) = TextStyle(color = LocalDelosColors.current.text, fontFamily = Unbounded,
    fontWeight = FontWeight.SemiBold, fontSize = (if (small) headingSize(small = true, compact = LocalStage.current.compact) else 56f).tpx,
    letterSpacing = (-.01).em, textAlign = if (start) TextAlign.Start else TextAlign.Center)

@Composable
private fun noteStyle(start: Boolean) = TextStyle(color = LocalDelosColors.current.text2, fontFamily = Figtree, fontSize = 24.tpx,
    textAlign = if (start) TextAlign.Start else TextAlign.Center)

/** [DeviceDetailsPage]'s own subcomposition slots, besides one per measured [DeviceDetailsFit.Layout]. */
private enum class DetailsSlot { TITLE, SHOWN }

/**
 * The device page (owner, 2026-12-14, prototype F2): [title], [note], the table of [details] (it appears once read) and OK. The device
 * benchmark's second slide and Settings → About → Device details show it alike; [first] is the entrance index of the title; [fill]: the
 * heading, the table and OK spread over the whole height (the benchmark's device slide, as tall as its result slide).
 *
 * Its layout is the first of [DeviceDetailsFit.Layout] that fits the page's area (owner, 2026-12-15; prototype `p2-device.html`, A): F2
 * where it fits, else the heading beside the table, else the table in pages (D-pad ← → while OK keeps the focus; [onPages] tells whether
 * it pages, for the hint bar), else the pages with the note beside OK, else that with the small title. Each is composed as it would be
 * shown and measured.
 */
@Composable
internal fun DeviceDetailsPage(title: String, note: String, details: DeviceDetails?, onOk: () -> Unit, first: Int = 0, fill: Boolean = false,
                               onPages: (Boolean) -> Unit = {}) {
    val stage = LocalStage.current
    val res = textResources()
    val feedback = LocalFeedback.current
    val focus = remember { FocusRequester() }
    val rows = remember(details, res) { details?.rows(units(res)) }
    val shownRows = rows ?: PLACEHOLDER_ROWS
    var page by remember { mutableIntStateOf(0) }
    val onPage: (Int) -> Unit = { next ->
        if (next != page) {
            page = next
            feedback.play(Cue.TAB)
        }
    }
    DisposableEffect(Unit) { onDispose { onPages(false) } }
    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        // Stage px → layout px
        val k = stage.dpPerPx * density
        val areaWidth = constraints.maxWidth / k - 2f * Compact.SIDE - stage.safe.left - stage.safe.right
        val height = constraints.maxHeight / k
        val reach = FocusSpacing.PILL.reach(PILL_HEIGHT)
        val headWidth = maxOf(DeviceDetailsFit.HEAD_MIN,
            subcompose(DetailsSlot.TITLE) { BasicText(title, style = titleStyle(true)) }.single().measure(Constraints()).width / k)
        val parts = DetailsParts(title, note, shownRows, rows != null, headWidth, areaWidth, reach, first)
        val loose = Constraints(maxWidth = constraints.maxWidth)
        // Each layout as it would be shown (the pages with their gaps at the floors), not placed, so never seen or focused; only until one fits
        val needs = DeviceDetailsFit.Layout.entries.asSequence().map { layout ->
            val measured = subcompose(layout) {
                DetailsLayout(layout, parts, if (layout.pages) DeviceDetailsFit.FLOOR_HEAD else DeviceDetailsFit.HEAD,
                    if (layout.pages) DeviceDetailsFit.FLOOR_FOOT else DeviceDetailsFit.FOOT, null, 0, {}, onOk, null)
            }.single().measure(loose)
            DeviceDetailsFit.Need(layout, measured.width / k, measured.height / k)
        }
        val need = DeviceDetailsFit.choose(needs, areaWidth, height)
        val (head, foot) = if (need.layout.pages) DeviceDetailsFit.gaps(need.height, height) else DeviceDetailsFit.HEAD to DeviceDetailsFit.FOOT
        val paged = need.layout.pages && DeviceDetailsFit.pageCount(shownRows.size) > 1
        val fillHeight = if (fill) constraints.maxHeight.toDp() else null
        // When not even the last layout fits (a small stage, a large interface), the page scrolls in the area, the last resort (L12),
        // instead of running into the hint bar; never squeezed
        val overflows = DeviceDetailsFit.scrolls(need, height)
        val shown = subcompose(DetailsSlot.SHOWN) {
            if (overflows) {
                val scroll = rememberScrollState()
                // It opens at its end: OK, the page's only focus, whole with its room (the title above scrolls back in)
                LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
                // OK's focus ring keeps the focus air from the scroll's cut edges (L13)
                Box(Modifier.height(constraints.maxHeight.toDp()).fadeEdges(stage, scroll, OVERFLOW_FADE, OVERFLOW_FADE).verticalScroll(scroll)
                    .padding(vertical = (reach + FocusSpacing.AIR).px), contentAlignment = Alignment.TopCenter) {
                    DetailsLayout(need.layout, parts, head, foot, null, page, onPage, onOk, focus)
                }
            } else DetailsLayout(need.layout, parts, head, foot, fillHeight, page, onPage, onOk, focus)
            SideEffect { onPages(paged) }
        }.single().measure(loose)
        // Centred in the area
        layout(constraints.maxWidth, constraints.maxHeight) {
            shown.place(Alignment.Center.align(IntSize(shown.width, shown.height), IntSize(constraints.maxWidth, constraints.maxHeight), layoutDirection))
        }
    }
}

/**
 * What every layout of the device page shows: [rows] ([loaded] false: placeholders, kept unseen), the heading column's [headWidth]
 * ([DeviceDetailsFit.Layout.SIDE]), the content area's [areaWidth] and OK's focus [reach].
 */
private class DetailsParts(val title: String, val note: String, val rows: List<Pair<DeviceDetails.Row, String>>, val loaded: Boolean,
                           val headWidth: Float, val areaWidth: Float, val reach: Float, val first: Int)

/**
 * The device page as [layout] builds it, [head] between the heading and the table and [foot] above OK's row; [fillHeight]: at least that
 * high, its parts spread over it. [focus] null: composed only to be measured (no focus, no entrance, the pager standing still).
 */
@Composable
private fun DetailsLayout(layout: DeviceDetailsFit.Layout, parts: DetailsParts, head: Float, foot: Float, fillHeight: Dp?, page: Int, onPage: (Int) -> Unit,
                          onOk: () -> Unit, focus: FocusRequester?) {
    val stage = LocalStage.current
    val res = textResources()
    val measuring = focus == null
    val count = DeviceDetailsFit.pageCount(parts.rows.size)
    if (focus != null) InitialFocus(focus, key = layout)
    val enter: @Composable Modifier.(Int) -> Modifier = { if (measuring) this else staggerEntrance(parts.first + it, baseDelay = 0, step = ENTRANCE_STEP) }
    // The paged layouts keep a title wider than the area inside it (it wraps; cs at 120 / 130 %)
    val titleText: @Composable (Boolean) -> Unit = { start ->
        BasicText(parts.title, Modifier.enter(0).then(if (layout.pages) Modifier.widthIn(max = parts.areaWidth.px) else Modifier),
            style = titleStyle(start, small = layout == DeviceDetailsFit.Layout.PAGES_SMALL))
    }
    val noteText: @Composable (Modifier, Boolean) -> Unit = { modifier, start -> BasicText(parts.note, modifier.enter(1), style = noteStyle(start)) }
    // While the facts are read the table keeps its place, unseen; it enters once they are there
    val table: @Composable (Modifier) -> Unit = { modifier ->
        key(parts.loaded) {
            val shown = if (parts.loaded) modifier.enter(2) else modifier.graphicsLayer { alpha = 0f }
            if (layout.pages) DetailsPager(parts.rows, page, if (measuring) null else onPage, shown)
            else DetailsTable(parts.rows, if (layout == DeviceDetailsFit.Layout.SIDE_LOW) DetailsColumns.low(stage, parts.areaWidth, parts.headWidth) else DetailsColumns.of(stage), shown)
        }
    }
    val ok: @Composable (Modifier) -> Unit = { modifier ->
        PillButton(res.getString(R.string.device_details_ok), Symbols.CHECK, onOk, modifier
            .then(if (measuring) Modifier else Modifier.popEntrance(parts.first + 3, baseDelay = 0, step = ENTRANCE_STEP))
            .then(when {
                focus == null -> Modifier
                // The pages turn with D-pad ← → while OK keeps the focus
                layout.pages && count > 1 -> Modifier.focusRequester(focus).dpadPages(page, count, onPage)
                else -> Modifier.focusRequester(focus)
            }), primary = true)
    }
    val spread = if (fillHeight != null) Modifier.fillMaxWidth().heightIn(min = fillHeight) else Modifier
    val arrangement = if (fillHeight != null) Arrangement.SpaceBetween else Arrangement.Top
    when (layout) {
        DeviceDetailsFit.Layout.TODAY -> Column(spread, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = arrangement) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                titleText(false)
                noteText(Modifier.padding(top = DeviceDetailsFit.TITLE_NOTE.px), false)
            }
            table(Modifier.padding(top = head.px))
            ok(Modifier.padding(top = foot.px))
        }
        // The heading as a start-aligned column (the note wrapping in it, OK under it) left of the unchanged table, centred on each other
        DeviceDetailsFit.Layout.SIDE, DeviceDetailsFit.Layout.SIDE_LOW -> Row(spread, horizontalArrangement = Arrangement.spacedBy(DeviceDetailsFit.SIDE_GAP.px, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(parts.headWidth.px), horizontalAlignment = Alignment.Start) {
                titleText(true)
                noteText(Modifier.padding(top = DeviceDetailsFit.TITLE_NOTE.px), true)
                ok(Modifier.padding(top = foot.px))
            }
            table(Modifier)
        }
        DeviceDetailsFit.Layout.PAGES -> Column(spread, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = arrangement) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                titleText(false)
                // The note wraps inside the content area
                noteText(Modifier.padding(top = DeviceDetailsFit.TITLE_NOTE.px).widthIn(max = parts.areaWidth.px), false)
            }
            table(Modifier.padding(top = head.px))
            ok(Modifier.padding(top = foot.px))
        }
        // The note beside OK, the row as wide as the card (at least FOOT_MIN), inside the area with OK's reach; PAGES_SMALL with the small title
        DeviceDetailsFit.Layout.PAGES_FOOT, DeviceDetailsFit.Layout.PAGES_SMALL -> Column(spread, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = arrangement) {
            titleText(false)
            table(Modifier.padding(top = head.px))
            val card = 2f * CARD_PADDING_X + LABEL_COLUMN + valueColumn(stage)
            Row(Modifier.padding(top = foot.px).width(DeviceDetailsFit.footWidth(parts.areaWidth, card, parts.reach).px),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DeviceDetailsFit.FOOT_GAP.px)) {
                noteText(Modifier.weight(1f), true)
                ok(Modifier)
            }
        }
    }
}

/** Settings → About → Device details: the device page alone; OK and B go back to its row in Settings. */
@Composable
fun DeviceDetailsScreen() {
    val shell = LocalShell.current
    val res = textResources()
    val details = rememberDeviceDetails()
    // Centred in the content area (L1–L3), the OK button's focus ring counted
    Box(Modifier.fillMaxSize().contentAreaPadding(reach = FocusSpacing.PILL.reach(PILL_HEIGHT)), contentAlignment = Alignment.Center) {
        DeviceDetailsPage(res.getString(R.string.device_details_title), res.getString(R.string.device_details_note), details,
            onOk = { shell.back() }, onPages = { shell.deviceDetailsPages = it })
    }
}
