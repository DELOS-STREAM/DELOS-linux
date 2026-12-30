package com.limelight.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalWindowInfo
import com.limelight.shell.platform.StreamBitmap
import com.limelight.shell.platform.StreamRect
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Stage

/**
 * The stream menu's capture effect ([ScreenshotEffect]) over a stream whose menu is closed (StreamShotOverlay.android.kt): the whole picture,
 * from its middle, sharp. An overlay of the [game] where its menu would be, there only while the effect runs; it takes no input. UI thread.
 */
internal class StreamShotOverlay(private val game: StreamSession) {
    private var remove: (() -> Unit)? = null
    private var fx = ScreenshotEffect(everywhere = true)
    private var shots by mutableIntStateOf(0)

    val running: Boolean get() = remove != null

    /** Runs the effect; again while it runs: from the start, as the menu's. */
    fun play(stageSize: Float) {
        shots++
        if (remove != null) return
        val effect = fx
        remove = game.addOverlay(StreamSession.Z_MENU) {
            // The picture lies in the middle of the window
            val window = LocalWindowInfo.current.containerSize
            SideEffect { effect.origin = Offset(window.width / 2f, window.height / 2f) }
            CompositionLocalProvider(LocalReducedMotion provides false) {
                Stage(stageSize) {
                    Box(Modifier.fillMaxSize()) {
                        ScreenshotWarp(effect) { 0f }
                        ScreenshotBurst(effect)
                    }
                }
            }
            LaunchedEffect(shots) {
                effect.play()
                end()
            }
        }
    }

    /** The copied frame, for the lens ([ScreenshotEffect.show]). */
    fun show(bitmap: StreamBitmap, where: StreamRect) { if (running) fx.show(bitmap, where) }

    /** Takes it off at once (the stream goes, the menu opens). */
    fun end() {
        val gone = remove ?: return
        remove = null
        gone()
        fx = ScreenshotEffect(everywhere = true)
    }
}
