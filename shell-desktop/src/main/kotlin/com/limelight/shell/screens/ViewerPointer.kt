package com.limelight.shell.screens

import androidx.compose.ui.input.pointer.PointerIcon
import com.limelight.shell.platform.Context
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage

/**
 * A horizontal scroll's step in pixels: Android's default scroll factor (64 dp) at the screen's scale (96 dpi is 1×), which is what
 * one notch of a wheel scrolls there.
 */
internal fun horizontalScrollStep(@Suppress("UNUSED_PARAMETER") context: Context): Float =
    64f * Toolkit.getDefaultToolkit().screenResolution / 96f

/** A mouse pointer that shows nothing: a transparent one-pixel cursor (AWT has no null cursor). */
internal fun hiddenPointerIcon(): PointerIcon =
    PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "hidden"))
