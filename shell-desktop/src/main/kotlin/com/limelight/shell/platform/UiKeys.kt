package com.limelight.shell.platform

import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type

/**
 * The platform [KeyEvent] behind a Compose key event. DELOS for Linux's host sends pad buttons and remapped keys as Compose
 * key events that carry a [KeyEvent]; a key straight from AWT has no Android key code, repeat count or cancel flag, so it
 * reads as an unknown key's first press or release.
 */
val androidx.compose.ui.input.key.KeyEvent.shellKeyEvent: KeyEvent
    get() = nativeKeyEvent as? KeyEvent ?: KeyEvent(
        downTime = 0L, eventTime = 0L,
        action = if (type == KeyEventType.KeyUp) KeyEvent.ACTION_UP else KeyEvent.ACTION_DOWN,
        keyCode = ShellKeys.KEYCODE_UNKNOWN, repeatCount = 0,
    )
