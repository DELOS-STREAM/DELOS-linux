package com.limelight.shell.companion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx
import kotlinx.coroutines.delay

/* The building blocks the pages of the Controls share (CompanionControlsSheets.kt). */

/**
 * Whether the panel has the prototype's height (the AYN Thor's 1080 and more). A lower one gets the pages' low design: a slider's name and value stand beside
 * it instead of over it, a choice's note is left out, and every control keeps its size.
 */
internal val tallPanel: Boolean
    @Composable get() = LocalStage.current.stageHeight >= 1060f

/** One choice or switch of a page; [note] shows where its tile is high enough. */
internal class Choice(val label: String, val icon: String?, val on: Boolean, val enabled: Boolean = true, val note: String? = null, val state: String? = null, val onClick: () -> Unit)

/** The least height of a tile whose icon stands over a label of two lines, and of one with a note of two lines under a short label. */
private const val STACKED = 212f
private const val WITH_NOTE = 255f

/** A tile in a page's box: the icon over the label where the cell is high enough ([stacked]: allowed), else beside it. */
@Composable
internal fun ChoiceTile(choice: Choice, modifier: Modifier = Modifier, stacked: Boolean = true) {
    BoxWithConstraints(modifier) {
        val height = maxHeight.value / LocalStage.current.dpPerPx
        val tall = stacked && height >= STACKED
        CompanionTileButton(
            choice.label, choice.icon, choice.onClick, Modifier.fillMaxSize(), state = choice.state, note = choice.note.takeIf { tall && height >= WITH_NOTE },
            on = choice.on, inBox = true, row = !tall, enabled = choice.enabled,
        )
    }
}

/** How many columns of row tiles ([ChoiceTile] with the icon beside the label) [width] holds, [max] at most, so that every label has its words whole on two lines. */
@Composable
internal fun rememberTileColumns(labels: List<String>, width: Float, max: Int): Int {
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 34.tpx)
    val unit = with(LocalDensity.current) { 1.px.toPx() }
    return remember(labels, width, max, unit) {
        GridPaging.columns(max) { columns ->
            val room = ((width - CompanionCanvas.GAP * (columns - 1)) / columns - ROW_TILE_CHROME) * unit
            labels.all { label ->
                // Text without spaces (Japanese, Chinese) breaks anywhere
                val words = if (label.any { it.code >= 0x2E80 }) emptyList() else label.split(' ')
                words.all { measurer.measure(it, style, softWrap = false).size.width <= room } &&
                    measurer.measure(label, style, constraints = Constraints(maxWidth = room.toInt().coerceAtLeast(1))).lineCount <= 2
            }
        }
    }
}

/** What a row tile takes of its width beside the label: its padding, the icon and the gap ([CompanionTileButton]), a little over. */
private const val ROW_TILE_CHROME = 2 * 24f + 62f + 22f

/** Choices beside each other, equally wide. */
@Composable
internal fun ChoiceRow(choices: List<Choice>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
        choices.forEach { ChoiceTile(it, Modifier.weight(1f).fillMaxHeight()) }
    }
}

/** [items] in rows of three at most that share them ([ControlTile.rows]), so that the cells fill the room without a hole. */
@Composable
internal fun <T> SharedRows(items: List<T>, modifier: Modifier = Modifier, cell: @Composable (T, Modifier) -> Unit) {
    var next = 0
    Column(modifier, verticalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
        ControlTile.rows(items.size).forEach { count ->
            val first = next
            next += count
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
                repeat(count) { cell(items[first + it], Modifier.weight(1f).fillMaxHeight()) }
            }
        }
    }
}

/** A choice that is only a word or a number (a preset, a glide), centred; two lines when it is long. */
@Composable
internal fun OptionTile(label: String, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, size: Int = 34, detail: String? = null) {
    val colors = LocalDelosColors.current
    val fills = LocalCompanionFills.current
    Column(
        modifier.companionPress(enabled, onClick = onClick).graphicsLayer { alpha = if (enabled) 1f else .4f }.clip(RoundedCornerShape(44.px))
            .background(if (on) fills.on else fills.tile).padding(horizontal = 14.px),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CompanionText(label, size, maxLines = if (detail == null) 2 else 1, align = TextAlign.Center, lineHeight = 1.12f)
        if (detail != null) CompanionText(detail, 28, color = if (on) fills.onText else colors.text2, maxLines = 1, align = TextAlign.Center)
    }
}

/** The options of one setting in a row. */
@Composable
internal fun <T> OptionRow(options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, size: Int = 34) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
        options.forEach { OptionTile(label(it), it == selected, { onPick(it) }, Modifier.weight(1f).fillMaxHeight(), enabled, size) }
    }
}

/** The value under the finger while a slider is held, so that a large number can follow it; null while nobody holds it. */
@Stable
internal class HeldValue {
    var value by mutableStateOf<Int?>(null)
}

/**
 * A slider of a page. The value follows the finger here; [set] gets it when the finger lifts and, with [live], on the way too (for what the player judges by
 * eye). [commit] runs the last one, so that the page reads the menu again. [beside]: the name and value stand left of it.
 */
@Composable
internal fun PageSlider(
    label: String?, value: Int, min: Int, max: Int, step: Int, text: (Int) -> String, commit: (() -> Unit) -> Unit, set: (Int) -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, live: Boolean = false, held: HeldValue = remember { HeldValue() }, beside: Boolean = !tallPanel,
) {
    val shown = held.value ?: value
    val change: (Int) -> Unit = { held.value = it; if (live) set(it) }
    val done: (Int) -> Unit = { commit { set(it) }; held.value = null }
    if (label == null || !beside) CompanionSlider(shown, min, max, step, change, modifier, label, label?.let { text(shown) }, enabled, done)
    else ControlLine(label, modifier, text(shown), enabled) { CompanionSlider(shown, min, max, step, change, Modifier.weight(1f), enabled = enabled, onCommit = done) }
}

/** The height of a control with its name beside it. */
internal const val LINE_HEIGHT = 132

/** A control with its name, and its [value], at its left. */
@Composable
internal fun ControlLine(label: String, modifier: Modifier = Modifier, value: String? = null, enabled: Boolean = true, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().height(LINE_HEIGHT.px), horizontalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(300.px).graphicsLayer { alpha = if (enabled) 1f else .4f }) {
            CompanionText(label, 28, maxLines = if (value == null) 3 else 2, lineHeight = 1.12f)
            if (value != null) CompanionText(value, 42, color = LocalDelosColors.current.accent2Text)
        }
        content()
    }
}

/** The large number of a page (`.hero`); [value] is read here only, so a drag recomposes nothing else. */
@Composable
internal fun Hero(icon: String?, value: () -> Int, unit: String, modifier: Modifier = Modifier, small: Boolean = false) {
    val colors = LocalDelosColors.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy((if (small) 18 else 34).px, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Symbol(icon, (if (small) 110 else 150).tpx, colors.accentText)
        CompanionText("${value()}", if (small) 110 else 170, weight = FontWeight.SemiBold, lineHeight = 1f, display = true)
        CompanionText(unit, if (small) 40 else 52, color = colors.text2)
    }
}

/** A sentence of a page in a box of its own: what a function does, or why it cannot be used. */
@Composable
internal fun PageNote(text: String, modifier: Modifier = Modifier) {
    CompanionBox(modifier.fillMaxWidth(), corner = 44, fill = LocalCompanionFills.current.tile) {
        CompanionText(text, 32, Modifier.align(Alignment.CenterStart).padding(horizontal = 34.px, vertical = 24.px), color = LocalDelosColors.current.text2, weight = FontWeight.Normal, maxLines = 4, lineHeight = 1.32f)
    }
}

/** The short word a page answers a tap with, over everything; the next one replaces it. */
@Stable
internal class CompanionToaster {
    class Toast(val text: String)

    var toast by mutableStateOf<Toast?>(null)

    fun show(text: String) { toast = Toast(text) }
}

/** Shows what [toaster] has to say (`.toast`): a light pill that drops in at the top and fades; a longer text stays longer. */
@Composable
internal fun BoxScope.CompanionToast(toaster: CompanionToaster) {
    val toast = toaster.toast ?: return
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val shown = remember(toast) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(toast) {
        if (!reduced) shown.animateTo(1f, tween(300, easing = CompanionEase))
        delay(1300L + 35L * (toast.text.length - 24).coerceAtLeast(0))
        if (!reduced) shown.animateTo(0f, tween(200, easing = CompanionEase))
        if (toaster.toast === toast) toaster.toast = null
    }
    val rise = 40.px
    Box(
        Modifier.align(Alignment.TopCenter).padding(top = 8.px, start = 44.px, end = 44.px).graphicsLayer { alpha = shown.value; translationY = (shown.value - 1f) * rise.toPx() }
            .clip(RoundedCornerShape(54.px)).background(colors.text).padding(horizontal = 42.px, vertical = 22.px),
    ) { CompanionText(toast.text, 34, color = colors.bg, maxLines = 3, align = TextAlign.Center) }
}
