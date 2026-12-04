// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import androidx.compose.ui.platform.ViewConfiguration

/**
 * Android's thresholds for a finger (ViewConfiguration of Android 12 and later) in place of Compose for Desktop's, so a touch on the
 * Linux shell turns into a tap, a drag, a fling or a long press where it does on Android: the drag starts after 8 dp, not 18 dp; a long
 * press after 400 ms, not 500 ms; a fling needs 50 dp/s and goes up to 8000 dp/s. Everything else is [base]'s. [density] is the
 * window's pixels per dp.
 */
internal class AndroidTouchConfiguration(private val base: ViewConfiguration, private val density: Float) : ViewConfiguration by base {
    override val touchSlop: Float get() = TOUCH_SLOP_DP * density
    override val longPressTimeoutMillis: Long get() = LONG_PRESS_TIMEOUT_MS
    override val minimumFlingVelocity: Float get() = MIN_FLING_DP * density
    override val maximumFlingVelocity: Float get() = MAX_FLING_DP * density

    companion object {
        const val TOUCH_SLOP_DP = 8f
        const val LONG_PRESS_TIMEOUT_MS = 400L
        const val MIN_FLING_DP = 50f
        const val MAX_FLING_DP = 8000f
    }
}
