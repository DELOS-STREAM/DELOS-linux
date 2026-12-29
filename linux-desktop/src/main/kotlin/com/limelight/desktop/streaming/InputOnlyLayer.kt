// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import com.limelight.shell.InputOnlyMessage
import com.limelight.shell.currentTutorialInput
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.rememberTutorialDevice
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.side.streamSide
import com.limelight.shell.streamHint
import com.limelight.shell.ui.HintBox
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Stage
import com.limelight.shell.ui.overVideoColors
import com.limelight.shell.ui.systemAccentHue

/**
 * An input-only stream's message in place of the picture (Android: InputOnlyOverlay.android.kt): over the empty picture and under the
 * on-screen controls, which it keeps clear of. It leaves while the stream menu is open. The pointer goes past it to the stream.
 */
@Composable
internal fun InputOnlyLayer(stream: NativeStream) {
    val prefs = remember(stream) { ProfileStore.currentSettings(stream) }
    val appearance = remember(prefs) { AppearanceStore { prefs }.appearance.value }
    val colors = remember(appearance) { overVideoColors(appearance, systemAccentHue(stream), stream.intent.streamSide()) }
    CompositionLocalProvider(LocalDelosColors provides colors, LocalReducedMotion provides appearance.reducedMotion) {
        Stage(appearance.stageSize) {
            val k = LocalStage.current.dpPerPx * LocalDensity.current.density
            val controls = stream.virtualController?.elements.orEmpty().filter { it.visible }
                .map { HintBox(it.left / k, it.top / k, (it.left + it.width) / k, (it.top + it.height) / k) }
            InputOnlyMessage(stream.menu?.isOpen != true, controls, streamHint(stream.resources, currentTutorialInput(), rememberTutorialDevice(prefs)))
        }
    }
}
