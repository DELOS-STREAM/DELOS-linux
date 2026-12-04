package com.limelight.shell.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** The UI sounds (res/raw/ui_<cue>.wav and its takes); [Feedback] plays them, with haptics where the device has them. */
enum class Cue {
    MOVE, SELECT, BACK, OPEN, ERROR, TOGGLE, STEP, TAB, COMPLETE, UNDO, SCREENSHOT,
    TOAST_INFO, TOAST_WARNING, TOAST_SUCCESS, PAD_CONNECT, PAD_DISCONNECT, STREAM_START, STREAM_END, MENU_OPEN, MENU_CLOSE,
}

/** The app's [Feedback]: Feedback.android.kt on Android, the desktop's own in DELOS for Linux (shell-desktop). */
val LocalFeedback = staticCompositionLocalOf<Feedback> { error("Feedback not provided") }
