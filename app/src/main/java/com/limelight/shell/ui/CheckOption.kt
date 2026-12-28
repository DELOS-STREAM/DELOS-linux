package com.limelight.shell.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** The box of a [CheckOption], stage pixels: its side, corner and ring (the switch's off colors, MotionSwitch's accent fill when ticked). */
const val CHECK_BOX = 36f
private const val CHECK_CORNER = 10f
private const val CHECK_RING = 2f

/** The check, drawn in a square of this side in the middle of the box. */
private const val CHECK_MARK = 24f

/** How far the glow ring of a tick bursts out of the box, stage pixels. */
private const val CHECK_BURST = 20f

/** The check is drawn over this long, after the fill has begun (owner's prototype A, round 2, 2026-12-12). */
private const val CHECK_DRAW = 340
private const val CHECK_DRAW_DELAY = 110

/** The halo of a focused option reaches this far past its row, stage pixels (left and right, top and bottom). */
private const val HALO_X = 18f
private const val HALO_Y = 6f

/**
 * An option: a secondary yes/no that is not a button (owner's prototype A, round 2, build/pair-internet-proto, 2026-12-12;
 * docs/DESIGN_SYSTEM.md). A quiet row with no border or plate: a light checkbox, the label and a quiet [tag] badge ("Optional",
 * in both states); under it, 22 px down, [note] says what the current state means and cross-fades when it changes. A, Enter, a
 * tap or a click toggle it.
 *
 * Focus: a soft accent halo under the row, the box's own accent ring and glow, the label at full strength, the row at 1.04. The
 * box is the switch's: off, a 2 px ring; ticked, the accent fading into the second accent. Ticking pops it (from
 * [Motion.POP_FROM_SCALE], a spring over [Motion.PILL_POP]), draws the check, and a glow ring bursts out of it ([Motion.RING]);
 * unticking takes the check back ([Motion.EXIT]). Reduced motion: no pop, no burst, no drawing.
 */
@Composable
fun CheckOption(
    checked: Boolean, onToggle: () -> Unit, label: String, note: String, modifier: Modifier = Modifier, tag: String? = null,
    focusRequester: FocusRequester? = null,
) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val k = stageUnit()
    var focused by remember { mutableStateOf(false) }
    val halo by animateFloatAsState(if (focused) 1f else 0f, if (reduced) snap() else tween(Motion.FADE, easing = EaseOut), label = "checkHalo")
    val strong by animateFloatAsState(if (focused || checked) 1f else 0f, if (reduced) snap() else tween(Motion.FADE, easing = Motion.Ease), label = "checkLabel")
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(22.px)) {
        Row(
            Modifier
                .drawBehind {
                    if (halo <= 0f) return@drawBehind
                    // CSS radial-gradient(closest-side, accent 22 %, transparent) over the row and HALO_X / HALO_Y around it: an ellipse
                    val w = size.width + 2f * HALO_X * k
                    val h = size.height + 2f * HALO_Y * k
                    val c = Offset(size.width / 2f, size.height / 2f)
                    scale(w / h, 1f, c) {
                        drawCircle(Brush.radialGradient(listOf(colors.accent.fade(.22f * halo), colors.accent.fade(0f)), c, h / 2f), h / 2f, c)
                    }
                }
                .focusEffects(
                    onClick = onToggle, corner = 999f, focusScale = 1.04f, ring = null, glow = null,
                    focusRequester = focusRequester, onFocusChange = { focused = it },
                )
                .padding(horizontal = 22.px, vertical = 12.px),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.px),
        ) {
            CheckBox(checked, focused)
            BasicText(label, style = TextStyle(color = lerp(colors.text2, colors.text, strong), fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 25.tpx, shadow = colors.backdropInk()))
            if (tag != null) {
                BasicText(
                    tag, style = TextStyle(color = colors.text3, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 18.tpx),
                    modifier = Modifier.background(colors.text3.fade(.14f), CircleShape).padding(horizontal = 12.px, vertical = 5.px),
                )
            }
        }
        CheckNote(checked, note)
    }
}

/**
 * The line under the row: the text of the state it was last drawn for fades out rising [Motion.RISE] while the new one rises into
 * place ([Motion.FADE]). Both share one place, so the screen does not move.
 */
@Composable
private fun CheckNote(checked: Boolean, note: String) {
    val colors = onBackdrop()
    val ink = colors.backdropInk()
    val reduced = LocalReducedMotion.current
    val unit = stageUnit()
    // The note of each state, remembered as it was last shown, so the outgoing one can fade with its own text
    val texts = remember { arrayOfNulls<String>(2) }
    texts[if (checked) 1 else 0] = note
    val k by animateFloatAsState(if (checked) 1f else 0f, if (reduced) snap() else tween(Motion.FADE, easing = Motion.Ease), label = "checkNote")
    Box(contentAlignment = Alignment.TopCenter) {
        listOf(0, 1).forEach { state ->
            val text = texts[state] ?: return@forEach
            val shown = if (state == 1) k else 1f - k
            if (shown <= 0f) return@forEach
            BasicText(
                text,
                style = TextStyle(color = if (state == 1) colors.text2 else colors.text3, fontFamily = Figtree, fontSize = 22.tpx, lineHeight = 1.4.em, textAlign = TextAlign.Center, shadow = ink),
                modifier = Modifier.widthIn(max = 980.px).graphicsLayer {
                    alpha = shown
                    translationY = (if (state == 1) 1f else -1f) * (1f - shown) * Motion.RISE * unit
                },
            )
        }
    }
}

/** The box itself; see [CheckOption]. [focused]: its option has the focus (the accent ring around it and its glow). */
@Composable
fun CheckBox(checked: Boolean, focused: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val k = stageUnit()
    val lit by animateFloatAsState(if (checked) 1f else 0f, if (reduced) snap() else tween(Motion.FADE, easing = Motion.Ease), label = "checkFill")
    val ringed by animateFloatAsState(if (focused) 1f else 0f, if (reduced) snap() else tween(Motion.FOCUS, easing = EaseOut), label = "checkFocus")
    val drawn by animateFloatAsState(
        if (checked) 1f else 0f,
        when {
            reduced -> snap()
            checked -> tween(CHECK_DRAW, delayMillis = CHECK_DRAW_DELAY, easing = EaseOut)
            else -> tween(Motion.EXIT, easing = Motion.EaseIn)
        },
        label = "checkDraw",
    )
    val pop = remember { Animatable(1f) }
    val burst = remember { Animatable(1f) }
    // Only a change pops: the box that appears ticked stands still
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(checked) {
        if (first) { first = false; return@LaunchedEffect }
        if (!checked || reduced) return@LaunchedEffect
        coroutineScope {
            launch {
                pop.animateTo(1f, keyframes {
                    durationMillis = Motion.PILL_POP
                    1f at 0
                    Motion.POP_FROM_SCALE at (Motion.PILL_POP * .3f).toInt() using Motion.Ease
                    1f at Motion.PILL_POP using EaseSpring
                })
            }
            launch {
                burst.snapTo(0f)
                burst.animateTo(1f, tween(Motion.RING, easing = EaseOut))
            }
        }
    }
    val path = remember { Path() }
    val segment = remember { Path() }
    val measure = remember { PathMeasure() }
    Canvas(modifier.size(CHECK_BOX.px).graphicsLayer { scaleX = pop.value; scaleY = pop.value }) {
        val corner = CornerRadius(CHECK_CORNER * k)
        // The burst: a ring in the accent leaving the box and fading (no soft glow on a TV)
        if (burst.value < 1f) {
            val b = burst.value
            val grow = CHECK_BURST * k * b
            val alpha = .7f * (1f - b)
            drawRoundRect(
                colors.accent.fade(alpha), topLeft = Offset(-grow, -grow), size = Size(size.width + 2 * grow, size.height + 2 * grow),
                cornerRadius = CornerRadius(corner.x + grow), style = Stroke(2f * k * (1f - b) + k),
            )
            if (!TvLook.on) drawRoundRect(colors.glow.fade(1f - b), topLeft = Offset(-grow / 2, -grow / 2), size = Size(size.width + grow, size.height + grow), cornerRadius = CornerRadius(corner.x + grow / 2))
        }
        val ring = CHECK_RING * k
        // Focused: a 3 px accent ring (35 %) outside the box, and its glow (none on a TV)
        if (ringed > 0f) {
            if (!TvLook.on) drawRoundRect(colors.glow.fade(.6f * ringed), topLeft = Offset(-6f * k, -6f * k), size = Size(size.width + 12f * k, size.height + 12f * k), cornerRadius = CornerRadius(corner.x + 6f * k))
            drawRoundRect(
                colors.accent.fade(.35f * ringed), topLeft = Offset(-1.5f * k, -1.5f * k), size = Size(size.width + 3f * k, size.height + 3f * k),
                cornerRadius = CornerRadius(corner.x + 1.5f * k), style = Stroke(3f * k),
            )
        }
        // Off: no fill, only its 2 px ring (the accent while focused)
        if (lit < 1f) {
            drawRoundRect(
                lerp(lerp(colors.text3.fade(.75f), colors.offEdge.copy(alpha = 1f), colors.offEdge.alpha), colors.accent, ringed).fade(1f - lit), topLeft = Offset(ring / 2, ring / 2), size = Size(size.width - ring, size.height - ring),
                cornerRadius = CornerRadius(corner.x - ring / 2), style = Stroke(ring),
            )
        }
        if (lit > 0f) drawRoundRect(Brush.horizontalGradient(listOf(colors.fill.fade(lit), colors.accent2.fade(lit))), cornerRadius = corner)
        if (drawn > 0f) {
            // The check of a 30-unit square, drawn CHECK_MARK px wide in the middle of the box: 6.5,15.5 → 12.5,21.5 → 24,9
            val u = CHECK_MARK * k / 30f
            val o = (size.width - CHECK_MARK * k) / 2f
            path.reset()
            path.moveTo(o + 6.5f * u, o + 15.5f * u)
            path.lineTo(o + 12.5f * u, o + 21.5f * u)
            path.lineTo(o + 24f * u, o + 9f * u)
            measure.setPath(path, false)
            segment.reset()
            measure.getSegment(0f, measure.length * drawn, segment, true)
            drawPath(segment, colors.onAccent2, style = Stroke(4f * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
