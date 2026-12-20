package com.limelight.shell.ui

import android.view.InputDevice
import androidx.compose.ui.input.pointer.PointerEvent

/**
 * Android: only a mouse's scroll can be a wheel notch of [smoothWheelScrolling] (owner, 2026-12-20). Android says which device
 * scrolls, so a touchpad (`SOURCE_TOUCHPAD`), a rotary encoder or anything else keeps the platform's own scrolling; within a mouse's
 * scrolls the shared whole-notch rule ([WheelScroller.notch]) still leaves a high-resolution wheel's fractions to the platform.
 */
internal fun PointerEvent.fromWheelDevice(): Boolean {
    val motion = motionEvent ?: return false
    return motion.isFromSource(InputDevice.SOURCE_MOUSE) && !motion.isFromSource(InputDevice.SOURCE_TOUCHPAD)
}
