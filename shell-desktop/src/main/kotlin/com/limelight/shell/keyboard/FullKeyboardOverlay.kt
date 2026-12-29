package com.limelight.shell.keyboard

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import com.limelight.shell.StreamSession
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.side.streamSide
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.NoSystemSounds
import com.limelight.shell.ui.overVideoColors
import com.limelight.shell.ui.systemAccentHue

/**
 * The Delos keyboard over a desktop window (Android: FullKeyboardView.createFullKeyboardView, the view docked to the bottom of the stream's
 * layout): the colours of the [stream]'s platform, the profile's motion settings, then [FullKeyboard] at the bottom of the window, as wide as the window. The keys take
 * fingers and the mouse; the pad reaches [FullKeyboardState] through its host. [onHeight] hears how tall it is on screen (0 while hidden).
 */
@Composable
fun FullKeyboardOverlay(stream: StreamSession, state: FullKeyboardState, onHeight: (Int) -> Unit = {}) {
    val appearance = remember(stream) { AppearanceStore { ProfileStore.currentSettings(stream) } }.appearance.value
    val colors = remember(appearance) { overVideoColors(appearance, systemAccentHue(stream), stream.intent.streamSide()) }
    NoSystemSounds()
    CompositionLocalProvider(LocalDelosColors provides colors, LocalReducedMotion provides appearance.reducedMotion, com.limelight.shell.ui.LocalEdgeBlur provides appearance.edgeBlur.sigma) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.fillMaxWidth()) { FullKeyboard(state) }
        }
    }
}
