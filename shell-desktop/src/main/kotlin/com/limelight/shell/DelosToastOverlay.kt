package com.limelight.shell

import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.side.streamSide
import com.limelight.shell.ui.overVideoColors
import com.limelight.shell.ui.systemAccentHue
import com.limelight.utils.DelosToast

/**
 * The toast of a stream on DELOS for Linux (Android: DelosToastOverlay.android.kt): the shell's own console card over the stream, an
 * overlay of its [StreamSession] above everything else, taking no input. The desktop draws the stream's blur on the video layer only,
 * so one host stays sharp above the menu and the exit and no second host is needed.
 */
object DelosToastOverlay {
    /** Starts the toast host of [activity]'s stream: toasts sent with it ([DelosToast.show]) show over the stream until [detach]. */
    @JvmStatic
    fun attach(activity: StreamSession) {
        val session = ToastSession(ShellState(Screen.Start))
        var remove: (() -> Unit)? = null
        DelosToast.register(
            activity,
            show = { text, durationMs, kind -> session.state.showToast(text, durationMs = durationMs, kind = kind) },
            onStart = {
                val appearance = AppearanceStore { ProfileStore.currentSettings(activity) }.appearance.value
                val colors = overVideoColors(appearance, systemAccentHue(activity), activity.intent.streamSide())
                remove = activity.addOverlay(StreamSession.Z_TOAST) { ToastOverlayContent(session, appearance, colors, window = null) }
            },
            onStop = {
                remove?.invoke()
                remove = null
            },
            onDestroy = {
                remove?.invoke()
                remove = null
            },
        )
    }

    /** The stream of [activity] ends: its toast host goes. */
    @JvmStatic
    fun detach(activity: StreamSession) = DelosToast.unregister(activity)
}
