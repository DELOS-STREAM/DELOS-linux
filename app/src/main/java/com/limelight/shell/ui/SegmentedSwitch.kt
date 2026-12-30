package com.limelight.shell.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture

/**
 * A small segmented switch between two or three views of one thing (the device benchmark's SDR | HDR, prototype
 * `build/bench-fit-proto/a.html`; the XBOX side's Consoles | Cloud gaming, `build/xbox-row-proto`): a glass track with a line, its
 * segments 54 px pills with 22 px semibold labels in text2, the selected one `bg` on a `text` pill that glides ([SelectionPillHost]). A tap
 * on a segment or a swipe along the track selects ([onSelect], with the tab's cue); the button that switches it ([glyph], the page handles
 * it) stands before the track for the kinds of input that have it, or the page's own badges on both sides ([leading], [trailing]).
 *
 * It never takes the focus, except where [target] gives its segments the focus (a TV, whose remote has no button for it): the segment that
 * gains it is selected. [keepGlyphRoom] draws the glyph whatever the input, for a layout that measures the switch at its widest.
 * [segment]: a lower segment's height; its touch area stays [TOUCH_DP] high, over the neighbours, and only the drawing is low.
 */
@Composable
fun SegmentedSwitch(
    options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, glyph: Glyph? = null,
    keepGlyphRoom: Boolean = false, segment: Float = SEGMENT_HEIGHT, leading: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null,
    target: ((Int) -> Modifier)? = null,
) {
    val colors = LocalDelosColors.current
    val feedback = LocalFeedback.current
    val current by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val reach = if (segment >= SEGMENT_HEIGHT) 0f else ((TOUCH_DP / LocalStage.current.dpPerPx - segment) / 2f).coerceAtLeast(0f)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        leading?.invoke()
        if (glyph != null) {
            if (keepGlyphRoom) {
                GlyphButton(glyph, GLYPH)
                Spacer(Modifier.width(GLYPH_GAP.px))
            } else PillGlyph(glyph, GLYPH, before = 0.dp, after = GLYPH_GAP.px)
        }
        Box(Modifier.swipeSteps { step ->
            val next = (current + step).coerceIn(options.indices)
            if (next != current) {
                feedback.play(Cue.TAB)
                select(next)
            }
        }) {
            // The glass is its own layer, so its rounded clip does not cut the segments' touch areas
            Box(Modifier.matchParentSize().glassHalo(CircleShape).clip(CircleShape).glass(GlassRole.CONTROL, colors.surface, CircleShape).border(1.px, colors.line, CircleShape))
            SelectionPillHost(Modifier.padding(TRACK_PADDING.px), color = colors.text) {
                options.forEachIndexed { i, label -> Segment(label, i, i == selected, segment, reach, target?.invoke(i)) { select(i) } }
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun Segment(label: String, index: Int, on: Boolean, height: Float, reach: Float, target: Modifier?, onSelect: () -> Unit) {
    val colors = LocalDelosColors.current
    val feedback = LocalFeedback.current
    val pulse = rememberPressPulse()
    val pick by rememberUpdatedState(onSelect)
    val ink by animateColorAsState(if (on) colors.bg else colors.text2, if (LocalReducedMotion.current) snap() else tween(Motion.FADE, easing = Motion.Ease), label = "segmentInk")
    Box(
        Modifier.padding(start = if (index == 0) 0.dp else SEGMENT_GAP.px).selectionPillTarget(on)
            .then(
                if (target != null) target.focusEffects(onClick = { pick() }, corner = 999f, focusScale = 1f, ring = FocusRing(4f, 3f, drops = .09f), glow = null,
                    clickCue = null, onFocusChange = { if (it && !on) pick() })
                else Modifier.overdraw(0.dp, reach.px).pointerInput(on) {
                    detectTapGestures {
                        if (!on) feedback.play(Cue.TAB)
                        pulse.fire()
                        if (!on) pulse.afterSqueeze { pick() }
                    }
                }.padding(vertical = reach.px).hoverLook(999f, pulse).pressLook(pulse)
            )
            .semantics {
                role = Role.Tab
                this.selected = on
            }
            .heightIn(min = height.px).padding(horizontal = SEGMENT_PADDING.px),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = TextStyle(color = ink, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx), maxLines = 1, softWrap = false)
    }
}

/** A finger that moves sideways along the track, before anything under or around it (the pager of the tabs) sees the move: [onStep] +1 to the right, -1 to the left. */
@Composable
private fun Modifier.swipeSteps(onStep: (Int) -> Unit): Modifier {
    val step by rememberUpdatedState(onStep)
    val least = SWIPE.px
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.type != PointerType.Touch) return@awaitEachGesture
            var x = 0f
            var y = 0f
            var claimed = false
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                val delta = change.position - change.previousPosition
                x += delta.x
                y += delta.y
                if (!claimed && maxOf(abs(x), abs(y)) > viewConfiguration.touchSlop) {
                    if (abs(y) >= abs(x)) return@awaitEachGesture
                    claimed = true
                }
                if (claimed) change.consume()
                if (!change.pressed) break
            }
            if (claimed && abs(x) > least.toPx()) step(if (x > 0f) 1 else -1)
        }
    }
}

/** The least height of a touch target (docs/DESIGN_SYSTEM.md, C-rules), dp. */
private const val TOUCH_DP = 48f
/** A swipe along the track counts from here, stage px. */
private const val SWIPE = 60f
private const val GLYPH = 34
private const val GLYPH_GAP = 14f
private const val TRACK_PADDING = 5f
private const val SEGMENT_GAP = 4f
private const val SEGMENT_HEIGHT = 54f
private const val SEGMENT_PADDING = 26f
