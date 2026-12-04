package com.limelight.shell

import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys

internal enum class MenuDirection { UP, DOWN, LEFT, RIGHT }

internal sealed interface ExternalMenuAction {
    data class Move(val direction: MenuDirection, val repeatCount: Int) : ExternalMenuAction
    data object Activate : ExternalMenuAction
    data object Back : ExternalMenuAction
}

/**
 * The menu action a key event triggers, or null when it triggers none: either the key means nothing
 * to the menu, or this is the wrong phase (moves act on press, Activate and Back on release, and a
 * cancelled release does nothing).
 */
internal fun externalMenuKeyAction(keyCode: Int, keyAction: Int, repeatCount: Int, canceled: Boolean): ExternalMenuAction? {
    val action = when (keyCode) {
        ShellKeys.KEYCODE_DPAD_UP -> ExternalMenuAction.Move(MenuDirection.UP, repeatCount)
        ShellKeys.KEYCODE_DPAD_DOWN -> ExternalMenuAction.Move(MenuDirection.DOWN, repeatCount)
        ShellKeys.KEYCODE_DPAD_LEFT -> ExternalMenuAction.Move(MenuDirection.LEFT, repeatCount)
        ShellKeys.KEYCODE_DPAD_RIGHT -> ExternalMenuAction.Move(MenuDirection.RIGHT, repeatCount)
        ShellKeys.KEYCODE_BUTTON_A, ShellKeys.KEYCODE_DPAD_CENTER,
        ShellKeys.KEYCODE_ENTER, ShellKeys.KEYCODE_NUMPAD_ENTER -> ExternalMenuAction.Activate
        ShellKeys.KEYCODE_BUTTON_B, ShellKeys.KEYCODE_BACK, ShellKeys.KEYCODE_ESCAPE -> ExternalMenuAction.Back
        else -> return null
    }
    val trigger = when (action) {
        is ExternalMenuAction.Move -> keyAction == KeyEvent.ACTION_DOWN
        ExternalMenuAction.Activate, ExternalMenuAction.Back -> keyAction == KeyEvent.ACTION_UP && !canceled
    }
    return if (trigger) action else null
}

/** Stable edge/repeat policy shared by every analog direction. */
internal class DirectionalRepeater(
    private val initialDelayMs: Long = 350,
    private val repeatIntervalMs: Long = 100,
) {
    private var direction: MenuDirection? = null
    private var nextRepeatAt = 0L
    var repeatCount = 0
        private set

    fun shouldMove(next: MenuDirection?, eventTime: Long): Boolean {
        if (next == null) {
            reset()
            return false
        }
        if (next != direction) {
            direction = next
            repeatCount = 0
            nextRepeatAt = eventTime + initialDelayMs
            return true
        }
        if (eventTime < nextRepeatAt) return false
        repeatCount++
        nextRepeatAt = eventTime + repeatIntervalMs
        return true
    }

    fun reset() {
        direction = null
        repeatCount = 0
        nextRepeatAt = 0L
    }
}
