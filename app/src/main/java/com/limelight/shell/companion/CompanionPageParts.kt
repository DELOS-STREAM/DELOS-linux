package com.limelight.shell.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.limelight.R
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.OnlineGreen
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.hsl
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx

/*
 * What the pages of the shell share on top of CompanionLook.kt (docs/DUAL_SCREEN.md, "Companion pages"): texts that are cut at a sentence to the room they
 * get, the message box, the head of a device's page and chips.
 */

/** Measures text as [CompanionText] draws it, in the canvas's units. */
@Stable
internal class TextFit(private val measurer: TextMeasurer, private val density: Density, private val dpPerUnit: Float, private val minTextDp: Float) {
    private val pxPerUnit = dpPerUnit * density.density
    private val sized = HashMap<Int, TextMetrics>()

    /** The metrics of a text of [size], in the body face or ([display]) the display face. */
    fun at(size: Int, display: Boolean = false, weight: FontWeight = if (display) FontWeight.SemiBold else FontWeight.Normal): TextMetrics =
        sized.getOrPut((size * 1000 + weight.weight) * if (display) -1 else 1) {
            val style = TextStyle(
                fontFamily = if (display) Unbounded else Figtree, fontWeight = weight, fontSize = (maxOf(size * dpPerUnit, minTextDp) / density.fontScale).sp, fontFeatureSettings = "tnum",
            )
            object : TextMetrics {
                override fun lines(text: String, width: Float, kind: FitText): Int =
                    measurer.measure(AnnotatedString(text), style, constraints = Constraints(maxWidth = (width * pxPerUnit).toInt().coerceAtLeast(1))).lineCount

                override fun width(text: String, kind: FitText): Float =
                    measurer.measure(AnnotatedString(text), style, softWrap = false, constraints = Constraints()).size.width / pxPerUnit
            }
        }
}

@Composable
internal fun rememberTextFit(): TextFit {
    val stage = LocalStage.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    return remember(measurer, density, stage.dpPerPx, stage.minTextDp) { TextFit(measurer, density, stage.dpPerPx, stage.minTextDp) }
}

/** This length in the canvas's units. */
@Composable
internal fun Dp.units(): Float = value / LocalStage.current.dpPerPx

/** The canvas's width inside the page's margins, in its units. */
@Composable
internal fun pageWidth(): Float = LocalStage.current.stageWidth - 2 * CompanionCanvas.MARGIN

/** Prose cut to whole sentences in the room it gets ([ProseFit]), [full] else [short]; it takes only the lines it needs. */
@Composable
internal fun CompanionProse(
    full: String, short: String, modifier: Modifier = Modifier, sizes: List<Int> = listOf(MessageFit.TEXT), lineHeight: Float = 1.45f, maxLines: Int = Int.MAX_VALUE,
    color: Color = LocalDelosColors.current.text2,
) {
    val fit = rememberTextFit()
    val last = stringResource(R.string.companion_see_main)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = maxWidth.units()
        val height = if (constraints.hasBoundedHeight) maxHeight.units() else Float.MAX_VALUE
        val prose = remember(full, short, last, width, height, fit, maxLines) { ProseFit.fit(full, short, last, sizes, width, height, maxLines, lineHeight) { fit.at(it) } }
        if (prose.lines > 0) CompanionText(prose.text, prose.size, color = color, weight = FontWeight.Normal, maxLines = prose.lines, lineHeight = lineHeight)
    }
}

/** The name when it takes at most [maxLines] of [width] at [size] in the display face, else the [alias] (an authored short name). */
@Composable
internal fun fittedName(name: String, alias: String, size: Int, width: Float, maxLines: Int = 2): String {
    val fit = rememberTextFit()
    return remember(name, alias, size, width, maxLines, fit) { if (name.isNotBlank() && fit.at(size, display = true).lines(name, width) <= maxLines) name else alias }
}

/**
 * What a page has to say in the middle of a box that takes the page's height (`.mid`): the [icon], one short [title] ([shortTitle] when it takes more than two
 * lines) and one or two sentences of [text]. The icon gets smaller before a sentence goes ([MessageFit]). [extra]: [extraHeight] units high, under the text.
 */
@Composable
internal fun ColumnScope.MessageBox(
    title: String, text: String?, icon: String? = null, short: String = "", shortTitle: String = title, extraHeight: Float = 0f, extra: (@Composable () -> Unit)? = null,
) {
    val colors = LocalDelosColors.current
    val fit = rememberTextFit()
    val last = stringResource(R.string.companion_see_main)
    CompanionBox(Modifier.weight(1f).fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = MessageFit.PAD_X.px, vertical = MessageFit.PAD_Y.px)) {
            val width = maxWidth.units()
            val height = maxHeight.units()
            val named = fittedName(title, shortTitle, MessageFit.TITLE, width)
            val titleLines = remember(named, width, fit) { fit.at(MessageFit.TITLE, display = true).lines(named, width).coerceAtMost(2) }
            val textWidth = minOf(width, MessageFit.TEXT_WIDTH)
            val prose = remember(text, short, last, textWidth, height, titleLines, extraHeight, fit) {
                ProseFit.fit(text.orEmpty(), short, last, listOf(MessageFit.TEXT), textWidth, MessageFit.textRoom(height, titleLines, extraHeight), MessageFit.TEXT_LINES, MessageFit.TEXT_LINE) { fit.at(it) }
            }
            val iconSize = if (icon == null) 0f else MessageFit.icon(height, titleLines, prose.lines, extraHeight)
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(MessageFit.GAP.px, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                if (icon != null && iconSize > 0f) Symbol(icon, iconSize.tpx, colors.accentText, filled = true)
                CentredText(named, MessageFit.TITLE, 2, MessageFit.TITLE_LINE, colors.text, display = true)
                if (prose.lines > 0) CentredText(prose.text, prose.size, prose.lines, MessageFit.TEXT_LINE, colors.text2, Modifier.widthIn(max = MessageFit.TEXT_WIDTH.px))
                extra?.invoke()
            }
        }
    }
}

/** Centred text with lines of about the same length: never a single word left on the last one. */
@Composable
internal fun CentredText(text: String, size: Int, maxLines: Int, lineHeight: Float, color: Color, modifier: Modifier = Modifier, display: Boolean = false) {
    BasicText(
        text, modifier,
        style = TextStyle(
            color = color, fontFamily = if (display) Unbounded else Figtree, fontWeight = if (display) FontWeight.SemiBold else FontWeight.Normal, fontSize = size.tpx,
            lineHeight = lineHeight.em, textAlign = TextAlign.Center, lineBreak = LineBreak.Heading, fontFeatureSettings = "tnum",
        ),
        maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    )
}

/** The head of a page about a device or a profile (`.hdr`): the [round] picture, the name ([alias] when it does not fit two lines) and a line under it. */
@Composable
internal fun PageHead(name: String, alias: String, line: String, round: @Composable BoxScope.() -> Unit) {
    CompanionBox(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 44.px, vertical = 40.px), horizontalArrangement = Arrangement.spacedBy(36.px), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(ROUND.px), content = round)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.px)) {
                CompanionText(fittedName(name, alias, 62, pageWidth() - 2 * 44 - ROUND - 36), 62, maxLines = 2, lineHeight = 1.1f, display = true)
                CompanionText(line, 36, color = LocalDelosColors.current.text2, weight = FontWeight.Medium)
            }
        }
    }
}

/** The round picture of a [PageHead], units across. */
internal const val ROUND = 210

/** The [PageHead] of a PC or a console: its icon on a disc with the status dot; [online] null: the app does not know, no dot. */
@Composable
internal fun DeviceHead(icon: String, name: String, alias: String, line: String, online: Boolean?) {
    val fills = LocalCompanionFills.current
    PageHead(name, alias, line) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(fills.tile), contentAlignment = Alignment.Center) { Symbol(icon, 104.tpx, LocalDelosColors.current.text) }
        if (online != null) Box(Modifier.align(Alignment.BottomEnd).padding(end = 12.px, bottom = 12.px).size(44.px).clip(CircleShape).background(fills.box), contentAlignment = Alignment.Center) {
            Box(Modifier.size(28.px).clip(CircleShape).background(if (online) OnlineGreen else OfflineGrey))
        }
    }
}

private val OfflineGrey = hsl(222f, 12f, 45f)

/** The height of [rows] rows of chips of a message ([MessageChips]), in units. */
internal fun chipsHeight(rows: Int): Float = if (rows == 0) 0f else rows * CHIP_HEIGHT + (rows - 1) * CompanionCanvas.GAP

private const val CHIP_HEIGHT = 84f

/** The labels of a message's chips in rows ([ChipFit]) for a [MessageBox] as wide as the page. */
@Composable
internal fun messageChips(labels: List<String>, maxRows: Int, more: String): List<List<String>> {
    val fit = rememberTextFit()
    val width = pageWidth() - 2 * MessageFit.PAD_X
    return remember(labels, maxRows, more, width, fit) {
        ChipFit.rows(labels, width, maxRows, fit.at(CHIP_TEXT, weight = FontWeight.SemiBold), CHIP_PADDING, CompanionCanvas.GAP.toFloat()) { more.format(it) }
    }
}

private const val CHIP_TEXT = 36
private const val CHIP_PADDING = 36f

/** Rows of chips in the middle of a message (`.ch`). */
@Composable
internal fun MessageChips(rows: List<List<String>>) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
        rows.forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) { row.forEach { Chip(it, CHIP_TEXT, CHIP_PADDING, CHIP_HEIGHT, LocalCompanionFills.current.tile) } } }
    }
}

@Composable
internal fun Chip(label: String, size: Int, padding: Float, height: Float, fill: Color) {
    Box(Modifier.height(height.px).clip(CircleShape).background(fill).padding(horizontal = padding.px), contentAlignment = Alignment.Center) { CompanionText(label, size) }
}
