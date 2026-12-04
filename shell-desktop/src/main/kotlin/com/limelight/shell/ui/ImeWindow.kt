package com.limelight.shell.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntSize
import com.limelight.shell.keyboard.LocalTextKeyboard
import com.limelight.shell.keyboard.TextKeyboard

/**
 * The window the on-screen keyboard covers. A desktop has no system on-screen keyboard; the keyboard that covers the window is the
 * Delos keyboard of the shell's text fields ([TextKeyboard]), docked to the bottom, so its height is the inset and its being open the
 * visible flag Android's root window insets give ([ImeAvoidance] moves the field above it the same way).
 */
internal class ImeWindow(private val keyboard: TextKeyboard, private val windowSize: () -> IntSize) {
    fun read(): ImeWindowReading {
        val size = windowSize()
        val open = keyboard.open
        return ImeWindowReading(
            windowHeight = size.height,
            windowWidth = size.width,
            visibleBottom = size.height,
            insetBottom = if (open) keyboard.heightPx.coerceAtMost(size.height) else 0,
            insetVisible = open,
        )
    }

    fun softInputText(): String = "softInput=delos-keyboard"
}

/** The window of the shell's text keyboard; null where none is provided ([LocalTextKeyboard]), so [ImeAvoidance] shifts nothing. */
@Composable
internal fun rememberImeWindow(@Suppress("UNUSED_PARAMETER") onLayout: () -> Unit): ImeWindow? {
    val keyboard = LocalTextKeyboard.current ?: return null
    val info = LocalWindowInfo.current
    return remember(keyboard, info) { ImeWindow(keyboard) { info.containerSize } }
}
