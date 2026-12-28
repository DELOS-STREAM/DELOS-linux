package com.limelight.shell.ui

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em

/**
 * The dot of an on / off state (the internet play indicator; the side menu's PC dot draws the same glow): on, [color] (the theme's online
 * green unless a state colour of [StatusInks] says otherwise) with its soft glow; off, the muted text colour sunk into the background
 * with a shadow under it and no glow, or, where a theme's off controls have an edge ([DelosColors.offEdge]), that colour, flat. A change
 * crossfades in [Motion.FADE]. A TV ([TvLook]) draws neither the glow's gradient nor the soft shadow: a sharp halo and a sharp offset instead.
 */
@Composable
fun StatusDot(on: Boolean, modifier: Modifier = Modifier, diameter: Float = STATUS_DOT, color: Color = LocalDelosColors.current.status.online) {
    val colors = LocalDelosColors.current
    val lit by animateFloatAsState(if (on) 1f else 0f, tween(Motion.FADE, easing = Motion.Ease), label = "statusDot")
    val tv = TvLook.on
    Box(
        modifier.size(diameter.px).drawBehind {
            val r = size.minDimension / 2
            val flat = colors.offEdge.alpha
            val sunk = lerp(colors.text3, colors.bg, .55f)
            val dim = if (flat > 0f) lerp(sunk, colors.offEdge.copy(alpha = 1f), flat) else sunk
            val shade = (1f - lit) * (1f - flat)
            if (shade > 0f) {
                // The shadow falls a little below the dot
                val drop = Offset(0f, r * .3f)
                if (tv) drawCircle(Color.Black.copy(alpha = .5f * shade), r, center + drop)
                else drawCircle(Brush.radialGradient(0f to Color.Black.copy(alpha = .6f * shade), .6f to Color.Black.copy(alpha = .35f * shade),
                    1f to Color.Transparent, center = center + drop, radius = r * 1.6f), r * 1.6f, center + drop)
            }
            if (lit > 0f) {
                if (tv) drawCircle(color.copy(alpha = .25f * lit), r * 1.5f)
                else dotGlow(color.copy(alpha = lit), r, r * 5f / 6f)
            }
            drawCircle(lerp(dim, color, lit), r)
            // Off, the dot is sunk: a faint light on its upper edge
            if (shade > 0f) drawCircle(Color.White.copy(alpha = .1f * shade), r * .7f, center - Offset(0f, r * .25f))
        },
    )
}

/** The status dot's diameter in stage px. */
const val STATUS_DOT = 14f

/** A soft glow of [color] reaching [spread] beyond a dot of radius [r] (the prototype's box-shadow). */
internal fun DrawScope.dotGlow(color: Color, r: Float, spread: Float) {
    val outer = r + spread
    if (outer <= 0f) return
    drawCircle(Brush.radialGradient(0f to color.copy(alpha = .7f * color.alpha), r / outer to color.copy(alpha = .5f * color.alpha), 1f to Color.Transparent, center = center, radius = outer), outer)
}

/**
 * A quiet status line: the [StatusDot] of [on], [label], and while off the [note] after it (muted). Display only: not focusable, read
 * as one text. A narrow stage wraps the note under the label rather than cutting it.
 */
@Composable
fun StatusLine(on: Boolean, label: String, note: String?, modifier: Modifier = Modifier) {
    val colors = onBackdrop()
    val stage = LocalStage.current
    val text = buildAnnotatedString {
        withStyle(SpanStyle(color = if (on) colors.text else colors.text2)) { append(label) }
        if (note != null) withStyle(SpanStyle(color = colors.text3)) {
            append("  ·  ") // l10n-ignore
            append(note)
        }
    }
    Row(
        modifier.clearAndSetSemantics { contentDescription = if (note != null) "$label. $note" else label },
        horizontalArrangement = Arrangement.spacedBy(12.px), verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(on)
        BasicText(text, Modifier.widthIn(max = (stage.stageWidth - 2f * Compact.SIDE - 26f).px),
            style = TextStyle(fontFamily = Figtree, fontSize = 20.tpx, lineHeight = 1.4.em, textAlign = TextAlign.Center, shadow = colors.backdropInk()))
    }
}

/** The state a check shows: fine, on the edge, a problem, or still being checked ([StatusInks] ok / warn / bad / warn pulsing). */
enum class StatusTone { OK, WARN, BAD, BUSY }

/**
 * A lit [StatusDot] in [tone]'s state colour; while [StatusTone.BUSY] it pulses (a loader that something is being checked), steady
 * with reduced motion.
 */
@Composable
fun ToneDot(tone: StatusTone, modifier: Modifier = Modifier) {
    val pulse = if (tone == StatusTone.BUSY && !LocalReducedMotion.current) {
        rememberEffectLoop(.3f, 1f,
            androidx.compose.animation.core.infiniteRepeatable(tween(700, easing = Motion.Ease), androidx.compose.animation.core.RepeatMode.Reverse)).value
    } else 1f
    StatusDot(true, modifier.graphicsLayer { alpha = pulse }, color = tone.color())
}

/**
 * A result in a help box as a pill: the [ToneDot] of [tone] and [label] (what was checked, e.g. the background GPU benchmark, or that
 * it is being checked). Display only, read as one text.
 */
@Composable
fun StatusPill(tone: StatusTone, label: String, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val shape = androidx.compose.foundation.shape.CircleShape
    Row(
        modifier.clearAndSetSemantics { contentDescription = label }
            .glassHalo(shape).clip(shape).glass(GlassRole.BADGE, colors.surface2, shape).border(1.px, colors.line, shape)
            .padding(horizontal = 16.px, vertical = 8.px),
        horizontalArrangement = Arrangement.spacedBy(10.px), verticalAlignment = Alignment.CenterVertically,
    ) {
        ToneDot(tone)
        BasicText(label, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 17.tpx))
    }
}

/** [tone]'s text colour on the theme's surfaces (a result sentence beside its [ToneDot]). */
@Composable @ReadOnlyComposable
fun StatusTone.color(): Color = LocalDelosColors.current.status.let {
    when (this) {
        StatusTone.OK -> it.ok
        StatusTone.WARN, StatusTone.BUSY -> it.warn
        StatusTone.BAD -> it.bad
    }
}
