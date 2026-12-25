package com.limelight.shell.companion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.limelight.shell.ui.EffectPace
import com.limelight.shell.ui.LocalReducedMotion

/**
 * How one page of the Companion Screen gives way to the next (owner, 2026-12-23): the old one shrinks a little, drifts aside and is gone into the
 * dark; the new one comes out of the dark, grows to its size and drifts in from the side it lies on. The drift stays inside what the smaller scale leaves
 * free at the panel's edge ([DRIFT_IN] and [DRIFT_OUT] of the width against [FROM] and [TO]), so nothing is ever cut there and the edge of a black panel is
 * never seen. Never a slide from the edge.
 */
internal object CompanionPageTurn {
    const val OUT_MS = 150
    const val IN_MS = 400
    const val IN_DELAY_MS = 70

    /** The scale the new page starts at and the old one ends at. */
    const val FROM = .9f
    const val TO = .94f

    /** The drift, as a share of the page's width. */
    const val DRIFT_IN = 56f / 1240f
    const val DRIFT_OUT = 34f / 1240f

    private val Leave = CubicBezierEasing(.4f, 0f, 1f, 1f)
    val Arrive = CubicBezierEasing(.2f, .85f, .25f, 1f)

    /** What turns: a page of another key; the games Home's focus passes are one page whose content changes. */
    fun keyOf(page: CompanionPage): String = if (page is GamePage) GAME else page.key

    private const val GAME = "game"

    /** [direction]: 1 the new page lies to the right, -1 to the left, 0 it takes the old one's place (a page of its own, a sheet). */
    fun transform(direction: Int, reduced: Boolean): ContentTransform {
        if (reduced) return ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
        val enter = fadeIn(tween(IN_MS * 55 / 100, IN_DELAY_MS, Arrive)) + scaleIn(tween(IN_MS, IN_DELAY_MS, Arrive), FROM) +
            slideInHorizontally(tween(IN_MS, IN_DELAY_MS, Arrive)) { (it * DRIFT_IN * direction).toInt() }
        val exit = fadeOut(tween(OUT_MS, easing = Leave)) + scaleOut(tween(OUT_MS, easing = Leave), TO) +
            slideOutHorizontally(tween(OUT_MS, easing = Leave)) { (-it * DRIFT_OUT * direction).toInt() }
        return ContentTransform(enter, exit, sizeTransform = null)
    }
}

/** Shows the page [target]; a change turns it ([CompanionPageTurn]), [direction] tells to which side from the old and the new one. */
@Composable
internal fun <T> CompanionPages(target: T, modifier: Modifier = Modifier, direction: (from: T, to: T) -> Int = { _, _ -> 0 }, content: @Composable (T) -> Unit) {
    val reduced = LocalReducedMotion.current
    AnimatedContent(
        target, modifier, contentAlignment = Alignment.Center, label = "companionPage",
        transitionSpec = { CompanionPageTurn.transform(direction(initialState, targetState), reduced) },
    ) { content(it) }
}

/**
 * How the next game's texts arrive on the companion (owner, 2026-12-25): they come from the side the game lies on ([order] grows to the
 * right), a little smaller and out of the dark, and settle, as a page does ([CompanionPageTurn]); nothing leaves, the buttons stand still.
 * Drawn at the effects' step, not in every frame: one thread draws both displays (issue #329).
 */
@Composable
internal fun CompanionArrive(key: Any, order: Int, modifier: Modifier, content: @Composable () -> Unit) {
    val reduced = LocalReducedMotion.current
    val last = remember { arrayOf(key, order) }
    val side = remember(key) { order.compareTo(last[1] as Int).also { last[1] = order } }
    // The page's first game is there with the page
    val at = remember(key) { mutableFloatStateOf(if (reduced || last[0] == key) 1f else 0f).also { last[0] = key } }
    LaunchedEffect(key) {
        if (at.floatValue >= 1f) return@LaunchedEffect
        val start = withFrameNanos { it }
        var drawn = start
        while (at.floatValue < 1f) withFrameNanos { now ->
            if (now - drawn >= EffectPace.STEP_NANOS) {
                drawn = now
                at.floatValue = ((now - start) / 1e6f / CompanionArrival.MS).coerceAtMost(1f)
            }
        }
    }
    Box(modifier.graphicsLayer {
        val look = CompanionArrival.at(at.floatValue, side)
        alpha = look.alpha
        scaleX = look.scale
        scaleY = look.scale
        translationX = look.shift * size.width
    }) { content() }
}

/** The arrival's look at each moment ([CompanionArrive]); [Look.shift] is a share of the width, always inside what the smaller scale leaves free. */
internal object CompanionArrival {
    const val MS = 280f
    private const val DARK = .2f

    class Look(val alpha: Float, val scale: Float, val shift: Float)

    fun at(t: Float, side: Int): Look {
        val p = CompanionPageTurn.Arrive.transform(t)
        return Look(DARK + (1f - DARK) * (p * 1.4f).coerceAtMost(1f), CompanionPageTurn.FROM + (1f - CompanionPageTurn.FROM) * p, CompanionPageTurn.DRIFT_IN * side * (1f - p))
    }
}
