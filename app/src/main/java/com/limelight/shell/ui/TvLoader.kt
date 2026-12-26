package com.limelight.shell.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.em
import com.limelight.shell.platform.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.limelight.R

/**
 * The one loader of a TV (owner, 2026-11-30; prototype A "Orbit", build/proto-base/loader-a.html): a PC's library loading, a wake
 * and a game's launch all show it. A solid, darker shade of the palette's background covers the screen, a 220 px circle holds the
 * PC, console or game glyph with one accent arc orbiting along its inside, and the title, the status and the stream parameters sit
 * under it. Only the arc moves (reduced motion holds it still), so its cost on a TV's GPU is a small redraw (docs/gui/PERFORMANCE.md).
 * [onCancel]: a Cancel pill while a finger, a mouse or a keyboard is the input; a controller cancels with B (the caller's key handling).
 * [brand] puts the DELOS mark (LogoMark) in the circle instead of [icon].
 */
@Composable
fun TvLoader(icon: String, title: String, status: String?, detail: String?, reducedMotion: Boolean, modifier: Modifier = Modifier, brand: Boolean = false, onCancel: (() -> Unit)? = null) {
    val colors = LocalDelosColors.current
    Box(modifier.fillMaxSize().background(tvLoaderBackground(colors))) {
        Column(Modifier.align(Alignment.Center).width(1400.px), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(220.px).clip(CircleShape).background(colors.bg2).border(2.px, colors.line, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (brand) LogoMark(ORB_MARK) else Symbol(icon, 100.tpx, colors.accentText, filled = true)
                OrbitArc(reducedMotion, Modifier.fillMaxSize())
            }
            Spacer(Modifier.height(48.px))
            BasicText(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(color = colors.text, fontFamily = Unbounded,
                fontWeight = FontWeight.SemiBold, fontSize = 58.tpx, textAlign = TextAlign.Center))
            if (!status.isNullOrEmpty()) {
                Spacer(Modifier.height(24.px))
                BasicText(status, maxLines = 2, style = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = 26.tpx,
                    lineHeight = 1.35.em, textAlign = TextAlign.Center))
            }
            if (!detail.isNullOrEmpty()) {
                Spacer(Modifier.height(16.px))
                BasicText(detail, maxLines = 1, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 24.tpx,
                    letterSpacing = (1f / 24f).em, textAlign = TextAlign.Center))
            }
        }
        if (onCancel != null) {
            val frame = LocalStage.current.frame
            InputKindVisibility(InputKindRule.WITHOUT_CONTROLLER, Modifier.align(Alignment.BottomEnd).padding(end = (90f + frame.right).px, bottom = (56f + frame.bottom).px), collapse = null) {
                val label = stringResource(R.string.common_cancel)
                Row(
                    Modifier
                        .pointerTap(999f, key = onCancel) { onCancel() }
                        .clip(CircleShape)
                        .background(colors.bg2)
                        .border(1.px, colors.line, CircleShape)
                        .height(76.px)
                        .semantics(mergeDescendants = true) { role = Role.Button; onClick { onCancel(); true } }
                        .padding(horizontal = 32.px),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.px),
                ) {
                    Symbol(Symbols.CLOSE, 30.tpx, colors.text)
                    BasicText(label, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 26.tpx))
                }
            }
        }
    }
}

/** The loader's background: the palette's background color, darker and opaque. */
fun tvLoaderBackground(colors: DelosColors): Color = lerp(colors.bg, Color.Black, .45f).copy(alpha = 1f)

/** One accent arc (13 % of the turn, round ends) orbiting just inside the circle's edge, one turn per [ORBIT_MS]. */
@Composable
private fun OrbitArc(reducedMotion: Boolean, modifier: Modifier) {
    val color = LocalDelosColors.current.accent
    val angle = if (reducedMotion) null else rememberInfiniteTransition(label = "orbit")
        .animateFloat(0f, 360f, infiniteRepeatable(tween(ORBIT_MS, easing = LinearEasing), RepeatMode.Restart), label = "orbitAngle")
    Canvas(modifier) {
        val stroke = 12f * size.width / 220f
        val inset = 12f * size.width / 220f
        rotate(angle?.value ?: 0f) {
            drawArc(color, -90f - ORBIT_SWEEP / 2f, ORBIT_SWEEP, false, topLeft = Offset(inset, inset),
                size = Size(size.width - inset * 2f, size.height - inset * 2f), style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}

private const val ORBIT_MS = 1350
private const val ORBIT_SWEEP = 360f * .13f
