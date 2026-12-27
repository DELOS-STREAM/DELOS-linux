package com.limelight.shell.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The desktop's dark / light mode, which the Auto theme follows ([com.limelight.shell.settings.AppearanceStore]). The host reads it and
 * tells it here ([update]). Until it does, or where the desktop has none, Settings does not offer Auto, and a stored one is dark.
 */
object SystemTheme {
    private val state = MutableStateFlow<Boolean?>(null)

    /** Whether the system is dark now; null where it has no mode to follow. */
    val dark: StateFlow<Boolean?> = state.asStateFlow()

    /**
     * Whether the system has a dark / light mode, so whether Auto is offered. Compose state, unlike on Android, where the application knows
     * it before any screen: a desktop may answer while Settings is open, and the row then offers Auto at once.
     */
    var available: Boolean by mutableStateOf(false)
        private set

    /** From the host, on one thread of its choice: the mode it found or that changed; null where there is none. */
    fun update(dark: Boolean?) {
        state.value = dark
        available = dark != null
    }
}

/** A desktop window has no system bars over it. */
@Suppress("UNUSED_PARAMETER")
@Composable
fun SystemBarIcons(dark: Boolean) = Unit
