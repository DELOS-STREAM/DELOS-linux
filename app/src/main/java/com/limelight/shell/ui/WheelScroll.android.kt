package com.limelight.shell.ui

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.ui.Modifier

/**
 * Smooth mouse-wheel scrolling is the desktop's (shell-desktop `WheelScroll.kt`, a spring per wheel notch); Android leaves the
 * wheel to the platform, so every scroll container's hook is nothing here.
 */
@Suppress("UnusedReceiverParameter", "UNUSED_PARAMETER")
fun Modifier.smoothWheelScrolling(state: ScrollableState, vertical: Boolean = true): Modifier = this
