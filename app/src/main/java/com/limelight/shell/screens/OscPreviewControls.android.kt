package com.limelight.shell.screens

import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.limelight.binding.input.OnScreenControls
import com.limelight.binding.input.geranos.GeranosControls
import com.limelight.binding.input.virtual_controller.VirtualController
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.side.ShellSide

/** The profile's on-screen controls in their own view, as a stream of the start screen's side has them, reacting to touch with nothing sent anywhere; the free layout's gear edits it. */
@Composable
internal fun OscPreviewControls(modifier: Modifier) {
    val context = LocalContext.current
    val layout = remember { FrameLayout(context) }
    val controller = remember {
        // No controller handler: the presses go nowhere
        val prefs = PreferenceConfiguration.readPreferences(context)
        val side = ShellSide.active.value
        val controls: OnScreenControls = if (prefs.geranos) GeranosControls(null, layout, context, prefs.geranosSettings, prefs.geranosHaptics, side, prefs.oscOpacity, null)
            else VirtualController(null, layout, context, side)
        controls.apply {
            refreshLayout()
            show()
        }
    }
    DisposableEffect(controller) { onDispose { controller.hide(false) } }
    AndroidView(factory = { layout }, modifier = modifier)
}
