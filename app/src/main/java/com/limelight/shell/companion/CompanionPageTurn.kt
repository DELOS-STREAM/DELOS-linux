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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    private val Arrive = CubicBezierEasing(.2f, .85f, .25f, 1f)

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
