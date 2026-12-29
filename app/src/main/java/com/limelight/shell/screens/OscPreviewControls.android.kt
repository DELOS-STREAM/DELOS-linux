package com.limelight.shell.screens

import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.limelight.binding.input.geranos.GeranosControls
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.side.ShellSide

/** The profile's touch controls in their own view, as a stream of the start screen's side has them, reacting to touch with nothing sent anywhere. */
@Composable
internal fun OscPreviewControls(modifier: Modifier) {
    val context = LocalContext.current
    val layout = remember { FrameLayout(context) }
    val controls = remember {
        // No controller handler: the presses go nowhere
        val prefs = PreferenceConfiguration.readPreferences(context)
        GeranosControls(null, layout, context, prefs.geranosSettings, prefs.geranosHaptics, ShellSide.active.value, prefs.geranosOpacity, null).apply {
            refreshLayout()
            show()
        }
    }
    DisposableEffect(controls) { onDispose { controls.hide(false) } }
    AndroidView(factory = { layout }, modifier = modifier)
}
