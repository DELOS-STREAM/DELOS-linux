package com.limelight.shell.ui

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType

/**
 * A vertical drag of a finger (or a pen) alone: the gestures that belong to touch, such as swiping a cover up into its game
 * info. A mouse's or a trackpad pointer's drag reports nothing, and a wheel or a trackpad's scroll is no drag at all.
 * [onVerticalDrag] has the change and its distance (pixels, down positive) as with detectVerticalDragGestures.
 */
suspend fun PointerInputScope.detectTouchVerticalDrag(
    onDragStart: () -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onVerticalDrag: (PointerInputChange, Float) -> Unit,
) {
    var started = false
    detectVerticalDragGestures(
        onDragStart = { started = false },
        onDragEnd = { if (started) onDragEnd() },
        onDragCancel = { if (started) onDragCancel() },
    ) { change, amount ->
        if (change.type != PointerType.Touch && change.type != PointerType.Stylus) return@detectVerticalDragGestures
        if (!started) {
            started = true
            onDragStart()
        }
        onVerticalDrag(change, amount)
    }
}
