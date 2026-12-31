package com.limelight.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalWindowInfo
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.LocalFeedback
import kotlinx.coroutines.flow.first

/** Something stands over the screen and has the input: the screen's own elements must not take the focus. */
internal val ShellState.covered: Boolean
    get() = layer != null || picker != null || launch != null || portal != null || result != null || buttonCapture != null || offerShown || textEntry.isOpen

/**
 * Gives the screen its focus back after what stood over it. The launch, the portal, a stream's result and the cards hold the focus in an element of
 * their own, which goes with them; nothing else asks for it then, and a D-pad press reaches no screen that handles it from inside.
 */
internal class ScreenFocus(private val shell: ShellState, private val tracker: FocusTracker, private val feedback: Feedback) {
    /** Whether any element of the shell has the focus. */
    var held = false

    /** [to], the element that had the focus, else the screen's own ([ShellState.restoreScreenFocus]). Returns whether one took it. */
    private fun give(to: FocusRequester?): Boolean {
        feedback.silenceNextFocus()
        return tracker.returnFocus(to, shell.restoreScreenFocus)
    }

    /** A press of the D-pad: with nothing focused it only brings the focus back. Returns whether it did. */
    fun onDirection(): Boolean = !held && !shell.covered && give(tracker.requester)

    /** Asks over the next frames: an element built anew by an answer that came meanwhile can be a frame away. */
    suspend fun giveSoon(to: FocusRequester? = null) {
        repeat(FRAMES) {
            if (shell.covered || give(to)) return
            withFrameNanos { }
        }
    }

    private companion object { const val FRAMES = 40 }
}

@Composable
internal fun rememberScreenFocus(shell: ShellState, tracker: FocusTracker): ScreenFocus {
    val feedback = LocalFeedback.current
    return remember(shell, tracker, feedback) { ScreenFocus(shell, tracker, feedback) }
}

/**
 * The shell's root: the focus comes back to what had it when a launch, a portal, a result or a card ([card]: the update's) has gone, whatever ended it,
 * and with a D-pad press while nothing has it.
 */
@Composable
internal fun Modifier.keepScreenFocus(focus: ScreenFocus, shell: ShellState, tracker: FocusTracker, keys: GlobalKeys, card: Boolean = false): Modifier {
    val window = LocalWindowInfo.current
    val had = remember { arrayOfNulls<Pair<Screen, FocusRequester?>>(1) }
    val over = shell.launch != null || shell.portal != null || shell.result != null || shell.offerShown || card
    LaunchedEffect(over) {
        if (over) {
            had[0] = shell.screen to tracker.requester
            return@LaunchedEffect
        }
        val (screen, requester) = had[0] ?: return@LaunchedEffect
        had[0] = null
        // Requests before the window has the focus are lost
        snapshotFlow { window.isWindowFocused }.first { it }
        focus.giveSoon(requester.takeIf { shell.screen == screen })
    }
    DisposableEffect(keys, focus) {
        val ask = focus::onDirection
        keys.onDirection = ask
        onDispose { if (keys.onDirection === ask) keys.onDirection = null }
    }
    return onFocusChanged { focus.held = it.hasFocus }
}
