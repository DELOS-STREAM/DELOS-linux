@file:JvmName("FullKeyboardView")

package com.limelight.shell.keyboard

import com.limelight.shell.platform.Context
import android.view.ViewGroup
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.overVideoColors
import com.limelight.shell.ui.systemAccentHue

/**
 * The view that draws the Full keyboard over the stream (`KeyBoardLayoutController` adds it to the stream's layout, or to the
 * external display's control screen): the colours of the stream's [side], the profile's motion settings, then [FullKeyboard]. It never takes the
 * focus, so the stream view keeps receiving the keys.
 */
fun createFullKeyboardView(context: Context, side: PlatformSide, state: FullKeyboardState): ComposeView {
    val appearance = AppearanceStore { ProfileStore.currentSettings(context) }.appearance.value
    val colors = overVideoColors(appearance, systemAccentHue(context), side)
    return ComposeView(context).apply {
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        setContent {
            com.limelight.shell.ui.NoSystemSounds()
            CompositionLocalProvider(LocalDelosColors provides colors, LocalReducedMotion provides appearance.reducedMotion, com.limelight.shell.ui.LocalEdgeBlur provides appearance.edgeBlur.sigma) {
                FullKeyboard(state)
            }
        }
    }
}
