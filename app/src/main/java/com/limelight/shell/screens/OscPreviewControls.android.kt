package com.limelight.shell.screens

import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.limelight.binding.input.geranos.GeranosControls
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.ps.PsPrefs
import com.limelight.shell.Screen
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.settingsSide
import com.limelight.shell.side.PlatformSide
import com.limelight.xbox.XboxPrefs

/** The touch controls of [settings] in their own view, as a stream with them has them, reacting to touch with nothing sent anywhere. */
@Composable
internal fun OscPreviewControls(settings: Screen, modifier: Modifier) {
    val context = LocalContext.current
    val layout = remember { FrameLayout(context) }
    val controls = remember {
        // No controller handler: the presses go nowhere
        val prefs = PreferenceConfiguration.readPreferences(context, when (settings) {
            is Screen.PsSettings -> PsPrefs.prefs(context, settings.ps5)
            is Screen.XboxSettings -> XboxPrefs.prefs(context)
            else -> null
        })
        GeranosControls(null, layout, context, prefs.geranosSettings, prefs.geranosHaptics, settings.settingsSide ?: PlatformSide.PC, prefs.geranosOpacity, null).apply {
            refreshLayout()
            show()
        }
    }
    DisposableEffect(controls) { onDispose { controls.hide(false) } }
    AndroidView(factory = { layout }, modifier = modifier)
}
