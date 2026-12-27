package com.limelight.shell.platform

import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The system's dark / light mode, which the Auto theme follows on Android. The desktop does not read its own yet (the XDG settings portal's
 * `color-scheme`): Settings does not offer Auto, and a stored one is dark.
 */
object SystemTheme {
    /** Whether the system is dark now; null where it has no mode to follow. */
    val dark: StateFlow<Boolean?> = MutableStateFlow(null)

    /** Whether the system has a dark / light mode, so whether Auto is offered. */
    val available: Boolean get() = dark.value != null
}

/** A desktop window has no system bars over it. */
@Suppress("UNUSED_PARAMETER")
@Composable
fun SystemBarIcons(dark: Boolean) = Unit
