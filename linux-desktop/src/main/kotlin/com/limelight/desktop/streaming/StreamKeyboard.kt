// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.shell.StreamSession
import com.limelight.shell.keyboard.FullKeyboardHost
import com.limelight.shell.keyboard.FullKeyboardOverlay
import com.limelight.shell.keyboard.FullKeyboardState
import com.limelight.shell.keyboard.KeyHaptic
import com.limelight.shell.platform.KeyEvent

/**
 * The Delos keyboard over the stream (Android: KeyBoardLayoutController, the stream menu's Keyboard tile): the shared [FullKeyboardState]
 * drawn as the stream's lowest overlay, under the menu as in Android's stream layout. Fingers and the mouse press its keys; while it is up
 * it owns the pad's buttons ([onControllerKey]), whose state then rests for the PC (ControllerHandler.setInputSuspended). Every key goes
 * to the PC through [send] (StreamInput.onScreenKey: StreamKeyHandler's path, so Ctrl+Alt+Shift combos work on it too). UI thread.
 */
internal class StreamKeyboard(
    private val stream: StreamSession,
    private val send: (code: Int, down: Boolean) -> Unit,
    /** The keyboard went up or down (the pad's forwarding follows it). */
    private val changed: () -> Unit,
) : FullKeyboardHost {
    val state = FullKeyboardState(this)
    private var remove: (() -> Unit)? = null

    /** The keyboard is up (DelosStreamActivity.isFullKeyboardShown). */
    val shown: Boolean get() = state.open

    fun toggle() = if (state.open) hide() else show()

    fun show() {
        if (stream.isFinishing || state.open) return
        val prefs = stream.prefConfig
        // KeyBoardLayoutController.refreshLayout: the size and opacity settings
        state.setPrefs(prefs.onscreenKeyboardAutoFitDisabled, prefs.onscreenKeyboardHeight, prefs.onscreenKeyboardWidth,
            prefs.onscreenKeyboardAlignMode, prefs.oscKeyboardOpacity)
        if (remove == null) remove = stream.addOverlay(StreamSession.Z_KEYBOARD) { FullKeyboardOverlay(stream, state) }
        state.show()
        changed()
    }

    /** Hides it: every key it holds down and every latched modifier is let go on the PC (FullKeyboardState.hide). */
    fun hide() {
        if (!state.open) return
        state.hide()
        changed()
    }

    /** The stream is over: the keyboard leaves with it. */
    fun release() {
        hide()
        remove?.invoke()
        remove = null
    }

    /** A pad button while the keyboard is up: moves its focus, presses, closes. Always consumed (KeyBoardLayoutController.onControllerKey). */
    fun onControllerKey(event: KeyEvent): Boolean = state.onControllerKey(event)

    // FullKeyboardHost

    override val stickyModifiers: Boolean get() = stream.prefConfig.stickyModifierKey

    override fun sendKey(code: Int, down: Boolean) = send(code, down)

    /** A desktop has no vibration motor for the keys (the Linux feedback has no haptics). */
    override fun haptic(haptic: KeyHaptic) = Unit

    override fun close() = hide()
}
