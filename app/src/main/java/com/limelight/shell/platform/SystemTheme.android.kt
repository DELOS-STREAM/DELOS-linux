package com.limelight.shell.platform

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.limelight.shell.ui.isTvDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The system's dark / light mode, which the Auto theme follows ([com.limelight.shell.settings.AppearanceStore]). An Android TV or Google TV has
 * none to follow: its settings offer no such choice, and its configuration holds whatever its maker fixed (docs/SETTINGS.md).
 */
object SystemTheme {
    private val state = MutableStateFlow<Boolean?>(null)

    /** Whether the system is dark now; null where it has no mode to follow. */
    val dark: StateFlow<Boolean?> = state.asStateFlow()

    /** Whether the system has a dark / light mode, so whether Auto is offered. */
    val available: Boolean get() = dark.value != null

    /** From the application: at its start and with every change of its configuration, also while no window shows. */
    @JvmStatic
    fun update(context: Context, configuration: Configuration) {
        state.value = if (isTvDevice(context)) null
            else configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
}

/** The system bars' icons read on the theme that is shown ([dark]), not on the system's (split screen, a swipe from the edge). */
@Composable
fun SystemBarIcons(dark: Boolean) {
    val view = LocalView.current
    val window = (view.context as? Activity)?.window ?: return
    LaunchedEffect(window, dark) {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}
