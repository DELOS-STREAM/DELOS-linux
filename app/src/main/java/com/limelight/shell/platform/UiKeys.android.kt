package com.limelight.shell.platform

/** The platform [KeyEvent] behind a Compose key event (its repeat count, cancel flag, Android key code). */
val androidx.compose.ui.input.key.KeyEvent.shellKeyEvent: KeyEvent get() = nativeKeyEvent
