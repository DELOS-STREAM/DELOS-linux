package com.limelight.shell.ui

import androidx.compose.ui.input.pointer.PointerEvent

/**
 * The desktop twin of `WheelDevice.android.kt`: X11, XWayland and Wayland do not say which device scrolls, so every scroll may be a
 * wheel notch and the shared whole-notch rule ([WheelScroller.notch]) tells a touchpad's apart.
 */
@Suppress("UnusedReceiverParameter")
internal fun PointerEvent.fromWheelDevice(): Boolean = true
