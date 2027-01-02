package com.limelight.shell.ps

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor

/**
 * Whether the platform has PlayStation Remote Play: once the desktop host installed its stream ([PsDesktopStreams.launch], DELOS for
 * Linux's in-process stream window), the start screen has the PlayStation side, the PC | PlayStation switch and the PlayStation lessons.
 */
internal val PLAYSTATION_SUPPORTED: Boolean get() = PsDesktopStreams.launch != null

/**
 * What the sign-in step tells before Sony's page opens: inside DELOS when the host has its own sign-in window ([PsDesktopSignIn],
 * as on Android), else in the browser with the redirect address taken from the clipboard.
 */
internal val psSignInNote get() = if (PsDesktopSignIn.open != null) R.string.ps_sign_in_note else R.string.ps_sign_in_note_desktop

/**
 * A desktop host's own window for Sony's sign-in page (DELOS for Linux: a web view in a window of DELOS), as Android's
 * PsSignInActivity: [open] shows the page at the given address, catches the redirect (PsOAuth.REDIRECT) and hands back its
 * authorization code, null when the player closed the window, or a failure when no window could open (the browser takes over).
 * The answer may come on any thread. Null when the host has none: the sign-in goes through the browser and the clipboard.
 */
object PsDesktopSignIn {
    @Volatile var open: ((url: String, result: (Result<String?>) -> Unit) -> Unit)? = null
}

/**
 * Sony's sign-in (spec 3.1) on a desktop. In the host's own window ([PsDesktopSignIn]) when it has one: the redirect is caught there,
 * as on Android. Else (or when that window cannot open) the page opens in the browser, and its redirect address (PsOAuth.REDIRECT with
 * the code) is taken from the clipboard once the player copied it there. Sony's client accepts only that redirect, so no local
 * listener can receive it. While the step waits, the clipboard is read every [CLIPBOARD_POLL_MS]; text that was there when the
 * sign-in began, or is not the redirect, is ignored ([PsRedirectWatch]). The code becomes the account id as on Android
 * (PsSignInActivity); without [internet] nothing of it is stored but the account id. With [internet] (Play over the internet turned
 * on) the page is asked for a client duid and the PSN tokens are kept sealed (PsnTokenStore.signIn, online/FileSeal.kt),
 * as chiaki-ng does on desktops; Sony's code lasts only a few minutes, so it is exchanged as soon as it is there.
 */
@Composable
internal fun rememberPsSignIn(internet: Boolean = false, result: (PsSignInOutcome?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val deliver by rememberUpdatedState(result)
    val scope = rememberCoroutineScope()
    var watch by remember { mutableStateOf<PsRedirectWatch?>(null) }
    watch?.let { current ->
        LaunchedEffect(current) {
            while (true) {
                val code = current.code(clipboardText())
                if (code == null) { delay(CLIPBOARD_POLL_MS); continue }
                deliver(psSignIn(context, code, current.duid))
                watch = null
                return@LaunchedEffect
            }
        }
    }
    fun inBrowser(url: String, duid: String?) {
        runCatching { openUrl(context, url) }
            .onSuccess { watch = PsRedirectWatch(clipboardText(), duid) }
            .onFailure { deliver(PsSignInOutcome.Failed(it.localizedMessage.orEmpty())) }
    }
    return {
        val duid = if (internet) PsnAuth.newDuid() else null
        val url = PsOAuth.authorizeUrl(duid)
        val window = PsDesktopSignIn.open
        if (window == null) inBrowser(url, duid)
        else window(url) { answer ->
            scope.launch {
                answer.onSuccess { code -> deliver(code?.let { psSignIn(context, it, duid) }) }.onFailure {
                    // No window this session (no display toolkit, say): the browser from now on, and the step says so
                    Log.w("PlayStation", "The sign-in window could not open: ${it.message}") // l10n-ignore
                    PsDesktopSignIn.open = null
                    inBrowser(url, duid)
                }
            }
        }
    }
}

/** Nothing to forget: the sign-in window deletes its cookies and storage when it closes, and a browser's are the player's own. */
internal fun forgetPsSignInPage() {}

/** Sony's [code] as the sign-in's outcome: the account id (and for internet play the kept tokens), or why it failed. */
private suspend fun psSignIn(context: Context, code: String, duid: String?): PsSignInOutcome =
    withContext(Dispatchers.IO) { runCatching { PsnTokenStore.get(context).signIn(code, duid) } }
        .fold({ (account, kept) -> PsSignInOutcome.Account(account, kept) }, { PsSignInOutcome.Failed(it.message.orEmpty()) })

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

/** Whether a Kishi V3 Pro XL is connected: it plays a console's DualSense haptics as Sensa HD frames ([PsSettingsLogic.shows]). */
internal fun sensaPadConnected(@Suppress("UNUSED_PARAMETER") context: Context): Boolean = PsDesktopStreams.sensaPad?.invoke() == true

internal fun prefetchPsStream(@Suppress("UNUSED_PARAMETER") context: Context, consoleId: String) {
    PsDesktopStreams.prefetch?.invoke(consoleId)
}

internal fun launchPsStream(context: Context, consoleId: String, name: String, feedback: Feedback?, resumed: Boolean) {
    val launch = PsDesktopStreams.launch
    if (launch == null) {
        Log.w("PlayStation", "No PlayStation stream host is installed")
        return
    }
    feedback?.play(Cue.STREAM_START)
    com.limelight.shell.ui.LaunchHandoff.startAlone(context)
    launch(consoleId, name, resumed)
}

/** Desktop audio devices do not require the Android runtime permission. */
@Composable
internal fun rememberPsMicrophone(enable: () -> Unit): () -> Unit = enable

/** Desktop audio devices do not require the Android runtime permission. */
@Composable
internal fun rememberMicrophonePermitted(): Boolean = true
