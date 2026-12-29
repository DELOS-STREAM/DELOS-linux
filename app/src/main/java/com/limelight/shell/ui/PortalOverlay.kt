package com.limelight.shell.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import com.limelight.shell.platform.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.limelight.R
import com.limelight.shell.Portal
import com.limelight.shell.StreamExit
import dev.chrisbanes.haze.HazeState

/** The pulses of the portal (`#portal .p-ring`): four rings 0.35 s apart, every 2.2 s. */
private const val RIPPLE_PERIOD = 2.2f
private const val RIPPLE_GAP = .35f
/** The DELOS mark's size in the orb, stage px (the icon glyph's 100). */
internal const val ORB_MARK = 100f

/**
 * The portal into a PC (`#portal`): the screen behind blurs ([haze]; over the stream the system blurs it
 * instead, or it is only dimmed where that is not available: [dim]), rings ripple out from an orb with the PC's icon, its name and state below. When [burst]
 * it flashes open and the orb flies at the viewer. It holds the focus and takes every touch while shown, so nothing underneath
 * reacts; only B (cancel) passes through. A [Portal.cancellable] portal shows a Cancel pill that runs [onCancel], the same as B, while a
 * finger, a mouse or a keyboard is the input ([InputKindVisibility]; a controller has B). [veil] false leaves out the radial darkening
 * over what is behind (DELOS for Linux's PSN sign-in loader stands on the PlayStation background itself, sharp, owner 2026-12-13).
 * [brand] puts the DELOS mark (LogoMark) in the orb instead of [Portal.icon] (that loader: no PlayStation logo there, owner 2026-12-13).
 */
@Composable
fun PortalOverlay(portal: Portal?, burst: Boolean, haze: HazeState?, reducedMotion: Boolean, dim: Boolean = false, veil: Boolean = true, brand: Boolean = false, onCancel: (() -> Unit)? = null) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val last = remember { arrayOfNulls<Portal>(1) }
    if (portal != null) last[0] = portal
    // An arriving burst is there at once: the window it comes in with fades in already
    AnimatedVisibility(portal != null, enter = fadeIn(tween(if (portal?.arriving == true) 400 else 300)), exit = fadeOut(tween(300))) {
        val p = last[0] ?: return@AnimatedVisibility
        val flash = remember(p.id) { Animatable(0f) }
        LaunchedEffect(burst) {
            if (!burst) flash.snapTo(0f)
            else flash.animateTo(1f, tween(900, easing = EaseOut))
        }
        // .core: scale(1.6) and fade out over .8 / .6 s when it bursts
        val coreScale by animateFloatAsState(if (burst) 1.6f else 1f, tween(800, easing = EaseOut), label = "portalCore")
        val coreAlpha by animateFloatAsState(if (burst) 0f else 1f, tween(600), label = "portalCoreAlpha")
        val trap = remember { FocusRequester() }
        LaunchedEffect(p.id) { runCatching { trap.requestFocus() } }
        val cancel by rememberUpdatedState(onCancel)
        val canCancel = p.cancellable && onCancel != null
        // A TV shows its one loader (TvLoader) instead of the orb, the rings and the burst (owner, 2026-11-30; docs/gui/PERFORMANCE.md)
        if (rememberTv()) {
            TvLoader(
                p.icon, p.label, p.sub, detail = null, reducedMotion = reducedMotion, brand = brand,
                modifier = Modifier.focusRequester(trap).focusable().onPreviewKeyEvent { it.key != Key.Back && it.key != Key.ButtonB }.consumeAllTouches(),
                onCancel = if (canCancel) { { cancel?.invoke() } } else null,
            )
            return@AnimatedVisibility
        }
        val start = remember(p.id) { System.nanoTime() }
        val clock = rememberLaunchClock(start)
        Box(
            Modifier
                .fillMaxSize()
                .then(if (haze != null) Modifier.backdropBlur(haze, 22f, Color.Transparent) else Modifier)
                .then(if (dim) Modifier.background(colors.bg.copy(alpha = .45f)) else Modifier)
                .drawBehind {
                    // radial-gradient(bg 25 % at the center → bg 70 % at 75 %)
                    if (veil) drawRect(
                        Brush.radialGradient(
                            0f to colors.bg.copy(alpha = .25f), .75f to colors.bg.copy(alpha = .7f),
                            center = center, radius = size.maxDimension / 2f,
                        )
                    )
                }
                .focusRequester(trap)
                .focusable()
                .onPreviewKeyEvent { it.key != Key.Back && it.key != Key.ButtonB }
                // Every touch stops here: nothing underneath may react while the portal waits
                .pointerInput(p.id) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false).consume()
                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (!reducedMotion) {
                Canvas(Modifier.fillMaxSize()) {
                    val k = stage.dpPerPx * density
                    val t = clock()
                    for (i in 0 until 4) {
                        val local = t - i * RIPPLE_GAP
                        if (local < 0f) continue
                        val u = (local % RIPPLE_PERIOD) / RIPPLE_PERIOD
                        // @keyframes ripple: scale .35 → 3.4 of a 300 px ring, opacity 0 → 1 (25 %) → 0
                        val alpha = if (u < .25f) EaseOut.transform(u / .25f) else 1f - EaseOut.transform((u - .25f) / .75f)
                        val radius = 150f * k * (.35f + 3.05f * EaseOut.transform(u))
                        val halo = 36f * k
                        val outer = radius + halo
                        drawCircle(
                            // Never three or four intervals (blockSafeStops): the glow came out in blocks on some Vulkan drivers
                            Brush.radialGradient(
                                *blockSafeStops(0f to Color.Transparent, ((radius - halo) / outer).coerceAtLeast(0f) to Color.Transparent,
                                    radius / outer to colors.glow, 1f to Color.Transparent),
                                center = center, radius = outer,
                            ),
                            radius = outer, center = center, alpha = alpha,
                        )
                        drawCircle(when (i) { 1 -> colors.accent2; 3 -> colors.accent3; else -> colors.accent }, radius = radius, center = center, style = Stroke(3f * k), alpha = alpha)
                    }
                    // .flash: accent → accent-2 → transparent, scale .5 → 16 while fading out
                    val f = flash.value
                    if (f > 0f && f < 1f) {
                        val r = 100f * k * (.5f + 15.5f * f)
                        drawCircle(
                            Brush.radialGradient(*blockSafeStops(0f to colors.accent, .45f to colors.gradientEnd, .7f to Color.Transparent),
                                center = center, radius = r),
                            radius = r, center = center, alpha = 1f - f,
                        )
                    }
                }
            }
            Column(
                Modifier.graphicsLayer {
                    scaleX = coreScale
                    scaleY = coreScale
                    alpha = coreAlpha
                    // Fading through an offscreen layer would cut the orb's glow, which reaches 80 dp past the column,
                    // at the layer's square bounds during the burst; modulating each draw's alpha keeps it round
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(220.px)
                        .drawBehind {
                            // box-shadow: 0 0 90px -10px glow
                            val k = stage.dpPerPx * density
                            drawCircle(
                                Brush.radialGradient(0f to colors.glow, 1f to Color.Transparent, center = center, radius = size.minDimension / 2f + 80f * k),
                                radius = size.minDimension / 2f + 80f * k,
                            )
                        }
                        .clip(CircleShape)
                        .drawBehind {
                            drawRect(cssRadialCircle(Offset(size.width * .4f, size.height * .35f), size, 0f to colors.surface3, 1f to colors.bg2))
                        }
                        .border(2.px, colors.line, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (brand) LogoMark(ORB_MARK) else Symbol(p.icon, 100.tpx, colors.accentText, filled = true)
                }
                Spacer(Modifier.height(30.px))
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.px)) {
                    BasicText(p.label, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 36.tpx, textAlign = TextAlign.Center))
                    BasicText(p.sub, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 24.tpx, textAlign = TextAlign.Center))
                }
                // Its gap goes with it, so the column glides when it comes and goes
                InputKindVisibility(InputKindRule.WITHOUT_CONTROLLER, visible = canCancel && !burst, before = 30.px, collapse = Orientation.Vertical) {
                    PillButton(stringResource(R.string.common_cancel), Symbols.CLOSE, onClick = { cancel?.invoke() }, clickCue = null)
                }
            }
        }
    }
}
