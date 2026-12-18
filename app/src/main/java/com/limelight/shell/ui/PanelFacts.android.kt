package com.limelight.shell.ui

import android.util.DisplayMetrics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

/**
 * Millimetres per dp on the panel of [context]'s display from its real size and dpi ([PanelSize.fromDpi]); null on a TV or where the
 * panel tells no believable size.
 */
@Suppress("DEPRECATION")
fun panelMmPerDp(context: android.content.Context): Float? {
    if (isTvDevice(context)) return null
    val display = (if (android.os.Build.VERSION.SDK_INT >= 30) runCatching { context.display }.getOrNull() else null)
        ?: context.getSystemService(android.view.WindowManager::class.java)?.defaultDisplay ?: return null
    val real = DisplayMetrics().also { display.getRealMetrics(it) }
    return PanelSize.fromDpi(real.widthPixels, real.heightPixels, real.xdpi, real.ydpi, real.density)
}

/** [panelMmPerDp] of the composition's display, read again when the window moves to another display or its density changes. */
@Composable
fun rememberPanelMmPerDp(): Float? {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration.densityDpi, configuration.screenWidthDp, configuration.screenHeightDp) { panelMmPerDp(context) }
}
