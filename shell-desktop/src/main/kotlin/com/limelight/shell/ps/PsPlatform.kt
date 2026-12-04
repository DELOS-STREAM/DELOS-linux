package com.limelight.shell.ps

import androidx.compose.runtime.Composable
import com.limelight.ps.PsOAuth
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.Log
import com.limelight.shell.screens.openUrl
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.Feedback

/**
 * Whether the platform has PlayStation Remote Play. DELOS for Linux has no PlayStation stream host and no sign-in that returns the
 * account (Android: PsSignInActivity), so its start screen shows no PlayStation side, no PC | PlayStation switch and no PlayStation
 * lessons, until a desktop port exists (DELOS-STREAM/DELOS-linux#8).
 */
internal const val PLAYSTATION_SUPPORTED = false

@Composable
internal fun rememberPsSignIn(result: (PsSignInOutcome?) -> Unit): () -> Unit {
    val context = LocalContext.current
    return {
        runCatching { openUrl(context, PsOAuth.authorizeUrl()) }
            .onFailure { result(PsSignInOutcome.Failed(it.localizedMessage.orEmpty())) }
    }
}

/** A desktop stream host must provide its own PlayStation decoder and window. */
object PsDesktopStreams {
    var launch: ((String, String, Boolean) -> Unit)? = null
    var prefetch: ((String) -> Unit)? = null
}

internal fun prefetchPsStream(context: Context, consoleId: String) {
    PsDesktopStreams.prefetch?.invoke(consoleId)
}

internal fun launchPsStream(context: Context, consoleId: String, name: String, feedback: Feedback?, resumed: Boolean) {
    val launch = PsDesktopStreams.launch
    if (launch == null) {
        Log.w("PlayStation", "No PlayStation stream host is installed")
        return
    }
    feedback?.play(Cue.STREAM_START)
    launch(consoleId, name, resumed)
}

/** Desktop audio devices do not require the Android runtime permission. */
@Composable
internal fun rememberPsMicrophone(enable: () -> Unit): () -> Unit = enable
