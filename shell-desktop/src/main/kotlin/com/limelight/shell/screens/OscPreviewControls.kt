package com.limelight.shell.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.limelight.binding.input.geranos.GeranosControls
import com.limelight.binding.input.geranos.fingers
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.side.ShellSide

/** The profile's touch controls, as a stream of the start screen's side has them, reacting to touch with nothing sent anywhere (OscPreviewControls.android.kt's twin). */
@Composable
internal fun OscPreviewControls(modifier: Modifier) {
    val context = LocalContext.current
    val controls = remember {
        val prefs = PreferenceConfiguration.readPreferences(context)
        GeranosControls(null, context, prefs.geranosSettings, ShellSide.active.value, prefs.geranosOpacity, null).apply { show() }
    }
    DisposableEffect(controls) { onDispose { controls.remove() } }
    Box(modifier.fingers(controls)) { controls.Picture() }
}
