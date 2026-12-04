// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager

/**
 * What Android's Compose does with a D-pad key (an arrow, the pad's D-pad, the stick) that no element took: the focus moves that
 * way (AndroidComposeView's key-to-focus-direction). Compose for Desktop moves the focus with Tab only, so the shell's screens that
 * leave the arrows to the platform (a grid's Left and Right) would not move. Put it around the window's content.
 */
@Composable
fun Modifier.arrowFocus(): Modifier {
    val focusManager = LocalFocusManager.current
    return onKeyEvent {
        if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
        val direction = when (it.key) {
            Key.DirectionLeft -> FocusDirection.Left
            Key.DirectionRight -> FocusDirection.Right
            Key.DirectionUp -> FocusDirection.Up
            Key.DirectionDown -> FocusDirection.Down
            else -> return@onKeyEvent false
        }
        focusManager.moveFocus(direction)
    }
}
