@file:JvmName("KeyboardPlatform")

package com.limelight.shell.keyboard

import android.view.InputEvent
import android.view.KeyEvent
import androidx.compose.ui.text.PlatformTextStyle

/** Includes pads that report gamepad buttons with a plain keyboard source. */
fun isControllerEvent(event: InputEvent): Boolean =
    isControllerSource(event.source) || (event is KeyEvent && KeyEvent.isGamepadButton(event.keyCode))

internal fun keyboardPlatformTextStyle() = PlatformTextStyle(includeFontPadding = false)
