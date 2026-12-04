package com.limelight.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalWindowInfo
import com.limelight.DelosStreamActivity
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.Handler
import com.limelight.shell.platform.Looper
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.Stage
import com.limelight.shell.ui.delosColors
import com.limelight.shell.ui.systemAccentHue

/**
 * Plays the portal over [game], then brings the new UI back and runs [end] (disconnect or quit). DELOS for Linux's counterpart of
 * Android's exit window (StreamExitWindow.android.kt): the same scene, timings and texts as an overlay of the stream, with the stream
 * behind it blurred and zoomed by the host ([StreamSession.videoBlur], [StreamSession.videoScale]) as Android's window blur and
 * surface zoom do.
 */
fun StreamExit.play(game: StreamSession, quit: Boolean, end: Runnable) {
    val title = game.intent.getStringExtra(DelosStreamActivity.EXTRA_APP_NAME)
    val pcName = game.intent.getStringExtra(DelosStreamActivity.EXTRA_PC_NAME) ?: ""
    val label = label(game.resources, quit, title)
    val appearance = AppearanceStore { ProfileStore.currentSettings(game) }.appearance.value
    // A console stream leaves in the PlayStation theme the shell returns to, as it arrived (StreamLoader)
    val colors = if (game.intent.hasExtra(playStationConsoleExtra)) com.limelight.shell.ps.playStationColors()
        else delosColors(appearance, systemAccentHue(game))
    val portal = portal(quit, label, pcName)
    val shown = mutableStateOf<Portal?>(null)
    val feedback = Feedback().also { it.hapticsEnabled = appearance.haptics }
    val remove = game.addOverlay(StreamSession.Z_EXIT) {
        // Stronger than the portal's backdrop blur in the new UI (22 stage px): the stream is busier. Eases in with the portal's .45 s fade.
        val window = LocalWindowInfo.current.containerSize
        LaunchedEffect(Unit) {
            val radius = 50f * minOf(window.width / 1920f, window.height / 1080f)
            Animatable(0f).animateTo(radius, tween(StreamExit.BLUR_IN_MS.toInt())) { game.videoBlur = value }
        }
        // The stream behind zooms in a little, fast at first and then easing out
        if (!appearance.reducedMotion) LaunchedEffect(Unit) {
            game.videoScale.animateTo(game.videoScale.value * StreamExit.ZOOM, tween(StreamExit.ZOOM_MS.toInt(), easing = CubicBezierEasing(.16f, 1f, .3f, 1f)))
        }
        CompositionLocalProvider(LocalDelosColors provides colors) {
            Stage(textScale = appearance.uiScale / 100f) { Scene(appearance, colors, shown.value) }
        }
    }
    shown.value = portal
    feedback.play(Cue.OPEN)
    val main = Handler(Looper.getMainLooper())
    main.postDelayed({
        if (game.isFinishing) return@postDelayed
        arrive(StreamExit.Arrival(label, pcName))
        game.startActivity(StreamOutcome.homeIntent(game))
        end.run()
        feedback.release()
        // Gone with the stream anyway; closed once the new UI has faded in over it
        main.postDelayed({ remove() }, StreamExit.CLOSE_AFTER_MS)
    }, if (appearance.reducedMotion) StreamExit.REDUCED_HAND_OVER_MS else StreamExit.HAND_OVER_MS)
}
