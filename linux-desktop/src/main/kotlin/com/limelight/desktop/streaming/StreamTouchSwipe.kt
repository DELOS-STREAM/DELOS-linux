// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.shell.StreamMenuSwipe
import com.limelight.shell.StreamMenuSwipeGesture
import kotlin.math.roundToInt

/**
 * The swipe up that opens the stream menu (StreamMenu.android.kt onTouch): the touch screen's fingers over the stream as Compose
 * gives them, turned into Android's touch actions for the shared [StreamMenuSwipeGesture]. A window has no system gesture inset on
 * Linux, so the dead strip above the bottom edge is the flat [StreamMenuSwipe.MIN_DEAD_EDGE_DP].
 */
internal class StreamTouchSwipe {
    enum class Kind { PRESS, MOVE, RELEASE }

    private val gesture = StreamMenuSwipeGesture()

    /**
     * A finger went down, moved or came up at ([x], [y]) of a [height] pixel high stream; [fingersDown] is how many fingers are down
     * after it, [density] the window's pixels per dp. [beside]: what the touch controls say of the first finger's place; null without them.
     */
    fun onTouch(kind: Kind, fingersDown: Int, x: Float, y: Float, height: Int, density: Float, beside: Boolean? = null): StreamMenuSwipeGesture.Decision =
        when (kind) {
            // ACTION_DOWN / ACTION_POINTER_DOWN
            Kind.PRESS -> if (fingersDown <= 1) {
                gesture.down(beside ?: StreamMenuSwipe.starts(StreamMenuSwipe.zone(height, 0, deadEdge(density).roundToInt()), y), x, y)
            } else gesture.additionalPointer()
            Kind.MOVE -> gesture.move(x, y, height)
            // ACTION_POINTER_UP / ACTION_UP
            Kind.RELEASE -> if (fingersDown > 0) gesture.additionalPointer() else gesture.end()
        }

    companion object {
        /** The strip above the bottom edge where no swipe begins, window pixels. */
        fun deadEdge(density: Float): Float = StreamMenuSwipe.MIN_DEAD_EDGE_DP * density
    }
}
