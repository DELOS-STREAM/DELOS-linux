package com.limelight.shell.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The window's own buttons (minimise, full screen, close) in the status bar: DELOS draws its window frame on the desktop
 * (DELOS for Linux's WindowChrome provides them), on the side where the system puts window buttons ([atStart]: before the
 * back button and the brand, as KDE or GNOME set to the left and macOS; else after the clock). Null on Android, where the
 * system owns the window: nothing changes there.
 */
class WindowControls(val atStart: Boolean, val content: @Composable () -> Unit)

val LocalWindowControls = staticCompositionLocalOf<WindowControls?> { null }
