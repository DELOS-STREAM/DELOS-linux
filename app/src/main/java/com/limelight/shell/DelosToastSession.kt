package com.limelight.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.DelosColors
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Stage
import com.limelight.shell.ui.ToastCovers
import com.limelight.shell.ui.ToastHost
import com.limelight.shell.ui.ToastStage

/** Everything the toast hosts of one Activity share: the state they show, the stage they draw and which window draws it. */
internal class ToastSession(val state: ShellState) {
    val stage = ToastStage()
    private val covers = ToastCovers()

    /** The window that covers the stream window and draws the toast instead (null: the stream window's own host). Read by the hosts. */
    var cover by mutableStateOf<Any?>(null)
        private set

    fun ready(window: Any) {
        covers.ready(window)
        cover = covers.top
    }

    fun gone(window: Any) {
        covers.gone(window)
        cover = covers.top
    }
}

/**
 * The toast of a stream as one host draws it: the shell's own console card for [session]'s toast, active while [window] is the
 * session's cover (null: the stream window's own host). Hosted by the platform's DelosToastOverlay.
 */
@Composable
internal fun ToastOverlayContent(session: ToastSession, appearance: Appearance, colors: DelosColors, window: Any?) {
    CompositionLocalProvider(LocalDelosColors provides colors, LocalReducedMotion provides appearance.reducedMotion, com.limelight.shell.ui.LocalEdgeBlur provides appearance.edgeBlur.sigma) {
        Stage(textScale = appearance.uiScale / 100f) {
            ToastHost(
                session.state.toast, onHidden = session.state::hideToast, onAction = {},
                toastStage = session.stage, active = session.cover === window,
            )
        }
    }
}
