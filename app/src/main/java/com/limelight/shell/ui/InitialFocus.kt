package com.limelight.shell.ui

import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * Focuses [requester] silently when a screen or layer appears (like the prototype's showScreen and
 * openLayer). Waits until the window has focus: requests before that are lost.
 */
/** How long a screen's first focus is silent while it settles (milliseconds): a few frames of a layout trying its variants. */
private const val FOCUS_SETTLE_MS = 400L

/** True inside a screen that is leaving (the shell's screen transition): it must not take the focus from the screen coming in. */
val LocalScreenLeaving = compositionLocalOf { false }

@Composable
fun InitialFocus(requester: FocusRequester, key: Any? = Unit) {
    val feedback = LocalFeedback.current
    val windowInfo = LocalWindowInfo.current
    val leaving = rememberUpdatedState(LocalScreenLeaving.current)
    LaunchedEffect(key) {
        snapshotFlow { windowInfo.isWindowFocused }.first { it }
        // A target composed during layout (a SubcomposeLayout picking its variant, the tutorial's input cards) is attached a frame or
        // two later, or after a page entrance: keep asking (up to two seconds) until it is, so the controller always has a focus to start from (owner, 2026-12-15)
        repeat(120) {
            if (leaving.value) return@LaunchedEffect
            // Silent while it settles: a layout trying its variants moves the focus between their copies of the target
            feedback.silenceFocusFor(FOCUS_SETTLE_MS)
            if (runCatching { requester.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            androidx.compose.runtime.withFrameNanos { }
        }
    }
}

/** The screen's own element that takes the focus back when a card over the screen closes ([com.limelight.shell.ShellState.restoreScreenFocus]). */
@Composable
fun RestoresScreenFocus(requester: FocusRequester) = RestoresScreenFocus(requester) { requester.requestFocus() }

/** The same for a screen that has to look for the element: [take] gives it the focus and says whether it took it; [keys] are what [take] holds on to. */
@Composable
fun RestoresScreenFocus(vararg keys: Any?, take: () -> Boolean) {
    val shell = com.limelight.shell.LocalShell.current
    androidx.compose.runtime.DisposableEffect(shell, *keys) {
        val restore = { runCatching(take).getOrDefault(false) }
        shell.restoreScreenFocus = restore
        // The screen coming in has set its own already: this one leaves after it
        onDispose { if (shell.restoreScreenFocus === restore) shell.restoreScreenFocus = null }
    }
}

/**
 * Keeps the focus inside a card over the screen (the update and problem offers) while [active]: the D-pad cannot leave it,
 * and when the screen behind takes the focus back (a list restoring its row), [requester] gets it again silently.
 */
@Composable
fun Modifier.holdFocus(requester: FocusRequester, active: Boolean): Modifier {
    val feedback = LocalFeedback.current
    val windowInfo = LocalWindowInfo.current
    var inside by remember { mutableStateOf(true) }
    LaunchedEffect(inside, active) {
        if (!active || inside) return@LaunchedEffect
        snapshotFlow { windowInfo.isWindowFocused }.first { it }
        // One frame later: the screen behind has finished its own focus request
        delay(32)
        feedback.silenceNextFocus()
        runCatching { requester.requestFocus() }
    }
    return onFocusChanged { inside = it.hasFocus }.focusProperties { onExit = { if (active) cancelFocusChange() } }
}

/**
 * The shell's root: a D-pad or arrow-key move never loses the focus. Compose moves the focus as always ([FocusManager.moveFocus], with
 * every screen's focus properties); where nothing lies in that direction (Up from the start screen's circles, the top row of a screen)
 * the key is still taken, so the focus stays where it is. Left to Android's view system, the window took the focus back and Compose
 * cleared its own: nothing focused, no ring on screen, until the next press (Odin, Steam Deck).
 */
@Composable
fun Modifier.keepDirectionalFocus(): Modifier {
    val focusManager = LocalFocusManager.current
    return onKeyEvent { event ->
        val direction = directionOf(event.key) ?: return@onKeyEvent false
        if (event.type == KeyEventType.KeyDown) focusManager.moveFocus(direction)
        true
    }
}

/** The focus direction of an arrow key (the D-pad's and a keyboard's), null for any other key. */
internal fun directionOf(key: Key): FocusDirection? = when (key) {
    Key.DirectionUp -> FocusDirection.Up
    Key.DirectionDown -> FocusDirection.Down
    Key.DirectionLeft -> FocusDirection.Left
    Key.DirectionRight -> FocusDirection.Right
    else -> null
}
