// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.shell.platform.ShellKeys
import java.awt.event.KeyEvent as AwtKeyEvent

/**
 * The keyboard's keys held down, for what Android's KeyEvent says of a press and AWT's does not: when the key went down and which repeat
 * of the held key this is. A stream sends a key's first press only, so a press taken for a repeat never reaches the PC. UI thread.
 */
internal class HeldKeys {
    /** An event of a key: when its press began and how often the held key has repeated. */
    class Press(val downTime: Long, val repeatCount: Int)

    private val held = HashMap<Int, Press>()

    /** The [key] ([id]) goes [down] or up at [now]. */
    fun event(key: Int, down: Boolean, now: Long): Press {
        if (!down) return Press(held.remove(key)?.downTime ?: now, 0)
        val before = held[key]
        return (if (before == null) Press(now, 0) else Press(before.downTime, before.repeatCount + 1)).also { held[key] = it }
    }

    /** The focus left DELOS: the releases of the keys held now go elsewhere, so their next press is a new one. */
    fun focusLost() = held.clear()

    companion object {
        /**
         * Which key [event] is of: Android's [keyCode], and for the keys Android has no code for here (the keypad's plus and minus, `<`,
         * Pause, a national key) AWT's and X's own, as they would all be one key otherwise. Android's codes are never below 0.
         */
        fun id(keyCode: Int, event: AwtKeyEvent): Int =
            if (keyCode != ShellKeys.KEYCODE_UNKNOWN) keyCode else -1 - (event.keyCode shl X_KEYCODE_BITS or LinuxKeyTranslator.xKeyCode(event))

        /** X's key codes end at 255. */
        private const val X_KEYCODE_BITS = 8
    }
}
