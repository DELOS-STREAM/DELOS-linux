package com.limelight.shell.screens

import androidx.compose.ui.input.pointer.PointerIcon
import com.limelight.shell.platform.Context

/** A horizontal scroll's step in pixels: the system's scaled horizontal scroll factor (a tilt-wheel notch; a trackpad sends fractions of it). */
internal fun horizontalScrollStep(context: Context): Float = android.view.ViewConfiguration.get(context).scaledHorizontalScrollFactor

/** A mouse pointer that shows nothing (the system's null pointer). */
internal fun hiddenPointerIcon(): PointerIcon = PointerIcon(android.view.PointerIcon.TYPE_NULL)
