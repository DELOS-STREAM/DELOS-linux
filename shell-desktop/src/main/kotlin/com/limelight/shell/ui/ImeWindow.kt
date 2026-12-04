package com.limelight.shell.ui

import androidx.compose.runtime.Composable

/**
 * The window an on-screen keyboard covers. A desktop has no on-screen keyboard that covers the window ([rememberImeWindow] is
 * null), so nothing is ever moved above one and none of these is made.
 */
internal class ImeWindow private constructor() {
    /** Never called: no window is measured on the desktop. The reading of a window nothing covers. */
    fun read(): ImeWindowReading = ImeWindowReading(0, 0, 0, 0, false)

    fun softInputText(): String = "softInput=-"
}

/** No on-screen keyboard on the desktop: no window to measure, so [ImeAvoidance] shifts nothing. */
@Composable
internal fun rememberImeWindow(@Suppress("UNUSED_PARAMETER") onLayout: () -> Unit): ImeWindow? = null
