// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import com.limelight.binding.input.virtual_controller.OscTouch
import com.limelight.binding.input.virtual_controller.VirtualController
import com.limelight.binding.input.virtual_controller.VirtualControllerElement

/**
 * The stream's on-screen controls over the picture (Android: the VirtualController's views in DelosStreamActivity's root frame): each
 * shown element at its place and size in the overlay's pixels, drawn by the element, the gear at the corner. The overlay lays the
 * controls out on its size. Touch only: a finger on an element is the element's (Android's views take the touches over them, one finger
 * per element), and passes the stream menu's swipe up ([swipe], DelosStreamActivity.dispatchTouchEvent asks it before the views) first;
 * a finger elsewhere and the mouse reach the picture under it.
 */
@Composable
internal fun VirtualControllerOverlay(controller: VirtualController, swipe: (StreamTouchSwipe.Kind, Float, Float) -> Boolean) {
    controller.style.measurer = rememberTextMeasurer()
    Box(Modifier.fillMaxSize().onSizeChanged { controller.layOut(it.width, it.height) }) {
        for (element in controller.elements) {
            if (element.visible) key(element) { ElementNode(element, swipe) }
        }
        val gear = controller.configureButton
        if (gear.visible) {
            Spacer(Modifier
                .offset { IntOffset(gear.left, gear.top) }
                .pixelSize({ gear.size }, { gear.size })
                .pointerInput(gear) { tap(gear.size, gear::onClick) }
                .drawBehind { controller.style.drawGear(this, GEAR_ALPHA) })
        }
    }
}

@Composable
private fun ElementNode(element: VirtualControllerElement, swipe: (StreamTouchSwipe.Kind, Float, Float) -> Boolean) {
    Spacer(Modifier
        .offset { IntOffset(element.left, element.top) }
        .pixelSize({ element.width }, { element.height })
        .pointerInput(element) { finger(element, swipe) }
        .drawBehind {
            // Read so that the element's invalidate() draws it again
            element.drawVersion
            element.draw(this)
        })
}

/** Exactly [width] × [height] pixels, read while laying out, so the layout editor's resize lays it out again. */
private fun Modifier.pixelSize(width: () -> Int, height: () -> Int) = layout { measurable, _ ->
    val w = width().coerceAtLeast(0)
    val h = height().coerceAtLeast(0)
    val placeable = measurable.measure(Constraints.fixed(w, h))
    layout(w, h) { placeable.place(0, 0) }
}

/**
 * The element's finger: its first touch pointer, as Android's VirtualControllerElement ignores secondary touches, turned into the
 * element's touch events in its own pixels. Each event goes to the stream menu's swipe first; what the swipe takes the element does not
 * get (a press the element already had is cancelled).
 */
private suspend fun PointerInputScope.finger(element: VirtualControllerElement, swipe: (StreamTouchSwipe.Kind, Float, Float) -> Boolean) =
    awaitPointerEventScope {
        var finger: PointerId? = null
        var taken = false
        while (true) {
            val event = awaitPointerEvent()
            for (change in event.changes) {
                if (change.type != PointerType.Touch) continue
                val down = change.pressed && !change.previousPressed
                val up = !change.pressed && change.previousPressed
                if (down && finger == null) {
                    finger = change.id
                    taken = false
                }
                if (change.id != finger || (!down && !up && change.position == change.previousPosition)) {
                    change.consume()
                    continue
                }
                val kind = if (down) StreamTouchSwipe.Kind.PRESS else if (up) StreamTouchSwipe.Kind.RELEASE else StreamTouchSwipe.Kind.MOVE
                val action = if (down) OscTouch.ACTION_DOWN else if (up) OscTouch.ACTION_UP else OscTouch.ACTION_MOVE
                val id = change.id.value.toInt()
                if (swipe(kind, element.left + change.position.x, element.top + change.position.y)) {
                    if (!taken && !down) element.onTouchEvent(OscTouch(OscTouch.ACTION_CANCEL, change.position.x, change.position.y, id, change.uptimeMillis))
                    taken = true
                } else if (!taken) {
                    element.onTouchEvent(OscTouch(action, change.position.x, change.position.y, id, change.uptimeMillis))
                }
                if (up) finger = null
                change.consume()
            }
        }
    }

/** Android's Button click: a touch that went down on it and up on it. */
private suspend fun PointerInputScope.tap(size: Int, onClick: () -> Unit) = awaitPointerEventScope {
    var finger: PointerId? = null
    while (true) {
        val event = awaitPointerEvent()
        for (change in event.changes) {
            if (change.type != PointerType.Touch) continue
            if (change.pressed && !change.previousPressed && finger == null) finger = change.id
            if (change.id == finger && !change.pressed) {
                finger = null
                val p = change.position
                if (p.x >= 0 && p.y >= 0 && p.x <= size && p.y <= size) onClick()
            }
            change.consume()
        }
    }
}

/** Android: buttonConfigure.setAlpha(0.25f). */
private const val GEAR_ALPHA = .25f
