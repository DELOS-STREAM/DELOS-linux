package com.limelight.shell.screens

import com.limelight.shell.platform.ShellKeys
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.limelight.shell.platform.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import com.limelight.R
import com.limelight.shell.Screen
import com.limelight.shell.settings.StreamMenuSettings
import com.limelight.shell.settingsSide
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.textResources
import com.limelight.shell.ui.tpx

/**
 * DELOS Geranos without a stream (Debug info → Preview on-screen controls): the profile's layout over a dark backdrop like a game,
 * every button and stick reacting to touch, nothing sent anywhere. The layout is that of the platform whose settings [screen] was opened from.
 */
@Composable
fun OscPreviewScreen(screen: Screen.OscPreview) {
    Box(
        Modifier.fillMaxSize().background(
            Brush.radialGradient(0f to Color(0xFF2A3446), 1f to Color(0xFF07090E), radius = 1600f),
        ),
    ) {
        BasicText(
            stringResource(R.string.settings_osc_preview_note, StreamMenuSettings.buttonName(textResources(), ShellKeys.KEYCODE_BUTTON_B)),
            style = TextStyle(color = Color.White.copy(alpha = .45f), fontFamily = Figtree, fontSize = 20.tpx, textAlign = TextAlign.Center),
            modifier = Modifier.align(BiasAlignment(0f, -.4f)),
        )
        OscPreviewControls(settingsBehind(screen), Modifier.fillMaxSize())
    }
}

/** The settings a player came to [screen] from, through whatever stands between; the PC's where there are none. */
internal fun settingsBehind(screen: Screen): Screen = generateSequence(screen) { it.back }.firstOrNull { it.settingsSide != null } ?: Screen.Settings
