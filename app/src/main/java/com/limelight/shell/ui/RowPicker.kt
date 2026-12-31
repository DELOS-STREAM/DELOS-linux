package com.limelight.shell.ui

import com.limelight.shell.platform.shellKeyEvent
import com.limelight.shell.platform.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import com.limelight.shell.paintPopoverGlass
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import dev.chrisbanes.haze.HazeState
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.focusable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.limelight.shell.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import com.limelight.shell.platform.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.input.setTextAndSelectAll
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.limelight.R
import com.limelight.shell.drawBoxShadow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import com.limelight.shell.ui.PickerLayout as P

/**
 * What a settings row opens on a tap (touch, issue #92): the list of a choice's options ([Options]) or a slider's popup ([Value]). Both are drawn by
 * [RowPickerLayer] at the row, in the look of the iPad's `ChoicePicker`.
 */
@Immutable
sealed interface RowPopup {
    val title: String

    /**
     * [options] (their labels) with the current one [selected] (-1: none); a pick calls [onPick] with its index. [actions] follow them (a
     * custom game setting's reset), then what the other places hold ([more]).
     */
    data class Options(
        override val title: String, val options: List<String>, val selected: Int, val onPick: (Int) -> Unit, val actions: List<RowAction> = emptyList(), val more: RowMore? = null,
    ) : RowPopup {
        /** The list's items: the options, the actions and the places with their heading. */
        val count get() = options.size + actions.size + (more?.count ?: 0)
    }

    /**
     * A list whose entries change while it is open. [entries]: they, in their order now; the focused one stays under the thumb when the order changes. [most]:
     * how many there may be, for the card's height. [selected]: the id of the current one. [whileOpen] runs as long as the list is on the screen.
     */
    class Live(override val title: String, val most: Int, val selected: String, val entries: @Composable () -> List<LiveEntry>, val onPick: (String) -> Unit, val whileOpen: suspend () -> Unit) : RowPopup

    /** The popup of [slider]: its value is changed through [RowValue.Slider.onChange]. */
    data class Value(override val title: String, val slider: RowValue.Slider) : RowPopup
}

/** An entry of [RowPopup.Live]: its [label], what goes with it ([detail], quieter) and a measured value. [enabled] false: it is only shown. */
@Immutable
data class LiveEntry(val id: String, val label: String, val detail: String? = null, val reading: Reading? = null, val enabled: Boolean = true)

/** A [popup] and the bounds of the row it belongs to (root pixels; null: no row to point at). */
@Immutable
data class RowPopupRequest(val popup: RowPopup, val anchor: Rect?)

/** Opens a row's popup at the focused row; null where no shell can show one (the row then steps on a tap, as A does). */
val LocalRowPicker = staticCompositionLocalOf<((RowPopup) -> Unit)?> { null }

/** Something a row offers besides its values. */
@Immutable
class RowAction(val icon: String, val label: String, val run: () -> Unit)

/** What a row's popup adds to its values: under [title] the other [places] with what they hold, [all] of them at once first. */
@Immutable
class RowMore(val title: String, val all: RowAction?, val places: List<RowPlace>) {
    internal val count get() = 1 + (if (all != null) 1 else 0) + places.size
}

/** Another place of a row's value: [run] gives it the value, [detail] is what it holds now. Without [run] it has the value ([done]) or cannot take it. */
@Immutable
class RowPlace(val label: String, val detail: String?, val done: Boolean, val run: (() -> Unit)?)

/**
 * The popup [value] opens on a touch tap or Options, or null for a row that has none (an action, a choice without its options). [actions] and [more]
 * end a choice's list.
 */
internal fun rowPopupFor(title: String, value: RowValue, actions: List<RowAction> = emptyList(), more: RowMore? = null): RowPopup? = when {
    value is RowValue.Choice && value.onPick != null && !value.options.isNullOrEmpty() -> RowPopup.Options(title, value.options, value.selected, value.onPick, actions, more)
    value is RowValue.Slider -> RowPopup.Value(title, value)
    else -> null
}

/** The popup is closed by a tap beside the card; the slider popup commits a typed number first. */
private class CloseHook {
    var before: () -> Unit = {}
}

/**
 * The popup of a settings row over the screen: the stream menu's popover card, grown out of the tapped row ([PickerLayout]: vertically centred on the
 * row, its caret pointing into the row's value). Like the stream menu there is no dimming; a tap beside the card closes it.
 * [request] null: it shrinks back into the row. With a controller: up and down, A picks, B closes (the focus is trapped inside); the slider popup takes left and right.
 */
@Composable
fun RowPickerLayer(request: RowPopupRequest?, haze: HazeState?, onClose: () -> Unit) {
    // The last request stays while the card shrinks back
    var shown by remember { mutableStateOf(request) }
    if (request != null) shown = request
    // The anchor is the row's bounds in the window's root; the layer may start elsewhere (the shape simulator's box): relative to the layer
    var layerAt by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { layerAt = it.positionInRoot() }) {
        val r = shown ?: return@Box
        key(r) { PickerSheet(r, layerAt, haze, active = request != null, onClose) }
    }
}

@Composable
private fun PickerSheet(request: RowPopupRequest, layerAt: Offset, haze: HazeState?, active: Boolean, onClose: () -> Unit) {
    val k = stageUnit()
    val stage = LocalStage.current
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val popup = request.popup
    val anchor = request.anchor?.let { Rect((it.left - layerAt.x) / k, (it.top - layerAt.y) / k, (it.right - layerAt.x) / k, (it.bottom - layerAt.y) / k) }
    // In the content area: clear of the status bar and the hint bar by the rule's gap
    val area = ContextMenuLayout.area(stage.stageHeight, stage.safe.top, stage.safe.bottom)
    val top = area.top
    val bottom = area.bottom
    val side = P.SIDE_MARGIN + stage.frame.left
    val place = when (popup) {
        is RowPopup.Options -> P.options(anchor, popup.count, popup.selected, stage.stageWidth, stage.stageHeight, top, bottom, side, if (popup.more != null) P.LIVE_WIDTH else P.OPTIONS_WIDTH)
        is RowPopup.Live -> P.options(anchor, popup.most, 0, stage.stageWidth, stage.stageHeight, top, bottom, side, P.LIVE_WIDTH)
        is RowPopup.Value -> P.value(anchor, stage.stageWidth, stage.stageHeight, top, bottom, side)
    }
    val hook = remember { CloseHook() }
    val feedback = LocalFeedback.current
    val sheen = colors.accent2
    // The card box holds the body and, on one side, the caret
    val caretLeft = place.hasCaret && !place.caretRight
    val caretRight = place.hasCaret && place.caretRight
    val d = if (place.hasCaret) P.CARET_HEIGHT else 0f
    val boxW = place.width + d
    // It grows from the caret's tip
    val origin = TransformOrigin(if (caretLeft) 0f else if (caretRight) 1f else .5f, if (place.hasCaret) place.caretY / place.height else .5f)
    Box(Modifier.fillMaxSize()) {
        // A tap beside the card closes it (nothing is dimmed: the stream menu's popover has no scrim either)
        if (active) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { hook.before(); feedback.play(Cue.MENU_CLOSE); onClose() } })
        AnimatedVisibility(
            active,
            Modifier
                .offset { IntOffset(((place.x - if (caretLeft) d else 0f) * k).roundToInt(), (place.y * k).roundToInt()) }
                // The keyboard of the number field lifts the whole card (nothing else of the screen moves)
                .moveAboveIme(),
            enter = popEnter(origin, reduced), exit = popExit(origin, reduced),
        ) {
            Box(
                Modifier
                    .size(boxW.px, place.height.px)
                    // A tap on the card itself must not reach the layer behind
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                PickerGlass(place, d, haze, sheen)
                Box(Modifier.padding(start = (if (caretLeft) d else 0f).px, end = (if (caretRight) d else 0f).px).fillMaxSize()) {
                    when (popup) {
                        is RowPopup.Options -> OptionsCard(popup, place.list, active, onClose)
                        is RowPopup.Live -> LiveCard(popup, place.list, active, onClose)
                        is RowPopup.Value -> ValueCard(popup, active, hook, onClose)
                    }
                }
            }
        }
    }
}

/**
 * The popover's card behind the content, like the stream menu's popover (glass, outline and caret as one path, [cardCaretPath]) and its shadow. With a
 * [haze] (the shell: the screen behind is its source; the stream menu: its glass sources, [com.limelight.shell.LocalStreamGlass]) the glass is the
 * context menu's: what lies under it blurred under the card's navy tint, plus the sheen; without one (the stream menu without live glass) it is the
 * stream popover's translucent fill.
 */
@Composable
private fun BoxScope.PickerGlass(place: PickerPlacement, caret: Float, haze: HazeState?, sheen: Color) {
    val k = stageUnit()
    val colors = LocalDelosColors.current
    val left = if (place.hasCaret && !place.caretRight) caret else 0f
    val shape = remember(place, caret, k) {
        object : CaretShape {
            override fun body(size: Size) = CaretBody(left * k, left * k + size.width - caret * k, P.CORNER * k)

            override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
                Outline.Generic(
                    cardCaretPath(
                        if (!place.hasCaret) CaretSide.None else if (place.caretRight) CaretSide.Right else CaretSide.Left,
                        left * k, 0f, size.width - caret * k, size.height, P.CORNER * k, if (place.hasCaret) place.caretY * k else 0f, k,
                    ),
                )
        }
    }
    // Large glass casts no shadow (G1); the stream popover's fill without live glass keeps its own
    if (haze == null) Box(
        Modifier.matchParentSize().drawBehind {
            drawBoxShadow(Rect(left * k, 0f, size.width - (if (place.hasCaret && place.caretRight) caret * k else 0f), size.height), P.CORNER * k, 40f * k, 90f * k, -20f * k, Color.Black.copy(alpha = .62f))
        },
    )
    // Large glass (G1): one glass in the card's outline with its caret (CaretCardGlass); without live glass the stream popover's fill
    if (haze != null && !TvLook.on) CaretCardGlass({ shape }, colors.menuCardTint.copy(alpha = .80f), haze)
    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer { this.shape = shape; clip = true }
            // A TV has no blur: the card's dense tint (as the context menu's)
            .then(if (haze != null && TvLook.on) Modifier.background(colors.menuCardTint.copy(alpha = .94f)) else Modifier)
            .drawBehind {
                if (haze == null) paintPopoverGlass(1f, colors, k)
                else drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = .13f), .52f to Color.Transparent, 1f to Color.Transparent))
            },
    )
}

@Composable
private fun CardTitle(text: String) {
    val colors = LocalDelosColors.current
    Box(Modifier.fillMaxWidth().height(P.TITLE.px).padding(horizontal = 36.px), contentAlignment = Alignment.TopStart) {
        BasicText(text, maxLines = 1, style = TextStyle(color = colors.text3, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 21.tpx))
    }
}

/**
 * The scrolling list of a card: its entries fade and dissolve at an edge while more follow behind it (the glass under them stays as it is), and the focused
 * one comes into view clear of the fade, ring and all.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PickerList(height: Float, scroll: ScrollState, entries: @Composable ColumnScope.() -> Unit) {
    val k = stageUnit()
    val clear = (P.LIST_FADE + P.OPTION_RING.width) * k
    val intoView = rememberMarginBringIntoView(scroll, before = clear, after = clear, stagePx = k, toEnds = true)
    CompositionLocalProvider(LocalBringIntoViewSpec provides intoView) {
        Column(Modifier.fillMaxWidth().height(height.px).fadeEdges(LocalStage.current, scroll, P.LIST_FADE, P.LIST_FADE).smoothWheelScrolling(scroll).verticalScroll(scroll).padding(horizontal = P.LIST_SIDE.px, vertical = P.LIST_ROOM.px),
            verticalArrangement = Arrangement.spacedBy(P.OPTIONS.gap.px), content = entries)
    }
}

/** The options of a choice, the current one checked and focused; a long list scrolls. A tap picks, which also closes the card. */
@Composable
private fun OptionsCard(popup: RowPopup.Options, list: Float, active: Boolean, onClose: () -> Unit) {
    val k = stageUnit()
    val scroll = rememberScrollState()
    val first = remember { FocusRequester() }
    InitialFocus(first)
    // The current option is in view from the first frame (a long list is scrolled to it)
    LaunchedEffect(Unit) {
        withFrameNanos { }
        scroll.scrollTo((popup.selected.coerceAtLeast(0) * (P.OPTION + P.OPTIONS.gap) * k).roundToInt())
    }
    Column(Modifier.fillMaxSize().focusTrap(active).padding(vertical = P.PAD.px), verticalArrangement = Arrangement.spacedBy(P.GAP.px)) {
        CardTitle(popup.title)
        PickerList(list, scroll) {
            popup.options.forEachIndexed { i, label ->
                OptionRow(label, current = i == popup.selected, requester = if (i == popup.selected.coerceAtLeast(0)) first else null) {
                    popup.onPick(i)
                    onClose()
                }
            }
            popup.actions.forEachIndexed { i, action ->
                OptionRow(action.label, current = false, requester = if (i == 0 && popup.options.isEmpty()) first else null, icon = action.icon) {
                    onClose()
                    action.run()
                }
            }
            popup.more?.let { more ->
                Box(Modifier.fillMaxWidth().height(P.OPTION.px).padding(start = 24.px, end = 22.px, bottom = 8.px), contentAlignment = Alignment.BottomStart) {
                    MarqueeText(more.title, active = true, style = TextStyle(color = LocalDelosColors.current.text3, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 21.tpx))
                }
                more.all?.let { all -> OptionRow(all.label, current = false, requester = null, icon = all.icon) { onClose(); all.run() } }
                more.places.forEach { place ->
                    // Those that take nothing stay reachable: a long list scrolls only with the focus
                    OptionRow(place.label, current = place.done, requester = null, live = LiveEntry(place.label, place.label, place.detail), dimmed = place.run == null && !place.done) {
                        place.run?.let { onClose(); it() }
                    }
                }
            }
        }
    }
}

/**
 * How a row of a [LiveCard] takes its new place, [from] px off it. The [steady] ones glide there. One that is out of their order would cross them: it fades
 * out where it stands before anything moves, and comes in at its new place once the others have all but arrived.
 */
internal class RowMove(val from: Float, val steady: Boolean) {
    /** [ms] since the change; [lead]: when the glide begins. */
    fun offset(ms: Float, lead: Int): Float =
        if (steady) from * (1f - Motion.TitleEase.transform(((ms - lead) / GLIDE_MS).coerceIn(0f, 1f))) else if (ms < lead) from else 0f

    fun alpha(ms: Float, lead: Int): Float = when {
        steady -> 1f
        ms < lead -> 1f - Motion.Ease.transform((ms / lead).coerceIn(0f, 1f))
        else -> Motion.Ease.transform(((ms - lead - CLEAR_MS) / (GLIDE_MS - CLEAR_MS)).coerceIn(0f, 1f))
    }

    companion object {
        const val GLIDE_MS = 560
        /** From here on in the glide the rows are less than the gap between two of them from their places. */
        const val CLEAR_MS = 400
        fun lead(moves: Collection<RowMove>) = if (moves.all { it.steady }) 0 else Motion.INFO_OUT
    }
}

/**
 * The rows whose order among themselves is right already: the longest rising run of [was] (each new place's old one) that has the row at the new place
 * [focused] in it, so that none glides across the one that stands still; negative: any.
 */
internal fun steadyRows(was: List<Int>, focused: Int = -1): Set<Int> {
    if (focused >= 0) return steadyRows(was.filterIndexed { i, old -> i == focused || (old < was[focused]) == (i < focused) })
    val best = IntArray(was.size) { 1 }
    val before = IntArray(was.size) { -1 }
    var end = 0
    for (i in was.indices) {
        for (j in 0 until i) if (was[j] < was[i] && best[j] >= best[i]) { best[i] = best[j] + 1; before[i] = j }
        if (best[i] > best[end]) end = i
    }
    return generateSequence(end.takeIf { was.isNotEmpty() }) { before[it].takeIf { b -> b >= 0 } }.mapTo(HashSet()) { was[it] }
}

/**
 * The entries of a list that changes while it is open, in the options' look. Another order comes once, and the focused row stays where it is on the
 * screen: the list scrolls by as much. The rows glide there; in the light look and with reduced motion what moves fades out and in.
 */
@Composable
private fun LiveCard(popup: RowPopup.Live, list: Float, active: Boolean, onClose: () -> Unit) {
    val k = stageUnit()
    val pitch = (P.OPTION + P.OPTIONS.gap) * k
    val calm = LocalReducedMotion.current || TvLook.on
    val scroll = rememberScrollState()
    val first = remember { FocusRequester() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (active) LaunchedEffect(popup, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { popup.whileOpen() } }
    val entries = popup.entries()
    val begins = remember { popup.selected.takeIf { id -> entries.any { it.id == id && it.enabled } } ?: entries.firstOrNull { it.enabled }?.id }
    InitialFocus(first)
    LaunchedEffect(Unit) {
        withFrameNanos { }
        scroll.scrollTo((entries.indexOfFirst { it.id == begins }.coerceAtLeast(0) * pitch).roundToInt())
    }
    var focused by remember { mutableStateOf(begins) }
    val wanted = entries.map { it.id }
    var order by remember { mutableStateOf(wanted) }
    val same = order.size == wanted.size && order.toSet() == wanted.toSet()
    val shown = if (same) order else wanted
    val drawn = remember { arrayOf(shown) }
    var moves by remember { mutableStateOf(emptyMap<String, RowMove>()) }
    /** Of the glide, in ms; or how much is seen, of the fade out and in again. */
    val progress = remember { mutableFloatStateOf(1f) }
    val lead = remember(moves) { RowMove.lead(moves.values) }
    fun scrolled(to: List<String>): Float = (scroll.value + (to.indexOf(focused) - drawn[0].indexOf(focused)) * pitch).coerceIn(0f, scroll.maxValue.toFloat())
    SideEffect {
        val was = drawn[0]
        if (was == shown) return@SideEffect
        val y = scroll.value
        val to = if (focused in was && focused in shown) scrolled(shown) else y.toFloat()
        drawn[0] = shown
        scroll.dispatchRawDelta(to - y)
        if (!same || calm) return@SideEffect
        val places = shown.map(was::indexOf)
        val steady = steadyRows(places, shown.indexOf(focused))
        moves = shown.withIndex().associate { (i, id) -> id to RowMove((places[i] - i) * pitch + to - y, places[i] in steady) }
        progress.floatValue = 0f
    }
    LaunchedEffect(wanted) {
        if (wanted == order) return@LaunchedEffect
        val glides = same
        try {
            if (glides && calm) {
                val by = scrolled(wanted) - scroll.value
                moves = wanted.filter { abs((wanted.indexOf(it) - order.indexOf(it)) * pitch - by) > .5f }.associateWith { RowMove(0f, false) }
                animate(1f, 0f, animationSpec = tween(Motion.INFO_OUT, easing = Motion.Ease)) { value, _ -> progress.floatValue = value }
            }
            order = wanted
            withFrameNanos { }
            if (glides && calm) animate(0f, 1f, animationSpec = tween(Motion.FADE, easing = Motion.Ease)) { value, _ -> progress.floatValue = value }
            else if (glides) (RowMove.lead(moves.values) + RowMove.GLIDE_MS).let { all -> animate(0f, all.toFloat(), animationSpec = tween(all, easing = LinearEasing)) { value, _ -> progress.floatValue = value } }
        } finally {
            order = wanted
            moves = emptyMap()
            progress.floatValue = 1f
        }
    }
    val byId = entries.associateBy { it.id }
    Column(Modifier.fillMaxSize().focusTrap(active).padding(vertical = P.PAD.px), verticalArrangement = Arrangement.spacedBy(P.GAP.px)) {
        CardTitle(popup.title)
        PickerList(list, scroll) {
            for (id in shown) key(id) {
                val entry = byId.getValue(id)
                Box(Modifier.graphicsLayer {
                    val move = moves[id] ?: return@graphicsLayer
                    val now = progress.floatValue
                    if (calm) alpha = now
                    else {
                        translationY = move.offset(now, lead)
                        alpha = move.alpha(now, lead)
                    }
                }) {
                    OptionRow(entry.label, current = id == popup.selected, requester = if (id == begins) first else null, live = entry, onFocused = { focused = id }) {
                        popup.onPick(id)
                        onClose()
                    }
                }
            }
        }
    }
}

/** An entry that is only shown. */
private const val OFF = .45f

/** An option (`.menu-item` of the prototype): the focused one on a tint of the main color with a 3 px ring, the current one with a check. */
@Composable
private fun OptionRow(label: String, current: Boolean, requester: FocusRequester?, icon: String? = null, live: LiveEntry? = null, dimmed: Boolean = false, onFocused: () -> Unit = {}, onClick: () -> Unit) {
    val colors = LocalDelosColors.current
    var focused by remember { mutableStateOf(false) }
    val fill = animateColorAsState(if (focused) colors.accent.copy(alpha = .17f) else Color.Transparent, tween(Motion.ROW_FOCUS, easing = Motion.Ease), label = "optionFill")
    Row(
        Modifier
            .fillMaxWidth()
            .height(P.OPTION.px)
            // One that is turned off under the thumb keeps the focus until it is moved on, or the list would be left without any
            .then(if (live?.enabled == false) Modifier.alpha(OFF).focusProperties { canFocus = focused } else if (dimmed) Modifier.alpha(OFF) else Modifier)
            .focusEffects(
                onClick = { if (live?.enabled != false) onClick() }, corner = 28f, focusScale = P.OPTION_LOOK.scale, ring = P.OPTION_RING, glow = null, clickCue = Cue.SELECT,
                onFocusChange = { focused = it; if (it) onFocused() }, focusRequester = requester,
            )
            .clip(RoundedCornerShape(28.px))
            .drawBehind { drawRect(fill.value) }
            .padding(start = 24.px, end = 22.px),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.px),
    ) {
        if (icon != null) Symbol(icon, 30.tpx, if (focused) colors.accentText else colors.text2)
        MarqueeText(
            label, active = focused, modifier = Modifier.weight(1f),
                style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 25.tpx),
        )
        if (live?.detail != null) BasicText(live.detail, maxLines = 1, softWrap = false, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 23.tpx))
        if (live?.reading != null) ReadingView(live.reading, TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 24.tpx))
        // In a list with numbers the check keeps its room, so they stand under each other
        if (live != null) Box(Modifier.width(30.px)) { if (current) Symbol(Symbols.CHECK, 30.tpx, if (focused) colors.accentText else colors.text2) }
        else if (current) Symbol(Symbols.CHECK, 30.tpx, if (focused) colors.accentText else colors.text2)
    }
}

/** Only digits and one decimal separator may be typed or pasted into the number field. */
private val NumberInput = InputTransformation {
    if (!SliderEdit.typable(asCharSequence())) revertAllChanges()
}

/**
 * The popup of a slider: its name, the value as a number to tap and type (the on-screen keyboard; clamped to the slider's range and validated), and a
 * row with a ◀ and a ▶ button (a hold repeats, faster the longer it is held) on each side of the slider itself. Every change applies at once, a drag
 * when the finger lifts. With a controller: left and right step it, A closes it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ValueCard(popup: RowPopup.Value, active: Boolean, hook: CloseHook, onClose: () -> Unit) {
    val colors = LocalDelosColors.current
    val feedback = LocalFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val locale = LocalConfiguration.current.locales[0]
    val slider = popup.slider
    var value by remember { mutableIntStateOf(slider.value) }
    var dragging by remember { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }
    val text = rememberTextFieldState()
    val field = remember { FocusRequester() }
    val card = remember { FocusRequester() }
    InitialFocus(card)

    fun change(next: Int) {
        if (next == value) return
        value = next
        slider.onChange(next)
    }
    fun leaveEditing() {
        editing = false
        invalid = false
        keyboard?.hide()
        // The field had the focus: the controller goes on from the card
        runCatching { card.requestFocus() }
    }
    // The buttons, the track and the typed number all end the typing and set the value
    fun fromControls(next: Int) {
        if (editing) leaveEditing()
        change(next)
    }
    fun commit(): Boolean {
        val parsed = SliderEdit.parse(slider, text.text.toString())
        if (parsed == null) {
            invalid = true
            feedback.play(Cue.ERROR)
            return false
        }
        feedback.play(Cue.SELECT)
        change(parsed)
        leaveEditing()
        return true
    }
    SliderHold(active && !editing)
    // A tap beside the card applies a number that is typed and valid, and drops one that is not
    SideEffect { hook.before = { if (editing) SliderEdit.parse(slider, text.text.toString())?.let(::change) } }
    // B leaves the number field first, and closes the popup the second time
    BackHandler(enabled = editing && active) {
        feedback.play(Cue.BACK)
        leaveEditing()
    }
    LaunchedEffect(editing) {
        if (!editing) return@LaunchedEffect
        text.setTextAndSelectAll(SliderEdit.numberText(slider, value, locale))
        withFrameNanos { }
        runCatching { field.requestFocus() }
        keyboard?.show()
    }

    Column(
        Modifier
            .fillMaxSize()
            .focusTrap(active)
            .focusRequester(card)
            .focusable()
            .onPreviewKeyEvent { event ->
                val dir = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> 0
                }
                if (editing) return@onPreviewKeyEvent false
                when {
                    dir != 0 -> {
                        if (event.type == KeyEventType.KeyDown) {
                            val next = SliderEdit.step(slider, value, dir * sliderAcceleration(slider, event.shellKeyEvent.repeatCount))
                            if (next != value) {
                                change(next)
                                feedback.play(Cue.STEP)
                            }
                        }
                        true
                    }
                    event.key == Key.ButtonA || event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.DirectionCenter -> {
                        if (event.type == KeyEventType.KeyUp) onClose()
                        true
                    }
                    else -> false
                }
            }
            .padding(vertical = P.PAD.px),
        verticalArrangement = Arrangement.spacedBy(P.VALUE_GAP.px),
    ) {
        CardTitle(popup.title)
        // The number: a tap turns it into a field
        val shape = CircleShape
        val line by animateColorAsState(if (invalid) colors.menuDanger else if (editing) colors.accent else colors.line, tween(Motion.FADE, easing = Motion.Ease), label = "valueLine")
        val numberStyle = TextStyle(color = if (invalid) colors.menuDanger else colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 52.tpx, fontFeatureSettings = "tnum")
        val enterValue = stringResource(R.string.row_slider_enter_value)
        Box(
            Modifier
                .padding(horizontal = P.VALUE_SIDE.px)
                .fillMaxWidth()
                .height(P.VALUE_FIELD.px)
                .then(if (!editing) Modifier.pointerTap(999f, cue = Cue.OPEN) { editing = true } else Modifier)
                .clip(shape)
                .background(colors.surface2)
                .border((if (editing) 2 else 1).px, line, shape)
                .semantics { role = Role.Button; contentDescription = enterValue; onClick { editing = true; true } },
            contentAlignment = Alignment.Center,
        ) {
            if (editing) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.px)) {
                    BasicTextField(
                        state = text,
                        modifier = Modifier.width(320.px).focusRequester(field).keepFieldAboveIme(true),
                        inputTransformation = NumberInput,
                        textStyle = numberStyle.copy(textAlign = TextAlign.End),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (slider.divisor > 1) KeyboardType.Decimal else KeyboardType.Number,
                            imeAction = ImeAction.Done, autoCorrectEnabled = false, showKeyboardOnFocus = true,
                        ),
                        onKeyboardAction = { commit() },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        cursorBrush = SolidColor(colors.accent),
                    )
                    BasicText(slider.unit.trim(), maxLines = 1, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 32.tpx))
                }
            } else {
                val shown = dragging ?: value
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.px)) {
                    if (shown == slider.min && slider.minText != null) {
                        BasicText(slider.minText, maxLines = 1, style = numberStyle)
                    } else {
                        BasicText(SliderEdit.numberText(slider, shown, locale), maxLines = 1, style = numberStyle)
                        BasicText(slider.unit.trim(), maxLines = 1, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 32.tpx))
                    }
                }
                Symbol(Symbols.EDIT, 36.tpx, colors.text3, Modifier.align(Alignment.CenterEnd).padding(end = 32.px))
            }
        }
        Row(Modifier.padding(horizontal = P.VALUE_SIDE.px).fillMaxWidth().height(P.VALUE_CONTROLS.px), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.px)) {
            StepButton(-1, Symbols.CHEVRON_LEFT, stringResource(R.string.row_slider_decrease), enabled = value > slider.min, slider, { value }, feedback, ::fromControls)
            PopupTrack(slider, dragging ?: value, Modifier.weight(1f), onDrag = { dragging = it }, onCommit = ::fromControls)
            StepButton(1, Symbols.CHEVRON_RIGHT, stringResource(R.string.row_slider_increase), enabled = value < slider.max, slider, { value }, feedback, ::fromControls)
        }
    }
}

/** A round ◀ or ▶ button: the press steps once at once, a hold repeats after [HoldRepeat.FIRST_DELAY_MS] every [HoldRepeat.INTERVAL_MS] with growing steps. */
@Composable
private fun StepButton(
    direction: Int, icon: String, description: String, enabled: Boolean, slider: RowValue.Slider, current: () -> Int, feedback: Feedback, onValue: (Int) -> Unit,
) {
    val colors = LocalDelosColors.current
    var pressed by remember { mutableStateOf(false) }
    val fill by animateColorAsState(Color.White.copy(alpha = if (pressed) .22f else .10f), tween(Motion.PRESS, easing = Motion.Ease), label = "stepFill")
    // The shared hover and press looks; the step itself runs at the press (a hold repeats), so it is not deferred
    val pulse = rememberPressPulse()
    fun step(steps: Int) {
        if (!enabled) return
        val before = current()
        val next = SliderEdit.step(slider, before, steps)
        if (next != before) {
            onValue(next)
            feedback.play(Cue.STEP)
        }
    }
    Box(
        Modifier
            .size(P.VALUE_BUTTON.px)
            .hoverLook(999f, pulse)
            .pressLook(pulse)
            .alpha(if (enabled) 1f else .35f)
            .clip(CircleShape)
            .background(fill)
            .semantics { role = Role.Button; contentDescription = description; onClick { if (!enabled) false else { step(direction); true } } }
            .pointerInput(slider, direction) {
                detectTapGestures(onPress = {
                    pressed = true
                    coroutineScope {
                        val repeater = launch {
                            step(direction)
                            delay(HoldRepeat.FIRST_DELAY_MS)
                            var repeat = 1
                            while (true) {
                                step(direction * HoldRepeat.steps(slider, repeat))
                                repeat++
                                delay(HoldRepeat.INTERVAL_MS)
                            }
                        }
                        tryAwaitRelease()
                        repeater.cancel()
                    }
                    pressed = false
                })
            },
        contentAlignment = Alignment.Center,
    ) { Symbol(icon, 56.tpx, colors.text) }
}

/** The slider itself, [P.VALUE_CONTROLS] (96) px tall to be hit with a finger: a tap or a drag sets the value on the slider's grid when the finger lifts. */
@Composable
private fun PopupTrack(slider: RowValue.Slider, shown: Int, modifier: Modifier, onDrag: (Int?) -> Unit, onCommit: (Int) -> Unit) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val k = stageUnit()
    val fraction by animateFloatAsState(
        SliderEdit.fraction(slider, shown),
        tween(if (reduced) 0 else Motion.SLIDER_FILL, easing = EaseOut), label = "popupSlider",
    )
    val reportDrag by androidx.compose.runtime.rememberUpdatedState(onDrag)
    val commitValue by androidx.compose.runtime.rememberUpdatedState(onCommit)
    Box(
        modifier
            .height(P.VALUE_CONTROLS.px)
            .pointerInput(slider) {
                awaitEachGesture {
                    // The knob's radius keeps the ends of the track reachable: the value maps to the track between the knob's extreme positions
                    fun at(x: Float): Int {
                        val inset = KNOB * k
                        val span = (size.width - 2 * inset).coerceAtLeast(1f)
                        return SliderEdit.valueAt(slider, (x - inset) / span)
                    }
                    val down = awaitFirstDown()
                    down.consume()
                    var last = at(down.position.x)
                    reportDrag(last)
                    drag(down.id) { change -> change.consume(); last = at(change.position.x); reportDrag(last) }
                    reportDrag(null)
                    commitValue(last)
                }
            }
            .drawBehind {
                val inset = KNOB * k
                val span = size.width - 2 * inset
                val trackHeight = 14f * k
                val top = (size.height - trackHeight) / 2f
                drawRoundRect(colors.surface3, Offset(inset, top), Size(span, trackHeight), androidx.compose.ui.geometry.CornerRadius(trackHeight / 2f))
                if (fraction > 0f) drawRoundRect(
                    Brush.horizontalGradient(listOf(colors.fill, colors.progress), startX = inset, endX = inset + span),
                    Offset(inset, top), Size(span * fraction, trackHeight), androidx.compose.ui.geometry.CornerRadius(trackHeight / 2f),
                )
                val center = Offset(inset + span * fraction, size.height / 2f)
                drawCircle(colors.accent3.copy(alpha = .40f), radius = (KNOB + 6f) * k, center = center)
                drawCircle(Color.Black.copy(alpha = .30f), radius = KNOB * k, center = center + Offset(0f, 3f * k))
                drawCircle(colors.text, radius = KNOB * k, center = center)
            },
    )
}

/** The slider popup's knob radius, stage pixels (a finger needs more than the row's 14). */
private const val KNOB = 30f
