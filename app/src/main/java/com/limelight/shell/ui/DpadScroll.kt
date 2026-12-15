package com.limelight.shell.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch

/** How far one D-pad ↑ / ↓ press moves a [dpadScroll] area, in stage px. */
const val DPAD_SCROLL_STEP = 130f

/**
 * D-pad ↑ / ↓ scroll [scroll] smoothly by [step] stage px while the focus stays where it is (no focus stop, no plate on the
 * content); a held key repeats. A press the content cannot scroll further passes on to the focus. Reduced motion jumps.
 */
@Composable
fun Modifier.dpadScroll(scroll: ScrollState, step: Float = DPAD_SCROLL_STEP): Modifier {
    val scope = rememberCoroutineScope()
    val reduced = LocalReducedMotion.current
    val k = LocalStage.current.dpPerPx * LocalDensity.current.density
    return onPreviewKeyEvent { event ->
        val direction = when (event.key) {
            Key.DirectionDown -> 1
            Key.DirectionUp -> -1
            else -> 0
        }
        val canScroll = if (direction > 0) scroll.canScrollForward else scroll.canScrollBackward
        if (direction == 0 || !canScroll) return@onPreviewKeyEvent false
        if (event.type == KeyEventType.KeyDown) scope.launch {
            val by = direction * step * k
            if (reduced) scroll.scrollBy(by) else scroll.animateScrollBy(by)
        }
        true
    }
}
