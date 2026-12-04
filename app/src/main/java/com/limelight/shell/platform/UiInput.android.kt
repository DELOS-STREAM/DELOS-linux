package com.limelight.shell.platform

/*
 * The input events and devices the shell reads (which kind of input was used, which controller and remote): Android's own types.
 * DELOS for Linux has classes with the same names, members and constant values (shell-desktop platform/UiInput.kt).
 */
typealias MotionEvent = android.view.MotionEvent
typealias InputDevice = android.view.InputDevice
