package com.limelight.shell.platform

import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type

/**
 * The AWT key event DELOS for Linux's host sends into the window for every key and pad button: AWT's fields, which Compose turns into
 * its key event as usual ([java.awt.event.KeyEvent.getKeyCode] is the Compose key's native code), and the platform [shellEvent] with
 * Android's key code, repeat count and flags, which [shellKeyEvent] gives the shell.
 */
class ShellAwtKeyEvent(
    source: java.awt.Component,
    id: Int,
    `when`: Long,
    modifiers: Int,
    keyCode: Int,
    keyChar: Char,
    keyLocation: Int,
    val shellEvent: KeyEvent,
) : java.awt.event.KeyEvent(source, id, `when`, modifiers, keyCode, keyChar, keyLocation)

/**
 * The platform [KeyEvent] behind a Compose key event: the one the host attached ([ShellAwtKeyEvent]). A key event without one (the
 * host did not send it) has no Android key code, repeat count or cancel flag, so it reads as an unknown key's first press or release.
 */
val androidx.compose.ui.input.key.KeyEvent.shellKeyEvent: KeyEvent
    get() = (awtEventOrNull as? ShellAwtKeyEvent)?.shellEvent ?: KeyEvent(
        downTime = 0L, eventTime = 0L,
        action = if (type == KeyEventType.KeyUp) KeyEvent.ACTION_UP else KeyEvent.ACTION_DOWN,
        keyCode = ShellKeys.KEYCODE_UNKNOWN, repeatCount = 0,
    )
