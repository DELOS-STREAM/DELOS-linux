package com.limelight.shell

import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.settings.StreamMenuSettings

/**
 * Detects a shortcut of the stream menu: all of [buttons] held at the same time, in any order. [onComplete]
 * runs when the last held button is let go.
 *
 * Only the button that completes the shortcut is kept from the stream (together with its release); the
 * ones pressed before it already reached the game, so their release must reach it too, or the host
 * would keep a stick click or button pressed for good.
 */
internal class ButtonShortcut(private val buttons: Set<Int>, private val onComplete: () -> Unit) {
    private val held = HashSet<Int>()
    private val swallowed = HashSet<Int>()
    private var pending = false

    /** Complete, but some of its buttons are still held. */
    val waiting: Boolean get() = pending

    /** Returns whether the stream (or the open menu) must not see this key event. */
    fun onKey(keyCode: Int, action: Int, repeatCount: Int): Boolean {
        if (keyCode !in buttons) return false
        when (action) {
            KeyEvent.ACTION_DOWN -> {
                if (repeatCount > 0) return keyCode in swallowed
                held += keyCode
                if (held.containsAll(buttons)) {
                    pending = true
                    swallowed += keyCode
                    return true
                }
            }
            KeyEvent.ACTION_UP -> {
                held -= keyCode
                val consumed = swallowed.remove(keyCode)
                if (pending && held.isEmpty()) {
                    pending = false
                    onComplete()
                }
                return consumed
            }
        }
        return false
    }
}

/**
 * Everything on a controller that opens the stream menu: Select + Start, always, and the player's [additional] buttons. One press that
 * completes both counts once, when the last button is let go.
 */
internal class ButtonShortcuts(private val additional: Set<Int>, private val onComplete: () -> Unit) {
    private var completed = false
    private val always = ButtonShortcut(StreamMenuSettings.DEFAULT_BUTTONS) { completed = true }
    private val own = ButtonShortcut(additional) { completed = true }

    /**
     * As [ButtonShortcut.onKey]. [button] is what the controller's key [keyCode] means on it: some controllers send Select or Start as another
     * key (a Shield TV's Select is Back). The player's own buttons were recorded as the keys themselves.
     */
    fun onKey(keyCode: Int, action: Int, repeatCount: Int, button: Int = keyCode): Boolean {
        val taken = always.onKey(button, action, repeatCount)
        val takenToo = own.onKey(if (keyCode in additional) keyCode else button, action, repeatCount)
        if (completed && !always.waiting && !own.waiting) {
            completed = false
            onComplete()
        }
        return taken || takenToo
    }
}
