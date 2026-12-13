package com.limelight.shell.ps

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.limelight.R
import com.limelight.ps.PsOAuth
import com.limelight.ps.remote.PsnAuth
import com.limelight.ps.remote.PsnTokenStore
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.Log
import com.limelight.shell.screens.openUrl
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.Feedback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor

/**
 * Whether the platform has PlayStation Remote Play: once the desktop host installed its stream ([PsDesktopStreams.launch], DELOS for
 * Linux's in-process stream window), the start screen has the PlayStation side, the PC | PlayStation switch and the PlayStation lessons.
 */
internal val PLAYSTATION_SUPPORTED: Boolean get() = PsDesktopStreams.launch != null

/** What the sign-in step tells before Sony's page opens: in the browser, the redirect address taken from the clipboard. */
internal val psSignInNote get() = R.string.ps_sign_in_note_desktop

/**
 * Sony's sign-in (spec 3.1) on a desktop, which has no web view of its own: the page opens in the browser, and its redirect address
 * (PsOAuth.REDIRECT with the code) is taken from the clipboard once the player copied it there. Sony's client accepts only that
 * redirect, so no local listener can receive it. While the step waits, the clipboard is read every [CLIPBOARD_POLL_MS]; text that
 * was there when the sign-in began, or is not the redirect, is ignored ([PsRedirectWatch]). The code becomes the account id as on
 * Android (PsSignInActivity); without [internet] nothing of it is stored but the account id. With [internet] (Play over the internet
 * turned on) the page is asked for a client duid and the PSN tokens are kept sealed (PsnTokenStore.signIn, ps/remote/PsRemotePlatform.kt),
 * as chiaki-ng does on desktops; Sony's code lasts only a few minutes, so the copy is taken as soon as it is there.
 */
@Composable
internal fun rememberPsSignIn(internet: Boolean = false, result: (PsSignInOutcome?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val deliver by rememberUpdatedState(result)
    var watch by remember { mutableStateOf<PsRedirectWatch?>(null) }
    watch?.let { current ->
        LaunchedEffect(current) {
            while (true) {
                val code = current.code(clipboardText())
                if (code == null) { delay(CLIPBOARD_POLL_MS); continue }
                val outcome = withContext(Dispatchers.IO) { runCatching { PsnTokenStore.get(context).signIn(code, current.duid) } }
                deliver(outcome.fold({ (account, kept) -> PsSignInOutcome.Account(account, kept) }, { PsSignInOutcome.Failed(it.message.orEmpty()) }))
                watch = null
                return@LaunchedEffect
            }
        }
    }
    return {
        val duid = if (internet) PsnAuth.newDuid() else null
        runCatching { openUrl(context, PsOAuth.authorizeUrl(duid)) }
            .onSuccess { watch = PsRedirectWatch(clipboardText(), duid) }
            .onFailure { deliver(PsSignInOutcome.Failed(it.localizedMessage.orEmpty())) }
    }
}

/** How often the waiting sign-in reads the clipboard. */
private const val CLIPBOARD_POLL_MS = 500L

/** The clipboard's text, null when it holds none (or the system refuses it now). UI thread. */
private fun clipboardText(): String? = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
}.getOrNull()

/**
 * The clipboard as the sign-in watches it: [initial] was there before Sony's page opened (an old address must not count); [duid] is the
 * client id the page was opened with for internet play, null for pairing alone.
 */
internal class PsRedirectWatch(private val initial: String?, val duid: String? = null) {
    /** The authorization code of [clipboard] when it is a new copy of Sony's redirect address; null otherwise. */
    fun code(clipboard: String?): String? {
        if (clipboard == null || clipboard == initial) return null
        return PsOAuth.codeFrom(clipboard.trim())
    }
}

/** A desktop stream host must provide its own PlayStation decoder and window. */
object PsDesktopStreams {
    @Volatile var launch: ((String, String, Boolean) -> Unit)? = null
    @Volatile var prefetch: ((String) -> Unit)? = null
    /** Whether a Kishi V3 Pro XL is connected (DELOS for Linux: its haptics hidraw node), for [sensaPadConnected] and the stream menu. */
    @Volatile var sensaPad: (() -> Boolean)? = null
}

/** Whether a Kishi V3 Pro XL is connected: it plays a console's DualSense haptics as Sensa HD frames ([PsSettingsTab.shows]). */
internal fun sensaPadConnected(@Suppress("UNUSED_PARAMETER") context: Context): Boolean = PsDesktopStreams.sensaPad?.invoke() == true

internal fun prefetchPsStream(@Suppress("UNUSED_PARAMETER") context: Context, consoleId: String) {
    PsDesktopStreams.prefetch?.invoke(consoleId)
}

internal fun launchPsStream(@Suppress("UNUSED_PARAMETER") context: Context, consoleId: String, name: String, feedback: Feedback?, resumed: Boolean) {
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
