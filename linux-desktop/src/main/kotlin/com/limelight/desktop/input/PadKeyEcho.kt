// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.shell.platform.ShellKeys

/**
 * A pad's press that also arrives as a keyboard key, which DELOS takes once. On a desktop Steam's own layout turns the Steam Deck's
 * D-pad into the arrow keys, A into Enter and B into Escape for the window that has the focus, while SDL reads the same pad: each press
 * moved the shell twice (owner, 2026-12-20). The first of the two sources to press a key owns it; the other's press of the same key
 * within [windowMs], its repeats while the owner holds it and its release are the copy and are dropped. A copy that never comes costs
 * nothing, so a desktop without such a layout, Game Mode and a mapper that sends nothing behave as before. One thread (the UI thread).
 */
internal class PadKeyEcho(private val windowMs: Long = WINDOW_MS) {
    enum class Source { PAD, KEYBOARD }

    private class Press(val owner: Source, val at: Long) {
        var copyDown = false
        var ownerUp = false
    }

    /** The presses by the key they stand for ([same]). */
    private val presses = HashMap<Int, Press>()

    /** Whether [source]'s press ([down]) or release of [keyCode] at [now] (milliseconds) is the one DELOS takes. */
    fun pass(source: Source, keyCode: Int, down: Boolean, now: Long): Boolean {
        val key = same(keyCode) ?: return true
        presses[key]?.let { if (it.ownerUp && !it.copyDown && now - it.at > windowMs) presses.remove(key) }
        val press = presses[key]
        if (down) {
            if (press == null) {
                presses[key] = Press(source, now)
                return true
            }
            if (press.owner == source) return true
            if (press.copyDown || now - press.at <= windowMs) {
                press.copyDown = true
                return false
            }
            return true
        }
        press ?: return true
        if (press.owner == source) {
            press.ownerUp = true
            if (!press.copyDown && now - press.at > windowMs) presses.remove(key)
            return true
        }
        if (!press.copyDown) return true
        press.copyDown = false
        if (press.ownerUp) presses.remove(key)
        return false
    }

    internal companion object {
        /** How long after a press its copy from the other source may come: Steam's key reaches the window a few milliseconds late. */
        const val WINDOW_MS = 120L

        /** The key a pad's button and a keyboard's key both stand for in the shell, or null for a key that has no such twin. */
        fun same(keyCode: Int): Int? = when (keyCode) {
            ShellKeys.KEYCODE_DPAD_UP, ShellKeys.KEYCODE_DPAD_DOWN, ShellKeys.KEYCODE_DPAD_LEFT, ShellKeys.KEYCODE_DPAD_RIGHT -> keyCode
            ShellKeys.KEYCODE_BUTTON_A, ShellKeys.KEYCODE_ENTER, ShellKeys.KEYCODE_NUMPAD_ENTER, ShellKeys.KEYCODE_DPAD_CENTER ->
                ShellKeys.KEYCODE_BUTTON_A
            ShellKeys.KEYCODE_BUTTON_B, ShellKeys.KEYCODE_ESCAPE, ShellKeys.KEYCODE_BACK -> ShellKeys.KEYCODE_BUTTON_B
            else -> null
        }
    }
}
