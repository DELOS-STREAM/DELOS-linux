package com.limelight.shell.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.limelight.binding.input.geranos.GeranosControls
import com.limelight.binding.input.geranos.fingers
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.ps.PsPrefs
import com.limelight.shell.Screen
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.settingsSide
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.xbox.XBOX_BUILT
import com.limelight.xbox.XboxPrefs

/** The touch controls of [settings], as a stream with them has them, reacting to touch with nothing sent anywhere (OscPreviewControls.android.kt's twin). */
@Composable
internal fun OscPreviewControls(settings: Screen, modifier: Modifier) {
    val context = LocalContext.current
    val controls = remember {
        val prefs = PreferenceConfiguration.readPreferences(context, when (settings) {
            is Screen.PsSettings -> PsPrefs.prefs(context, settings.ps5)
            is Screen.XboxSettings -> if (XBOX_BUILT) XboxPrefs.prefs(context) else null
            else -> null
        })
        GeranosControls(null, context, prefs.geranosSettings, settings.settingsSide ?: PlatformSide.PC, prefs.geranosOpacity, null).apply { show() }
    }
    DisposableEffect(controls) { onDispose { controls.hide() } }
    Box(modifier.fingers(controls)) { controls.Picture() }
}
