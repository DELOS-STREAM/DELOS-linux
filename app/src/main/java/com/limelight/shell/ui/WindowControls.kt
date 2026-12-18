package com.limelight.shell.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The window's own buttons (minimise, full screen, close) in the status bar: DELOS draws its window frame on the desktop
 * (DELOS for Linux's WindowChrome provides them), on the side where the system puts window buttons ([atStart]: before the
 * back button and the brand, as KDE or GNOME set to the left and macOS; else after the clock). Null on Android, where the
 * system owns the window: nothing changes there.
 */
class WindowControls(
    val atStart: Boolean,
    /**
     * The window's drag area, drawn under the status bar's own elements, so the bar's empty parts move the window and its buttons still
     * take every click (DELOS-linux inventory G-01: a strip above the shell took the clicks of the back button and the window buttons).
     */
    val dragArea: (@Composable (Modifier) -> Unit)? = null,
    val content: @Composable () -> Unit,
) {
    /**
     * The buttons ([content]) in the status bar, for the mouse and touch only: never a D-pad or keyboard focus stop. They draw no focus
     * ring, so Up from a screen's top control (the start screen's circles, Steam Deck) left nothing visibly focused.
     */
    @Composable
    fun Buttons() = Box(Modifier.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup()) { content() }

    companion object {
        /** A window button's size: a little smaller than the back button. */
        const val BUTTON = StatusBarLayout.BACK_SIZE * .82f

        /** The status bar's edge on the buttons' side: as far from the window's edge as from its top (the bar is 104 high). */
        const val EDGE = (104f - BUTTON) / 2f
    }
}

val LocalWindowControls = staticCompositionLocalOf<WindowControls?> { null }
