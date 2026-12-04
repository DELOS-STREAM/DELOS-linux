package com.limelight.shell.platform

import java.awt.GraphicsEnvironment
import java.awt.Toolkit

/**
 * Android's ViewConfiguration on the desktop: the wheel's step is Android's default scroll factor (64 dp) at the
 * screen's scale (96 dpi is 1x), what one notch scrolls there.
 */
class ViewConfiguration private constructor(private val scale: Float) {
    val scaledVerticalScrollFactor: Float get() = 64f * scale
    val scaledHorizontalScrollFactor: Float get() = 64f * scale

    companion object {
        @JvmStatic fun get(@Suppress("UNUSED_PARAMETER") context: Context): ViewConfiguration = ViewConfiguration(
            if (GraphicsEnvironment.isHeadless()) 1f else Toolkit.getDefaultToolkit().screenResolution / 96f,
        )
    }
}
