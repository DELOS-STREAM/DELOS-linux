package com.limelight.shell.ui

import androidx.compose.runtime.Composable

/**
 * The window the system's on-screen keyboard covers. A desktop has none, and the DELOS keyboard carries the field it types into itself
 * (keyboard/TextEntry.kt), so nothing has to move above it: [rememberImeWindow] is always null.
 */
internal class ImeWindow private constructor() {
    fun read(): ImeWindowReading = error("no on-screen keyboard window on a desktop") // l10n-ignore
    fun softInputText(): String = ""
}

@Composable
internal fun rememberImeWindow(@Suppress("UNUSED_PARAMETER") onLayout: () -> Unit): ImeWindow? = null
