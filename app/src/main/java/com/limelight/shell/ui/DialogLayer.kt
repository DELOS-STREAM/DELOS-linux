package com.limelight.shell.ui

import com.limelight.shell.platform.stringResource
import com.limelight.R
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import com.limelight.shell.keyboard.LocalTextEntry
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
import kotlin.math.roundToInt
import com.limelight.shell.DialogSpec
import dev.chrisbanes.haze.HazeState

/**
 * A dialog (`.dialog`) in the middle of the screen: title, note, its fields and Save / Cancel. The
 * focus stays inside while it is open and starts on the first field. Taller than the content area (a short stage, a large interface),
 * the title, note and fields scroll with faded edges while the buttons stay whole under them ([DialogLayout]).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun DialogLayer(spec: DialogSpec?, haze: HazeState, onDismiss: () -> Unit) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val density = LocalDensity.current.density
    val reduced = LocalReducedMotion.current
    var shown by remember { mutableStateOf(spec) }
    if (spec != null) shown = spec
    val open by rememberUpdatedState(spec != null)
    val entry = LocalTextEntry.current
    val focusManager = LocalFocusManager.current
    // While the keyboard is up the card ends a gap above it (DELOS for Apple DialogLayer.swift, inventory G-04): its buttons stay whole
    // and the title, note and fields scroll in what is left; the keyboard's height in stage pixels, 0 without it
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) / (stage.dpPerPx * density)
    val area = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
    val typing = keyboard > area.bottom
    // Centred in the content area, clear of the status bar and the hint bar (docs/DESIGN_SYSTEM.md L1–L2); at its top while typing
    Box(Modifier.fillMaxSize().contentAreaPadding(), contentAlignment = if (typing) Alignment.TopCenter else Alignment.Center) {
        AnimatedVisibility(
            spec != null,
            enter = dialogEnter(reduced),
            exit = dialogExit(reduced),
        ) {
            val d = shown ?: return@AnimatedVisibility
            val values = remember(d) { d.fields.map { TextFieldState(it.initial) } }
            val first = remember { FocusRequester() }
            // The last field (in the scrolling body) and the buttons (in the footer) breathe apart across the two parts
            val lastField = remember { FocusBreath() }
            val buttons = remember { FocusBreath() }
            InitialFocus(first, d)
            val k = stage.dpPerPx * density
            val shape = RoundedCornerShape(40.px)
            val confirm = {
                if (d.onConfirm(values.map { it.text.toString() })) onDismiss()
            }
            val scroll = rememberScrollState()
            val margin = (DialogLayout.FADE + DialogLayout.RING_ROOM) * k
            val bringIntoView = rememberMarginBringIntoView(scroll, before = margin, after = margin, stagePx = k)
            val scrolls = scroll.maxValue in 1 until Int.MAX_VALUE
            val fields = d.fields.isNotEmpty()
            Box(
                Modifier
                    .width((if (stage.compact) minOf(760f, stage.stageWidth - 2f * Compact.MARGIN) else 760f).px)
                    .then(if (typing) Modifier.heightIn(max = DialogLayout.typingHeight(stage.stageHeight, area.top, keyboard).px) else Modifier)
                    // The dialog (card, shadow, blur) glides up while its field is being edited; the scrim and everything else stay put
                    .moveAboveIme()
                    // While the DELOS keyboard has its field, the dialog steps aside with its own exit (it stays composed: its focus and values)
                    .graphicsLayer {
                        val aside = entry?.cover?.value ?: 0f
                        if (aside > 0f) {
                            alpha = 1f - aside
                            if (!reduced) {
                                val s = Motion.lerp(1f, Motion.DIALOG_FROM_SCALE, aside)
                                scaleX = s
                                scaleY = s
                                translationY = size.height / 25f * aside
                            }
                        }
                    }
                    .focusProperties { onExit = { if (open) cancelFocusChange() } }
                    .focusGroup()
                    .rowNavScope()
                    .glassHalo(shape, haze)
                    .clip(shape)
                    .glass(GlassRole.PANEL, colors.surface3, shape, haze)
                    .border(1.px, colors.line, shape)
                    .padding((if (stage.compact) 36 else 52).px),
            ) {
                Layout(content = {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
                        Column(
                            Modifier
                                .then(if (scrolls) Modifier.fadeEdges(stage, scroll, DialogLayout.FADE, DialogLayout.FADE) else Modifier)
                                .smoothWheelScrolling(scroll)
                                .verticalScroll(scroll)
                                // The last field's focus ring inside the scroll, which cuts there
                                .padding(bottom = (if (fields) DialogLayout.RING_ROOM else 0f).px),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(DIALOG_GAP.px),
                        ) {
                            BasicText(d.title, modifier = Modifier.staggerEntrance(0, Motion.MENU_DELAY), style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 38.tpx, textAlign = TextAlign.Center))
                            BasicText(d.note, modifier = Modifier.staggerEntrance(1, Motion.MENU_DELAY), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 26.tpx, lineHeight = 1.4.em, textAlign = TextAlign.Center))
                            // The fields breathe apart around the focused one (docs/DESIGN_SYSTEM.md, "Breathing row")
                            if (fields) FocusColumn(DIALOG_FIELDS.gap) {
                                d.fields.forEachIndexed { i, field ->
                                    TextFieldPill(
                                        values[i], field.icon,
                                        modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier).staggerEntrance(i + 2, Motion.MENU_DELAY),
                                        placeholder = field.placeholder, keyboardType = field.keyboard, password = field.password, maxLength = field.maxLength,
                                        breath = if (i == d.fields.lastIndex) lastField else null,
                                        label = if (d.fields.size > 1) "${d.title} · ${field.placeholder}" else d.title,
                                        // Done on the last field confirms, like the button; on an earlier one it goes on to the next
                                        onDone = { if (i == d.fields.lastIndex) confirm() else RowNav.moveFocus(focusManager, down = true) },
                                    )
                                }
                            }
                        }
                    }
                    // The buttons and the alternative under them breathe apart too
                    FocusColumn(DIALOG_ALTERNATIVE.gap, Modifier.padding(top = DialogLayout.footerTop(fields).px)) {
                        FocusRow(
                            FocusSpacing.PILL, gap = if (stage.compact) Compact.BUTTON_GAP else 24f, Modifier.staggerEntrance(d.fields.size + 2, Motion.MENU_DELAY),
                            breath = buttons,
                        ) {
                            // A dialog without fields (a question) starts on its button
                            PillButton(d.confirm, Symbols.CHECK, confirm, if (fields) Modifier else Modifier.focusRequester(first), primary = true)
                            PillButton(stringResource(R.string.common_cancel), null, onDismiss, clickCue = Cue.BACK)
                        }
                        // While typing on a compact stage the alternative steps out: the room above the keyboard is the field's (DELOS for
                        // Apple, the SteamGridDB key field was cut to a sliver); it is back when typing ends
                        if (!(typing && stage.compact)) d.alternative?.let { alt ->
                            PillButton(alt.label, alt.icon, { onDismiss(); alt.open() }, Modifier.staggerEntrance(d.fields.size + 3, Motion.MENU_DELAY), compact = true)
                        }
                    }
                }) { (body, footer), constraints ->
                    // The buttons first, whole; the title, note and fields get the rest and scroll in it
                    val loose = constraints.copy(minHeight = 0)
                    val f = footer.measure(loose)
                    val b = body.measure(loose.copy(maxHeight = DialogLayout.bodyRoom(constraints.maxHeight.toFloat(), f.height.toFloat()).toInt()))
                    val width = constraints.maxWidth
                    layout(width, b.height + f.height) {
                        b.place((width - b.width) / 2, 0)
                        // The last field and the buttons breathe apart (read in placement: a frame of it measures nothing); the footer moves
                        // down into the card's padding, the card keeps its size
                        val open = if (fields) DIALOG_BUTTONS.opening(lastField.progress, buttons.progress) else 0f
                        f.place((width - f.width) / 2, b.height + (open * k).roundToInt())
                    }
                }
            }
        }
    }
}

/** The gap between a dialog's title, its note and what follows. */
private const val DIALOG_GAP = 22f

/**
 * A dialog card's content (stage pixels): the title, note and fields (the body) over the buttons (the footer). Where the card is
 * taller than the content area allows, the footer keeps its height and the body scrolls in the rest ([bodyRoom]), its edges fading
 * over [FADE] while there is more beyond them.
 */
internal object DialogLayout {
    const val FADE = 24f

    /** The room under the last field inside the scrolling body for its focus ring ([FIELD_LOOK]), taken from the gap to the buttons. */
    val RING_ROOM = FIELD_LOOK.reach(FIELD_HEIGHT)

    /** The body's most height when the card's content may be [room] tall and its footer is [footer] tall (any one unit). */
    fun bodyRoom(room: Float, footer: Float): Float = (room - footer).coerceAtLeast(0f)

    /** The breathing gap between the card and the keyboard's top while typing (DELOS for Apple `DialogLayout.keyboardGap`). */
    const val KEYBOARD_GAP = 24f

    /**
     * The card's most height while typing, stage pixels: from the content area's top [areaTop] of a stage [stageHeight] high down to
     * [KEYBOARD_GAP] above a keyboard [keyboard] high; never negative.
     */
    fun typingHeight(stageHeight: Float, areaTop: Float, keyboard: Float): Float =
        (stageHeight - keyboard - KEYBOARD_GAP - areaTop).coerceAtLeast(0f)

    /**
     * The footer's distance under the body at rest: [DIALOG_BUTTONS] under the last field (less the [RING_ROOM] the body keeps under it),
     * [DIALOG_GAP] and 8 under a question's note.
     */
    fun footerTop(fields: Boolean): Float = if (fields) DIALOG_BUTTONS.rest - RING_ROOM else DIALOG_GAP + 8f
}

/**
 * A dialog's breathing gaps at rest (docs/DESIGN_SYSTEM.md, "Breathing row"; their values before the focus air): between its text fields
 * ([TextFieldPill]), from the last one to the buttons, and from the buttons to the alternative under them (a toolbar-size pill).
 */
internal val DIALOG_FIELDS = BreathingPair(FIELD_LOOK, FIELD_HEIGHT, FIELD_LOOK, FIELD_HEIGHT, 30f)
internal val DIALOG_BUTTONS = BreathingPair(FIELD_LOOK, FIELD_HEIGHT, FocusSpacing.PILL, PILL_HEIGHT, 32f)
internal val DIALOG_ALTERNATIVE = BreathingPair(FocusSpacing.PILL, PILL_HEIGHT, FocusSpacing.PILL, PILL_HEIGHT_COMPACT, 30f)
