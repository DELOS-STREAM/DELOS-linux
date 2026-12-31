package com.limelight.shell.ui

import com.limelight.shell.platform.shellKeyEvent
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.stringResource
import androidx.annotation.StringRes
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import com.limelight.shell.side.PlatformSide
import com.limelight.R
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.unit.IntSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.em
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusRequester
import com.limelight.shell.ContextMenu
import com.limelight.shell.settings.SettingImpact
import kotlin.math.roundToInt

/** The value side of a settings row. */
@Immutable
sealed interface RowValue {
    data class Toggle(val on: Boolean, val onChange: (Boolean) -> Unit) : RowValue

    /**
     * Left/right (or A) cycles through the options. With [options] (their labels, [selected] the current one) and [onPick],
     * a tap on the focused row opens them as a list to pick from instead (touch, issue #92).
     */
    data class Choice(
        val label: String, val onStep: (Int) -> Unit, val swatch: Color? = null,
        val options: List<String>? = null, val selected: Int = -1, val onPick: ((Int) -> Unit)? = null,
    ) : RowValue

    data class Slider(val value: Int, val min: Int, val max: Int, val step: Int, val unit: String, val divisor: Int = 1,
        /** What the value reads at [min] instead of the number and unit (a slider whose lowest value means off). */
        val minText: String? = null,
        /** Coloured ranges of the track, in order (each up to its [SliderZone.until]), with a milestone between two; the value reads in its range's colour. */
        val zones: List<SliderZone> = emptyList(),
        val onChange: (Int) -> Unit) : RowValue

    /** [reading]: a number that may still be measured, after the text. */
    data class Text(val text: String, val reading: Reading? = null, val onClick: () -> Unit) : RowValue

    /** Opens something (a screen, a dialog). */
    data class Action(val onClick: () -> Unit) : RowValue

    /** Read-only text; with [progress] (0..1) a bar beside it shows work still running, such as preparing the diagnostic log. */
    data class Info(val text: String, val progress: Float? = null) : RowValue
}

/** A range of a slider up to [until] (inclusive), shown in [color]. */
data class SliderZone(val until: Int, val color: Color)

/**
 * How many steps one key repeat moves a slider: one at first, then more the longer the key is held,
 * up to a fortieth of the slider's range (so the bitrate's 1000 steps cross in about a second of
 * holding, while a slider of a few steps never jumps).
 */
internal fun sliderAcceleration(slider: RowValue.Slider, repeatCount: Int): Int {
    val steps = (slider.max - slider.min) / slider.step
    val wanted = when {
        repeatCount < 8 -> 1
        repeatCount < 20 -> 5
        repeatCount < 35 -> 10
        else -> 50
    }
    return wanted.coerceAtMost(maxOf(1, steps / 40))
}

/** What a touch tap on a [SettingRow] does (issue #92); keys and the gamepad keep the A button's activation. */
internal enum class RowTouch {
    /** Only focus the row, so its help shows before anything changes. */
    FOCUS_ONLY,
    /** The same as A: toggle, open, or step a choice without a list. */
    ACTIVATE,
    /** Open the choice's options as a list to pick from. */
    PICK,
    /** Open the slider's popup: buttons to step it, the slider, and the value to type. */
    ADJUST,
    /** Nothing more (an info row has no action; where no popup can open, a slider's value is set on its track). */
    NONE,
    /** The row is disabled: the error sound. */
    ERROR,
}

/**
 * Touch: the first tap on a row focuses it and shows its help; a tap on the focused row changes it. Rows that only open
 * something (a screen, a dialog) open on the first tap. [canPopup]: a popup can be shown here (the shell provides one, and the row has
 * something to show in it: a choice with its options, a slider).
 */
internal fun rowTouch(value: RowValue, wasFocused: Boolean, enabled: Boolean, canPopup: Boolean): RowTouch = when {
    value is RowValue.Info -> RowTouch.NONE
    value is RowValue.Action || value is RowValue.Text -> if (enabled) RowTouch.ACTIVATE else RowTouch.ERROR
    !wasFocused -> RowTouch.FOCUS_ONLY
    !enabled -> RowTouch.ERROR
    value is RowValue.Slider -> if (canPopup) RowTouch.ADJUST else RowTouch.NONE
    value is RowValue.Choice && canPopup -> RowTouch.PICK
    else -> RowTouch.ACTIVATE
}

/**
 * A narrow list: its value rows stack (the name's line, the value in a full-width selector pill under it, the impact chips under the pill)
 * while any of them does not fit its name and its value on one line ([RowValueFit], [RowStack]); otherwise every value stays beside its
 * name, as in a wide list. A switch and an action's chevron always stay at the right. The settings family provides it while its help panel
 * stands beside a compact list (`screens/SettingsFit.kt`, variant BESIDE).
 */
val LocalRowValueUnder = staticCompositionLocalOf { false }

/** The stacking of the [SettingRowList] the row is in ([RowStack]); none outside a list (a row then decides alone). */
val LocalRowStack = staticCompositionLocalOf<RowStack?> { null }

/**
 * A settings row (`.row`): icon, label with an optional description, and the value. Used by the side
 * menu and the settings screen. Choice and slider rows are adjusted with left/right instead of moving
 * the focus, like in the prototype. [impact] (cost-bearing settings only) adds three small GPU / latency / network chips
 * after the name, without changing the row's height.
 */
@Composable
fun SettingRow(
    icon: String,
    label: String,
    value: RowValue,
    modifier: Modifier = Modifier,
    description: String? = null,
    descriptionColor: Color? = null,
    enabled: Boolean = true,
    compact: Boolean = false,
    contextMenu: ContextMenu? = null,
    override: RowOverride? = null,
    onFocused: (() -> Unit)? = null,
    impact: SettingImpact? = null,
    /** A beta feature: a small badge under the name. */
    beta: Boolean = false,
    /** A second line under the name, in the description's style: what a product name stands for ("DELOS Tide" → "Frame Generation"). */
    subtitle: String? = null,
    /**
     * A checked state of this device (the GPU benchmark's verdict for DELOS Pearl and DELOS Tide): its [ToneDot] before the value,
     * pulsing while it is being checked; null draws none. It keeps its colour on a greyed-out row.
     */
    status: StatusTone? = null,
    /**
     * A custom game setting's reset: its choice popup ends with "Reset to profile value"; a custom slider's Options opens [contextMenu] instead of
     * its popup (the menu has both).
     */
    popupReset: (() -> Unit)? = null,
    /** A risky setting: the custom row's tint and ring in [StatusColors.danger], stronger (owner, 2026-12-14). */
    danger: Boolean = false,
    /** What a game has of its own behind this row (a subpage's entry): the CUSTOM badge with this after it. */
    custom: String? = null,
    /** Whose value it is (a subpage's entry: whose values it holds): a badge behind the name. */
    scopes: List<ValueScope> = emptyList(),
    /** What the row's popup adds to its values, asked when it opens; with it a switch has a popup too, and holding the row opens it. */
    more: (() -> RowMore?)? = null,
) {
    val colors = LocalDelosColors.current
    val feedback = LocalFeedback.current
    // Inside a RowGlideHost the entire focus plate (tint, ring and glow) belongs to the host, never to a row.
    // Outside a list host, an isolated row keeps its own quick ring, glow and immediate frosted glass.
    val glide = LocalRowGlide.current
    val reduced = LocalReducedMotion.current
    val calm = glide != null && !reduced
    var focused by remember { mutableStateOf(false) }
    SliderHold(focused && enabled && value is RowValue.Slider)
    val requester = remember { FocusRequester() }
    // One press for the row and its list's plate: they squeeze as one
    val press = rememberPressPulse()
    val picker = LocalRowPicker.current
    val choice = rememberChoiceMotion()
    val adjust: ((Int) -> Unit)? = when (value) {
        is RowValue.Choice -> { dir ->
            choice.step(dir)
            value.onStep(dir)
        }
        // Steps left or right ([dir] may be several while a key is held), landing on the slider's grid
        // (a stored value between steps snaps to it)
        is RowValue.Slider -> { dir ->
            val next = SliderEdit.step(value, value.value, dir)
            if (next != value.value) {
                value.onChange(next)
                feedback.play(Cue.STEP)
            }
        }
        else -> null
    }
    val activate: () -> Unit = when (value) {
        is RowValue.Toggle -> ({ value.onChange(!value.on); feedback.play(Cue.TOGGLE) })
        is RowValue.Choice -> ({ adjust?.invoke(1) })
        is RowValue.Slider -> ({ adjust?.invoke(1) })
        is RowValue.Action -> value.onClick
        is RowValue.Text -> value.onClick
        is RowValue.Info -> ({})
    }
    val res = textResources()
    val resetAction = popupReset?.let { RowAction(Symbols.RESET, stringResource(R.string.settings_game_reset_menu), it) }
    // The popup of the row: a tap on a slider ([touch]) opens its value at once, its Options what it offers besides
    fun popup(touch: Boolean): RowPopup? {
        val more = if (touch && value is RowValue.Slider) null else more?.invoke()
        val actions = listOfNotNull(resetAction)
        return when {
            value is RowValue.Toggle && more != null -> RowPopup.Options(label, listOf(res.getString(R.string.common_on), res.getString(R.string.common_off)), if (value.on) 0 else 1,
                { value.onChange(it == 0) }, actions, more)
            value is RowValue.Slider && more != null -> RowPopup.Options(label, emptyList(), -1, {},
                listOf(RowAction(Symbols.TUNE, res.getString(R.string.shell_hint_adjust)) { picker?.invoke(RowPopup.Value(label, value)) }) + actions, more)
            else -> rowPopupFor(label, value, actions, more)
        }
    }
    // Touch (issue #92): a first tap focuses and shows the help; the focused row's tap changes it, or opens its options list / its slider popup
    val touchTap: (Boolean) -> Boolean = { wasFocused ->
        val popup = popup(touch = true)
        when (rowTouch(value, wasFocused, enabled, picker != null && popup != null)) {
            RowTouch.ACTIVATE -> true
            RowTouch.PICK, RowTouch.ADJUST -> {
                feedback.play(Cue.MENU_OPEN)
                popup?.let { picker?.invoke(it) }
                false
            }
            RowTouch.ERROR -> { feedback.play(Cue.ERROR); false }
            RowTouch.FOCUS_ONLY, RowTouch.NONE -> false
        }
    }
    // Options (the right menu button): the popup a tap opens, so a controller sees every value at once
    val options: (() -> Unit)? = if (picker == null || !enabled || (value is RowValue.Slider && popupReset != null)) null
        else if (more == null && rowPopupFor(label, value) == null) null else ({ popup(touch = false)?.let { feedback.play(Cue.MENU_OPEN); picker(it) } })
    // A tap on a part of the value that changes it directly (a choice's arrows, the switch): focus the row too, for its help
    val partTap: (() -> Unit) -> Unit = { change ->
        requester.requestFocus()
        if (enabled) { if (value is RowValue.Choice) feedback.play(Cue.MOVE); change() } else feedback.play(Cue.ERROR)
    }
    val controllerAdjust: ((Int, Int) -> Unit)? = if (adjust == null || !enabled) null else { direction, repeatCount ->
        if (value is RowValue.Choice) feedback.play(Cue.MOVE)
        adjust(direction * if (value is RowValue.Slider) sliderAcceleration(value, repeatCount) else 1)
    }
    // A finger on the slider's track is the slider's, however long it rests there before it drags
    val sliding = remember { booleanArrayOf(false) }
    val shape = RoundedCornerShape(ROW_CORNER.px)
    // A TV's hosted row has nothing that reaches its corners but the tint below, drawn in its shape: no clip to mask its texts (docs/gui/PERFORMANCE.md)
    val clipped = glide == null || !TvLook.on
    // The whole control enters once: content, local glass and its local or hosted focus plate.
    Box(
        modifier
            .fillMaxWidth()
            .staggerEntrance()
            .onPreviewKeyEvent { event ->
                val dir = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> 0
                }
                if (dir == 0 || adjust == null || !enabled) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown) {
                    if (value is RowValue.Choice) feedback.play(Cue.MOVE)
                    adjust(dir * if (value is RowValue.Slider) sliderAcceleration(value, event.shellKeyEvent.repeatCount) else 1)
                }
                true
            }
            .then(if (more == null || options == null) Modifier else Modifier.onHold({ !sliding[0] }) {
                requester.requestFocus()
                options()
            })
            .rowGlideTarget(focused, press, if (danger) StatusColors.danger else null)
            .focusEffects(
                onClick = { if (enabled) activate() else feedback.play(Cue.ERROR) },
                corner = ROW_CORNER,
                focusScale = ROW_FOCUS_SCALE,
                ring = if (glide != null) null else ROW_RING,
                glow = if (glide != null) null else FocusGlow(offsetY = 20f, blur = 50f, spread = -24f),
                clickCue = if (!enabled) null else when (value) {
                    is RowValue.Info, is RowValue.Toggle, is RowValue.Slider -> null
                    is RowValue.Action -> Cue.OPEN
                    else -> Cue.SELECT
                },
                contextMenu = contextMenu,
                adjustable = adjust != null && enabled,
                controllerAdjust = controllerAdjust,
                focusMillis = if (glide != null) Motion.ROW_FOCUS else Motion.FOCUS,
                onFocusChange = { if (it) onFocused?.invoke() },
                onLookChange = { focused = it },
                focusRequester = requester,
                pressPulse = press,
                onTouchTap = touchTap,
                onOptions = options,
            )
            .then(if (clipped) Modifier.clip(shape) else Modifier),
    ) {
        // Hosted rows never create a glass layer; an isolated row's glass enters with its content.
        if (glide == null && focused) {
            Box(
                Modifier.matchParentSize()
                    .glass(GlassRole.PANEL, colors.surface2, shape)
            )
        }
        // A game setting that differs from the profile: a violet tint with a faint ring; a risky setting: the same in red-orange,
        // stronger (under the content, over the glide plate)
        if (override != null || danger) {
            val k = stageUnit()
            val tint = if (danger) StatusColors.danger else colors.accent3
            val fill = if (danger) .16f else .20f
            val rest = if (danger) .06f else .05f
            Box(
                Modifier.matchParentSize().drawBehind {
                    drawRoundRect(Brush.horizontalGradient(0f to tint.copy(alpha = fill), .7f to tint.copy(alpha = rest), 1f to tint.copy(alpha = rest)),
                        cornerRadius = if (clipped) CornerRadius.Zero else CornerRadius(ROW_CORNER * k))
                    val line = (if (danger) 1.5f else 1f) * k
                    drawRoundRect(
                        tint.copy(alpha = if (danger) .45f else .28f), topLeft = Offset(line / 2f, line / 2f), size = androidx.compose.ui.geometry.Size(size.width - line, size.height - line),
                        cornerRadius = CornerRadius(ROW_CORNER * k), style = Stroke(line),
                    )
                }
            )
        }
        // A row that cannot be changed: faded AND without colour (owner, 2026-12-13), except its status dot, which says why
        val greyed = if (enabled) Modifier else Modifier.alpha(.45f).desaturated()
        // In a narrow list the row may stack (LocalRowValueUnder, RowValueFit): the name, the value in a selector pill under it, the chips under
        // the pill; a switch and an action's chevron stay at the right
        val narrow = LocalRowValueUnder.current && value !is RowValue.Toggle && value !is RowValue.Action
        val nameStyle = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 28.tpx)
        val pill = override != null && !override.touch
        val measurer = if (narrow || pill) rememberTextMeasurer() else null
        // The list stacks as a whole (RowStack): this row reports whether it has to, and leaves the list with its report
        val stack = if (narrow) LocalRowStack.current else null
        val stackToken = remember { Any() }
        if (stack != null) DisposableEffect(stack) { onDispose { stack.leave(stackToken) } }
        // The chips come and go with another setting (PyroWave's chroma, Sharpen only's supersampling): like an inset group's row (M1), their
        // line opens and closes on the geometry spring while they fade in after it starts and out before it ends, the row's least height
        // with them; they keep their last levels while they leave. Reduced motion: the line snaps, the chips fade
        val lastImpact = remember { arrayOf(impact) }
        if (impact != null) lastImpact[0] = impact
        val chipsRoom by animateFloatAsState(if (impact != null) 1f else 0f,
            if (reduced) snap() else spring(Motion.GEO_DAMPING, Motion.GEO_STIFFNESS, .001f), label = "impactRoom")
        // Cost-bearing rows: the chips on their own line, on the name's left edge (above the title on one line, under the pill stacked)
        val chips: @Composable () -> Unit = {
            val line: FiniteAnimationSpec<IntSize> = if (reduced) snap() else spring(Motion.GEO_DAMPING, Motion.GEO_STIFFNESS, IntSize.VisibilityThreshold)
            AnimatedVisibility(
                visible = impact != null,
                enter = expandVertically(line, Alignment.Bottom) + fadeIn(tween(Motion.INSET_ROW_IN, if (reduced) 0 else Motion.INSET_ROW_DELAY, EaseOut)),
                exit = fadeOut(tween(Motion.INSET_ROW_OUT, easing = Motion.In)) + shrinkVertically(line, Alignment.Bottom),
            ) {
                (impact ?: lastImpact[0])?.let { ImpactChips(it, focused, Modifier.padding(bottom = 2.px)) }
            }
        }
        // BETA and the scope's badge stand behind the name; they go a line lower only where the name leaves no room
        val badges: @Composable () -> Unit = {
            if (beta) BetaBadge()
            scopes.forEach { ScopeBadge(it) }
        }
        val badged = beta || scopes.isNotEmpty()
        // A switch's or a chevron's row never stacks: its long name wraps beside it on up to two lines (RowValueFit.NAME_LINES), the rest keep
        // one line that scrolls while focused
        val nameText: @Composable () -> Unit = if (value is RowValue.Toggle || value is RowValue.Action) {
            { BasicText(label, style = nameStyle, maxLines = RowValueFit.NAME_LINES, overflow = TextOverflow.Ellipsis) }
        } else {
            { MarqueeText(label, active = focused, style = nameStyle) }
        }
        val nameLine: @Composable () -> Unit = if (badged) ({ BadgedName(nameText, badges) }) else nameText
        val subtitleLine: @Composable () -> Unit = {
            if (subtitle != null) BasicText(
                subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 21.tpx, lineHeight = 1.35.em),
                modifier = Modifier.padding(top = 2.px),
            )
        }
        val title: @Composable () -> Unit = { nameLine(); subtitleLine() }
        val notes: @Composable () -> Unit = {
            val customLine = override?.profileLine ?: custom
            if (customLine != null) {
                Row(Modifier.padding(top = 4.px), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.px)) {
                    CustomBadge()
                    BasicText(
                        customLine, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 21.tpx, lineHeight = 1.35.em),
                    )
                }
            } else if (description != null) {
                BasicText(
                    description,
                    style = TextStyle(color = descriptionColor ?: colors.text3, fontFamily = Figtree, fontSize = 21.tpx, lineHeight = 1.35.em),
                    modifier = Modifier.padding(top = 4.px),
                )
            }
        }
        val onPart: (Int) -> Unit = { dir -> partTap { if (value is RowValue.Toggle) activate() else adjust?.invoke(dir) } }
        val valueGroup: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.cpx)) {
                if (status != null) ToneDot(status)
                // Touch: a round button that is always there and always takes its room (52 px + the gap)
                if (override != null && override.touch) RowResetButton(override, focused && enabled)
                Box(greyed) { RowValueView(value, focused, choice, calm, natural = narrow, onPart = onPart, onSlide = { sliding[0] = it }) }
            }
        }
        // Stacked: the value's line across the whole width, a choice or a slider in its selector pill (a status dot and a touch reset before it)
        val pillLine: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.cpx)) {
                if (status != null) ToneDot(status)
                if (override != null && override.touch) RowResetButton(override, focused && enabled)
                Box(greyed.weight(1f)) { RowValueView(value, focused, choice, calm, natural = true, pill = true, onPart = onPart, onSlide = { sliding[0] = it }) }
            }
        }
        // Controller: the reset pill, with its word and without it (ResetSlots), drawn over the free space left of the value (stacked: at the end of
        // the name's line) while the row is focused, so the row never changes when the focus arrives
        val resetWhole: @Composable () -> Unit = { if (override != null && pill) Box(greyed) { RowResetButton(override, focused && enabled) } }
        val resetShort: @Composable () -> Unit = { if (override != null && pill) Box(greyed) { RowResetButton(override, focused && enabled, word = false) } }
        val resetGap = RESET_GAP.px
        val nameNatural = { measurer?.measure(label, nameStyle, maxLines = 1, softWrap = false)?.size?.width ?: 0 }
        val rowMin = if (compact) targetPx(80) else targetPx(92) + (targetPx(IMPACT_ROW_MIN_HEIGHT) - targetPx(92)) * chipsRoom
        // What the row's least height leaves its content: a name on two lines adds its second line to it (oneLineRow)
        val lineMin = rowMin - RowValueFit.VERTICAL_PADDING.cpx * 2
        Row(
            Modifier.fillMaxWidth()
                .defaultMinSize(minHeight = rowMin)
                .padding(horizontal = RowValueFit.PADDING.cpx, vertical = RowValueFit.VERTICAL_PADDING.cpx),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RowValueFit.GAP.cpx),
        ) {
            // Stacked, the icon's ink keeps the row's inset from the left edge as the pill does from the right (its glyph's side bearing left out)
            val iconShift = if (stack?.stacked == true) -RowValueFit.ICON_INK else 0f
            Box(greyed.width((if (compact) RowValueFit.ICON_COMPACT else RowValueFit.ICON).cpx).offset(x = iconShift.px), contentAlignment = Alignment.CenterStart) {
                RowIcon(icon, focused, calm)
            }
            val gap = RowValueFit.GAP.cpx
            // One line: the chips, the name and what stands under it take what the value (at its natural width, at the right) leaves; the
            // block and every trailing element are centred on the row (oneLineRow)
            val chipsSlot: @Composable () -> Unit = { Column(greyed) { chips() } }
            val nameSlot: @Composable () -> Unit = { Column(greyed) { nameLine() } }
            val belowSlot: @Composable () -> Unit = { Column(greyed) { subtitleLine(); notes() } }
            if (!narrow) Layout(listOf(chipsSlot, nameSlot, valueGroup, belowSlot, resetWhole, resetShort), Modifier.weight(1f)) { m, c ->
                oneLineRow(c.maxWidth, gap.roundToPx(), c.minHeight, lineMin.roundToPx(), m[0].first(), m[1].first(), m[2].first(), m[3].first(),
                    ResetSlots.of(m[4], m[5], nameNatural(), resetGap.roundToPx()))
            } else {
                // A narrow list: beside as above while every value row of the list fits its name and its value on one line (RowValueFit.under,
                // RowStack), else stacked (owner, 2026-12-19; prototype build/stacked-row-proto, variant A): the name's line, the value's selector pill
                // STACK_GAP under it across the whole width, the chips' line STACK_GAP under the pill (the gap opens and closes with the
                // chips), then the notes; everything on the name's left edge. The row's inset is the same on all four sides (RowValueFit.PADDING):
                // the topmost ink (the name's tallest letters, or a controller's reset pill on the name's line) that far under the top, the last
                // line that far over the bottom, as the pill's end from the right
                val stackGap = RowValueFit.STACK_GAP.px
                val stackBottom = RowValueFit.STACK_BOTTOM.cpx
                val nameInk = RowValueFit.NAME_INK.px
                val chipsInkPx = RowValueFit.CHIPS_INK.px
                Layout(listOf(chipsSlot, { Column(greyed) { title() } }, valueGroup, pillLine, { Column(greyed) { notes() } }, resetWhole, nameSlot, belowSlot, resetShort),
                    Modifier.weight(1f)) { m, c ->
                    val (chipsM, titleM, valueM, pillM, notesM) = m
                    val width = c.maxWidth
                    val gapPx = gap.roundToPx()
                    val valueNatural = valueM.first().maxIntrinsicWidth(Constraints.Infinity)
                    val natural = nameNatural()
                    val loose = Constraints(maxWidth = width)
                    val need = RowValueFit.under(width.toFloat(), natural.toFloat(), valueNatural.toFloat(), gapPx.toFloat())
                    stack?.report(stackToken, need)
                    if (stack?.stacked ?: need) {
                        val reset = ResetSlots.of(m[5], m[8], natural, resetGap.roundToPx())?.fit(width, natural)
                        val n = titleM.first().measure(Constraints(maxWidth = width - (reset?.taken ?: 0)))
                        val p = pillM.first().measure(loose)
                        val ch = chipsM.first().measure(loose)
                        val notes = notesM.first().measure(loose)
                        val gapY = stackGap.roundToPx()
                        val resetTop = reset?.let { (n.height - it.pill.height) / 2 }
                        val inkTop = minOf(nameInk.roundToPx(), resetTop ?: Int.MAX_VALUE)
                        val top = stackBottom.roundToPx() - inkTop
                        // The pill STACK_GAP under the name's line, or under the reset pill where that reaches lower
                        val lineBottom = maxOf(n.height, if (reset != null && resetTop != null) resetTop + reset.pill.height else 0)
                        val pillY = top + lineBottom + gapY
                        val chipsY = pillY + p.height + (gapY * chipsRoom).roundToInt()
                        // The chips as the last line: the room under their bars is part of the inset
                        val chipsInk = if (notes.height == 0) (chipsInkPx.toPx() * chipsRoom).roundToInt() else 0
                        layout(width, chipsY + ch.height + notes.height + stackBottom.roundToPx() - chipsInk) {
                            n.place(0, top)
                            p.place(0, pillY)
                            ch.place(0, chipsY)
                            notes.place(0, chipsY + ch.height)
                            reset?.pill?.place(width - reset.pill.width, top + (resetTop ?: 0))
                        }
                    } else oneLineRow(width, gapPx, c.minHeight, lineMin.roundToPx(), chipsM.first(), m[6].first(), valueM.first(), m[7].first(), ResetSlots.of(m[5], m[8], natural, resetGap.roundToPx()))
                }
            }
        }
    }
}

/**
 * A [SettingRow] on one line: the chips over the name over what stands under it (a subtitle, badges, the note) take what the value (at its
 * natural width, at the right edge) leaves, [gap] from it; the block and the value are both centred on the row (owner, 2026-12-19, replacing
 * the same day's "the name line's centre", which put the value high in a row with a note under its name: every trailing element of a
 * one-line row, the value, its arrows, a switch, a slider, a reset pill, sits on the row's centre, the whole text block's centre, with
 * equal room above and below inside the focus ring), the row growing where a tall value would otherwise reach past it. A name on two lines
 * (a switch's, [RowValueFit.NAME_LINES]) adds just its second line to the row's least content height [lineMin]: the row keeps the insets
 * it has with the name on one line.
 */
private fun MeasureScope.oneLineRow(
    width: Int, gap: Int, minHeight: Int, lineMin: Int, chips: Measurable, name: Measurable, value: Measurable, below: Measurable,
    reset: ResetSlots?,
): MeasureResult {
    val v = value.measure(Constraints(maxWidth = width))
    val free = (width - v.width - gap).coerceAtLeast(0)
    val pill = reset?.fit(free, maxOf(reset.name, below.maxIntrinsicWidth(Constraints.Infinity)))
    val textWidth = (free - (pill?.taken ?: 0)).coerceAtLeast(0)
    val text = Constraints(minWidth = textWidth, maxWidth = textWidth)
    val ch = chips.measure(text)
    val n = name.measure(text)
    val b = below.measure(text)
    val block = ch.height + n.height + b.height
    // What the name's lines after its first add (0 on one line): the row grows by them over its one-line height
    val first = n[FirstBaseline]
    val last = n[LastBaseline]
    val extra = if (first == AlignmentLine.Unspecified || last == AlignmentLine.Unspecified) 0 else last - first
    // The block and the value centred on the row, which grows where the value is taller
    val at = RowValueFit.oneLine(block, v.height, extra, lineMin, minHeight)
    return layout(width, at.height) {
        ch.place(0, at.blockTop)
        n.place(0, at.blockTop + ch.height)
        b.place(0, at.blockTop + ch.height + n.height)
        v.place(width - v.width, at.valueTop)
        pill?.pill?.let { it.place(free + gap - reset.gap - it.width, at.valueTop + (v.height - it.height) / 2) }
    }
}

/** From the reset pill to the value and to the text before it, stage px. */
private const val RESET_GAP = 14f

/**
 * A custom row's reset pill with its word ([whole]) and without it ([short]), [gap] from what is beside it, in a row
 * whose name is [name] wide on one line. It takes no height. Where the
 * text leaves the room, it has its word and the text keeps its width; where the word would lie over the text, it is the icon and the button's
 * glyph alone and the text gives it that room, focused or not, so nothing moves when the focus arrives.
 */
private class ResetSlots(val whole: Measurable, val short: Measurable, val name: Int, val gap: Int) {
    /** The [pill] to place, and what the text gives up for it. */
    class Fit(val pill: Placeable, val taken: Int)

    fun fit(room: Int, text: Int): Fit {
        val whole = whole.measure(Constraints())
        val short = short.measure(Constraints())
        return if (RowValueFit.wholeReset(room, text, gap, whole.width)) Fit(whole, 0) else Fit(short, short.width + gap)
    }

    companion object {
        fun of(whole: List<Measurable>, short: List<Measurable>, name: Int, gap: Int): ResetSlots? =
            whole.firstOrNull()?.let { ResetSlots(it, short.first(), name, gap) }
    }
}

/** Draws the content without any colour (saturation 0), in a layer of its own: a greyed-out row ([SettingRow]). */
internal fun Modifier.desaturated(): Modifier = drawWithContent {
    val paint = androidx.compose.ui.graphics.Paint().apply {
        colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(0f) })
    }
    drawIntoCanvas { canvas ->
        canvas.saveLayer(androidx.compose.ui.geometry.Rect(androidx.compose.ui.geometry.Offset.Zero, size), paint)
        drawContent()
        canvas.restore()
    }
}

/**
 * [name] with its [badges] behind it, centred on its line; those that do not fit there go under it, on its left edge. The name's lines are the
 * whole's ([FirstBaseline], [LastBaseline]).
 */
@Composable
private fun BadgedName(name: @Composable () -> Unit, badges: @Composable () -> Unit) {
    val gapDp = BADGE_GAP.px
    val underDp = BADGE_UNDER.px
    Layout(listOf(name, badges)) { (names, marks), c ->
        val gap = gapDp.roundToPx()
        val under = underDp.roundToPx()
        val m = marks.map { it.measure(Constraints()) }
        val whole = names.first().maxIntrinsicWidth(Constraints.Infinity)
        // As many badges as the name leaves room for on its line; a name of two lines keeps them all under it
        var beside = 0
        var used = whole
        while (beside < m.size && used + gap + m[beside].width <= c.maxWidth) used += gap + m[beside++].width
        val n = names.first().measure(Constraints(maxWidth = c.maxWidth))
        val rest = m.drop(beside)
        val lineHeight = maxOf(n.height, m.take(beside).maxOfOrNull { it.height } ?: 0)
        val nameTop = (lineHeight - n.height) / 2
        val restHeight = rest.maxOfOrNull { it.height } ?: 0
        val lines = buildMap<AlignmentLine, Int> {
            for (line in listOf(FirstBaseline, LastBaseline)) n[line].takeIf { it != AlignmentLine.Unspecified }?.let { put(line, it + nameTop) }
        }
        layout(if (c.hasBoundedWidth) c.maxWidth else maxOf(used, rest.sumOf { it.width + gap }), lineHeight + if (rest.isEmpty()) 0 else under + restHeight, lines) {
            n.place(0, nameTop)
            var x = minOf(whole, n.width) + gap
            for (badge in m.take(beside)) { badge.place(x, (lineHeight - badge.height) / 2); x += badge.width + gap }
            x = 0
            for (badge in rest) { badge.place(x, lineHeight + under); x += badge.width + gap }
        }
    }
}

/** From the name to a badge behind it, and from its line to the badges under it, stage px. */
private const val BADGE_GAP = 14f
private const val BADGE_UNDER = 4f

/** Whose value a settings row holds: the player's one for every platform ([global]) or that of [side] alone. */
@Immutable
data class ValueScope(val global: Boolean, val side: PlatformSide) {
    val icon: String get() = if (global) Symbols.PUBLIC else if (side == PlatformSide.PC) Symbols.MONITOR else side.logo
    @get:StringRes val label: Int get() = if (global) R.string.settings_scope_global else side.label
}

/** The badge of [scope]: a globe on the accent's tint, or the platform's mark in a thin outline. */
@Composable
internal fun ScopeBadge(scope: ValueScope, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val color = if (scope.global) colors.accentText else colors.text2
    Row(
        modifier.height(maxOf(26f, LocalStage.current.textPx(16f) + 7f).px)
            .then(if (scope.global) Modifier.clip(CircleShape).background(colors.accent.copy(alpha = .18f)) else Modifier.border(1.5.px, colors.text3.copy(alpha = .42f), CircleShape))
            .padding(start = 8.px, end = 11.px),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.px),
    ) {
        Symbol(scope.icon, 21.tpx, color, filled = true)
        BasicText(stringResource(scope.label), maxLines = 1, softWrap = false, style = TextStyle(color = color, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 16.tpx))
    }
}

/**
 * Touch: a finger that stays on the element runs [hold] where it [may]; nothing it rests on (a switch, an arrow, the element itself) takes its
 * release as a tap after that.
 */
@Composable
private fun Modifier.onHold(may: () -> Boolean, hold: () -> Unit): Modifier {
    val now by rememberUpdatedState(hold)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (awaitLongPressOrCancellation(down.id) == null || !may()) return@awaitEachGesture
            now()
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }
}

/**
 * The marker of a per-game setting that differs from the profile: [SettingRow] tints the row, shows a CUSTOM badge and [profileLine]
 * (what the profile has) instead of its description, and offers a reset to the profile value. [touch]: the reset is a round button
 * on every such row; otherwise a pill with the X glyph that fades in on the focused row (the controller's X resets it too).
 */
@Immutable
data class RowOverride(val profileLine: String, val touch: Boolean, val onReset: () -> Unit)

/** The height of a small badge in a row (CUSTOM, BETA): 26, and 4 px over and under its 14 px capitals where the device's smallest text is larger. */
@Composable
private fun badgeHeight(): androidx.compose.ui.unit.Dp = maxOf(26f, LocalStage.current.textPx(14f) + 8f).px

@Composable
private fun CustomBadge() {
    val colors = LocalDelosColors.current
    Row(
        Modifier.height(badgeHeight()).clip(CircleShape).background(colors.accent3).padding(start = 7.px, end = 10.px),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.px),
    ) {
        Symbol(Symbols.TUNE, 17.tpx, colors.onAccent3, filled = true)
        BasicText("CUSTOM", style = TextStyle(color = colors.onAccent3, fontFamily = Figtree, fontWeight = FontWeight.ExtraBold, fontSize = 14.tpx, letterSpacing = .06.em))
    }
}

/** The badge of a beta feature (DELOS Tide, the upscaler): an outlined pill in the secondary colour, the size of the CUSTOM badge. */
@Composable
internal fun BetaBadge(modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val shape = CircleShape
    Box(
        modifier.height(badgeHeight()).border(1.5.px, colors.accent2, shape)
            .padding(horizontal = 11.px),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            stringResource(R.string.setting_badge_beta).uppercase(com.limelight.shell.platform.LocalConfiguration.current.locales[0]),
            style = TextStyle(color = colors.accent2Text, fontFamily = Figtree, fontWeight = FontWeight.ExtraBold, fontSize = 14.tpx, letterSpacing = .06.em),
        )
    }
}

/** The reset of a custom row: fades and pops in (a spring) while the row is focused, always shown for touch; reduced motion only fades. */
@Composable
private fun RowResetButton(override: RowOverride, focused: Boolean, word: Boolean = true) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val visible = override.touch || focused
    val shown by animateFloatAsState(if (visible) 1f else 0f, tween(Motion.FADE, easing = Motion.Ease), label = "rowReset")
    val pop by animateFloatAsState(if (visible) 1f else 0f, if (reduced) snap() else tween(Motion.PILL_POP, easing = EaseSpring), label = "rowResetPop")
    val reset by rememberUpdatedState(override.onReset)
    val tint = colors.accent3
    val label = stringResource(R.string.row_reset_to_profile)
    val resetGlyph = Glyph.X.forKind(ControllerGlyphs.kind)
    Row(
        Modifier.graphicsLayer { alpha = shown; (.9f + .1f * pop).let { if (reduced) 1f else it }.let { scaleX = it; scaleY = it } }
            .then(if (visible) Modifier.pointerTap(999f) { reset() } else Modifier)
            .clip(CircleShape).background(tint.copy(alpha = .22f)).border(1.px, tint.copy(alpha = .5f), CircleShape)
            .then(if (visible) Modifier.semantics { role = Role.Button; onClick(label) { reset(); true } } else Modifier)
            // X's glyph for the input (O on a keyboard); without one (touch, the pointer) the pill is the icon and the word, its ends even
            .then(if (override.touch) Modifier.size(52.px) else Modifier.height(46.px).padding(start = 16.px, end = (if (resetGlyph != null) 8 else 16).px)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (override.touch) Arrangement.Center else Arrangement.spacedBy(10.px),
    ) {
        if (override.touch) Symbol(Symbols.RESET, 28.tpx, colors.accent3Text)
        else {
            Symbol(Symbols.RESET, 24.tpx, colors.accent3Text)
            if (word) BasicText(stringResource(R.string.row_reset), style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 19.tpx))
            resetGlyph?.let { GlyphButton(it, 30) }
        }
    }
}

/** Every cost-bearing row reserves the chips line (about 28 px) on top of the 92 px of a row with a second line, so a list's rows with chips are one height. */
private const val IMPACT_ROW_MIN_HEIGHT = 120

/** The look of a focused settings row, shared by [SettingRow] and the focus plate of a [SettingRowList]. */
private const val ROW_CORNER = 24f
private const val ROW_FOCUS_SCALE = 1.02f
private val ROW_RING = FocusRing(width = 3f, gap = 0f, drops = Mercury.ROW)

/** A focused row of a [SettingRowList]: it grows by [ROW_FOCUS_SCALE] and the plate draws [ROW_RING] around the grown bounds. */
val SETTING_ROW_LOOK = FocusLook(ROW_FOCUS_SCALE, outset = ROW_RING.gap, band = ROW_RING.width, ringScales = false, drops = ROW_RING.drops)

/**
 * Between two rows of a [SettingRowList] (settings, their search results, per game, debug info, the side menu): the plate's reach on the
 * tallest row, one with impact chips (1.2 + 3 px), twice, and the clear space make 16.4; 18 holds rows up to 200 px (a large text scale).
 */
val SETTING_ROWS = FocusGap(SETTING_ROW_LOOK, IMPACT_ROW_MIN_HEIGHT.toFloat(), 18f)

/**
 * A scrolling list of [SettingRow]s (settings, per-game settings, debug info): one focus plate (tint, ring and glow)
 * glides from row to row ([RowGlideHost], [Motion.ROW_FOCUS]) and follows the scrolling list. [modifier] is the list's:
 * its size and its viewport ([settingListViewport]: the plate fades with the rows). The list inside should fill it.
 */
@Composable
fun SettingRowList(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val stack = remember { RowStack() }
    CompositionLocalProvider(LocalRowStack provides stack) {
        RowGlideHost(ROW_RING, ROW_CORNER, ROW_FOCUS_SCALE, modifier, content = content)
    }
}

/**
 * The room a [settingListViewport] has on the left and right of its box (stage px). The focused plate grows by 1 % of the row's width on
 * each side and its glow reaches 26 px further (blur 50, spread -24, times the focus scale): about 41 px on the widest list, more than
 * the 18 px the rows are inset by, so without this room the list's fade layer would cut the glow in a hard edge.
 */
const val SETTING_LIST_ROOM = 30f

/**
 * The viewport of a scrolling [SettingRowList], after the list's size: its layer is [SETTING_LIST_ROOM] wider on each side than the list
 * (nothing moves; pad the rows by that much more), and the top and bottom edges fade alike ([fade] stage px,
 * `SettingsLayout.listFade`) only while [scroll] has rows behind them, so the first and the last row's ring and glow are never dimmed.
 */
fun Modifier.settingListViewport(stage: StageMetrics, scroll: ScrollState, fade: Float): Modifier =
    focusRoom(horizontal = (SETTING_LIST_ROOM * stage.dpPerPx).dp).fadeEdges(stage, scroll, fade, fade)

/** The row's icon: full accent on the focused row, softer on the others; the color cross-fades with the row's other focus effects while [calm]. */
@Composable
private fun RowIcon(icon: String, focused: Boolean, calm: Boolean) {
    val colors = LocalDelosColors.current
    // The palette's accent: full on the focused row, softer on the others
    val color = animateColorAsState(
        if (focused) colors.accent2Text else colors.accent2Text.copy(alpha = .62f),
        if (calm) tween(Motion.ROW_FOCUS, easing = Motion.Ease) else snap(),
        label = "rowIcon",
    )
    Symbol(icon, 34.tpx, { color.value }, filled = focused)
}

/**
 * The selector pill of a stacked row ([SettingRow] in a narrow list, owner 2026-12-19): the whole width under the name, [RowValueFit.PILL_HEIGHT]
 * high, a faint fill and the line colour at rest, a brighter fill and an accent2 edge on the focused row, cross-fading with the row's other
 * focus effects. A choice puts its arrows at the pill's ends and its label in the middle; a slider's track fills it, its number at the end.
 */
@Composable
private fun SelectorPill(focused: Boolean, calm: Boolean, content: @Composable RowScope.() -> Unit) {
    val colors = LocalDelosColors.current
    val spec = tween<Color>(if (calm) Motion.ROW_FOCUS else Motion.FADE, easing = Motion.Ease)
    val fill by animateColorAsState(colors.text.copy(alpha = if (focused) RowValueFit.PILL_FILL_FOCUSED else RowValueFit.PILL_FILL), spec, label = "pillFill")
    val edge by animateColorAsState(if (focused) colors.accent2.copy(alpha = RowValueFit.PILL_EDGE_FOCUSED) else colors.line, spec, label = "pillEdge")
    Row(
        Modifier.fillMaxWidth().height(RowValueFit.PILL_HEIGHT.px).background(fill, CircleShape).border(1.px, edge, CircleShape)
            .padding(horizontal = RowValueFit.PILL_PADDING.px),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RowValueFit.VALUE_GAP.px),
        content = content,
    )
}

/** A value of a [SettingRow]: beside or under its name, or ([pill]) a choice or a slider in the stacked row's [SelectorPill]. */
@Composable
private fun RowValueView(value: RowValue, focused: Boolean, choice: ChoiceMotion, calm: Boolean, natural: Boolean = false, pill: Boolean = false,
    onPart: (direction: Int) -> Unit = {}, onSlide: (Boolean) -> Unit = {}) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val tight = LocalStage.current.shape == StageShape.COMPACT
    val text = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 25.tpx)
    // The arrows cross-fade with the rest of the row's focus effects while it is calm; a choice's arrows always fade
    val arrowColor = animateColorAsState(if (focused) colors.accent2Text else colors.text3, tween(if (calm) Motion.ROW_FOCUS else Motion.FADE, easing = Motion.Ease), label = "chevron")
    val staticArrows = if (focused) colors.accent2Text else colors.text3
    val part by rememberUpdatedState(onPart)
    // Touch targets of their own (Compose widens a small one to the minimum touch size); their taps never reach the row
    fun Modifier.partTap(direction: Int) = pointerInput(direction) { detectTapGestures(onTap = { part(direction) }) }
    when (value) {
        is RowValue.Toggle -> Box(Modifier.partTap(0)) { Switch(value.on) }
        // Stacked: the arrows at the pill's ends, the label (and its swatch) centred between them, sliding in as beside
        is RowValue.Choice -> if (pill) SelectorPill(focused, calm) {
            Symbol(Symbols.CHEVRON_LEFT, RowValueFit.ARROW.tpx, { arrowColor.value }, Modifier.chevronBump(choice, -1).partTap(-1))
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Row(Modifier.valueSlide(choice), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
                    if (value.swatch != null) Box(Modifier.size(26.px).clip(CircleShape).background(value.swatch))
                    MarqueeText(value.label, style = text.copy(color = colors.text), active = focused, modifier = Modifier.weight(1f, fill = false))
                }
            }
            Symbol(Symbols.CHEVRON_RIGHT, RowValueFit.ARROW.tpx, { arrowColor.value }, Modifier.chevronBump(choice, 1).partTap(1))
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RowValueFit.VALUE_GAP.px)) {
            Symbol(Symbols.CHEVRON_LEFT, RowValueFit.ARROW.tpx, { arrowColor.value }, Modifier.chevronBump(choice, -1).partTap(-1))
            // A new value slides in from the side the key came from. In a wide list the label is at most 260 / 360 px; in a narrow one
            // ([natural]) it keeps its natural width, which the row gives it beside the name or, failing that, under it (RowValueFit),
            // so it is never cut where the row has the room. Less only where even the row's whole width is less (both arrows kept)
            Row(Modifier.weight(1f, fill = false).valueSlide(choice), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
                if (value.swatch != null) Box(Modifier.size(26.px).clip(CircleShape).background(value.swatch))
                MarqueeText(value.label, style = text, active = focused,
                    modifier = Modifier.weight(1f, fill = false)
                        .then(if (natural) Modifier else Modifier.widthIn(max = (if (tight) RowValueFit.CHOICE_LABEL_TIGHT else RowValueFit.CHOICE_LABEL).px)))
            }
            // The glyph has empty space on its right; shift it so its visible edge lines up with switches and values
            Symbol(Symbols.CHEVRON_RIGHT, RowValueFit.ARROW.tpx, { arrowColor.value }, Modifier.offset(x = 9.px).chevronBump(choice, 1).partTap(1))
        }
        is RowValue.Slider -> {
            // Stacked: the track fills the pill (inset so the focused knob's halo stays inside it), the number at the pill's end
            val slider: @Composable RowScope.() -> Unit = {
                val onChange by rememberUpdatedState(value.onChange)
                val slides by rememberUpdatedState(onSlide)
                var dragging by remember { mutableStateOf<Int?>(null) }
                val number = dragging ?: value.value
                val fraction by animateFloatAsState(
                    SliderEdit.fraction(value, number), tween(if (dragging == null && !reduced) Motion.SLIDER_FILL else 0, easing = EaseOut), label = "slider",
                )
                val knobScale by animateKnobScale(focused)
                val k = stageUnit()
                val trackWidth = RowValueFit.SLIDER_TRACK * LocalStage.current.compactScale
                val track = if (pill) Modifier.weight(1f).padding(start = RowValueFit.PILL_TRACK_INSET.px).height(48.px) else Modifier.size(trackWidth.px, 48.px)
                Box(track.drawWithContent {
                    drawContent()
                    // The milestones: a short bar across the track where one zone ends and the next begins
                    value.zones.forEach { zone ->
                        if (zone.until <= value.min || zone.until >= value.max) return@forEach
                        val x = size.width * SliderEdit.fraction(value, zone.until)
                        drawRoundRect(colors.text, Offset(x - 1.5f * k, size.height / 2f - 11f * k),
                            androidx.compose.ui.geometry.Size(3f * k, 22f * k), CornerRadius(1.5f * k))
                    }
                    // The knob of the slider grows while its row is focused, inside a soft halo
                    val radius = 14f * k * knobScale
                    val center = Offset(size.width * fraction, size.height / 2f)
                    if (focused) drawCircle(colors.accent3.copy(alpha = .40f), radius = radius + 6f * k * knobScale, center = center)
                    drawCircle(Color.Black.copy(alpha = .30f), radius = radius, center = center + Offset(0f, 3f * k))
                    drawCircle(colors.text, radius = radius, center = center)
                }.pointerInput(value.min, value.max, value.step) {
                    awaitEachGesture {
                        fun setAt(x: Float) {
                            dragging = SliderEdit.valueAt(value, x / size.width)
                        }
                        val down = awaitFirstDown()
                        down.consume()
                        slides(true)
                        try {
                            setAt(down.position.x)
                            drag(down.id) { change -> change.consume(); setAt(change.position.x) }
                            dragging?.let(onChange)
                        } finally {
                            dragging = null
                            slides(false)
                        }
                    }
                }, contentAlignment = Alignment.Center) {
                    if (value.zones.isEmpty()) {
                        Box(Modifier.fillMaxWidth().size(height = 10.px, width = trackWidth.px).clip(CircleShape).background(colors.track)) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).clip(CircleShape).background(Brush.horizontalGradient(listOf(colors.fill, colors.progress))))
                        }
                    } else {
                        // A zoned track: each range in its colour, dim past the value and full up to it
                        Box(Modifier.fillMaxWidth().size(height = 10.px, width = trackWidth.px).clip(CircleShape).drawBehind {
                            val filled = size.width * fraction
                            var from = value.min
                            value.zones.forEach { zone ->
                                val until = zone.until.coerceIn(value.min, value.max)
                                val start = size.width * SliderEdit.fraction(value, from)
                                val end = size.width * SliderEdit.fraction(value, until)
                                if (end > start) {
                                    drawRect(zone.color.copy(alpha = .28f), Offset(start, 0f), androidx.compose.ui.geometry.Size(end - start, size.height))
                                    if (filled > start) drawRect(zone.color, Offset(start, 0f),
                                        androidx.compose.ui.geometry.Size(minOf(end, filled) - start, size.height))
                                }
                                from = until
                            }
                        })
                    }
                }
                val locale = LocalConfiguration.current.locales[0]
                val zoneColor = value.zones.firstOrNull { number <= it.until }?.color
                BasicText(SliderEdit.label(value, number, locale), style = text.copy(textAlign = TextAlign.End, color = zoneColor ?: if (pill) colors.text else text.color), maxLines = 1,
                    modifier = Modifier.width((if (tight) RowValueFit.SLIDER_NUMBER_TIGHT else RowValueFit.SLIDER_NUMBER).px))
            }
            if (pill) SelectorPill(focused, calm, slider)
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RowValueFit.VALUE_GAP.px), content = slider)
        }
        is RowValue.Action -> Symbol(Symbols.CHEVRON_RIGHT, 30.tpx, { if (calm) arrowColor.value else staticArrows })
        is RowValue.Text -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
            MarqueeText(value.text.ifEmpty { stringResource(R.string.row_not_set) }, style = text, active = focused, modifier = Modifier.widthIn(max = (if (tight) 180 else 220).px))
            value.reading?.let { ReadingView(it, text) }
            Symbol(Symbols.CHEVRON_RIGHT, 30.tpx, { if (calm) arrowColor.value else staticArrows })
        }
        is RowValue.Info -> if (value.progress == null) BasicText(value.text, style = text) else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.px)) {
                BasicText(value.text, style = text, maxLines = 1)
                ProgressTrack(value.progress, Modifier.width((if (tight) 120 else 160).px))
            }
        }
    }
}

/** The on/off switch (`.switch`): the shared animated switch of the stream menu, with the settings' veil and outline. */
@Composable
fun Switch(on: Boolean) {
    val colors = LocalDelosColors.current
    MotionSwitch(on, 74f, 42f, colors.surface3, border = colors.line)
}
