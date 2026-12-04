package com.limelight.shell.screens

import androidx.compose.ui.input.pointer.PointerIcon
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage

/** A mouse pointer that shows nothing: a transparent one-pixel cursor (AWT has no null cursor). */
internal fun hiddenPointerIcon(): PointerIcon =
    PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "hidden"))
