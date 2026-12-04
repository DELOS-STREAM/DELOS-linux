// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.diag.DiagLog
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.platform.unix.X11
import java.awt.Window

/**
 * The keyboard is the stream's while the mouse is captured or the window is full screen (Android: DelosStreamActivity.setInputGrabState
 * with setMetaKeyCaptureState): Super, Alt+Tab and the desktop's other shortcuts reach the PC instead of this computer's desktop
 * (DELOS-STREAM/DELOS-linux#8). [want] says whether the stream asks for it; the keyboard is only taken while the window has the focus
 * ([focus]), and given back when either goes. UI thread.
 */
internal class KeyboardGrab(private val backend: Backend) {
    /** Takes and gives back the keyboard for DELOS's window. */
    interface Backend {
        /** Returns whether the keyboard is DELOS's now. */
        fun grab(): Boolean
        fun ungrab()
    }

    private var wanted = false
    private var focused = false

    /** The keyboard is DELOS's now. */
    var grabbed = false
        private set

    fun want(on: Boolean) {
        wanted = on
        apply()
    }

    fun focus(has: Boolean) {
        focused = has
        apply()
    }

    /** The window is going away: the keyboard goes back. */
    fun release() = want(false)

    private fun apply() {
        val should = wanted && focused
        if (should && !grabbed) grabbed = backend.grab()
        else if (!should && grabbed) {
            backend.ungrab()
            grabbed = false
        }
    }
}

/**
 * The X11 keyboard grab of DELOS's window: XGrabKeyboard on AWT's own display connection (a grab belongs to the connection that makes it,
 * and only that connection then gets the keys), under AWT's lock. owner_events keeps the keys going to DELOS's windows as before.
 * AWT's display and lock are internal to java.desktop: the launcher opens them (--add-exports java.desktop/sun.awt=ALL-UNNAMED and
 * java.desktop/sun.awt.X11=ALL-UNNAMED); without that, or under another toolkit, there is no grab ([of] is null).
 */
internal class X11KeyboardGrab private constructor(
    private val window: Window,
    private val display: X11.Display,
    private val lock: java.lang.reflect.Method,
    private val unlock: java.lang.reflect.Method,
) : KeyboardGrab.Backend {
    private val x11 = X11.INSTANCE

    override fun grab(): Boolean {
        if (!window.isDisplayable) return false
        val xid = X11.Window(Native.getWindowID(window))
        val result = locked { x11.XGrabKeyboard(display, xid, 1, GRAB_MODE_ASYNC, GRAB_MODE_ASYNC, CURRENT_TIME).also { x11.XFlush(display) } }
        if (result != GRAB_SUCCESS) DiagLog.w(TAG, "The keyboard could not be taken for the stream (X status $result)") // l10n-ignore
        else DiagLog.i(TAG, "The keyboard is the stream's (system shortcuts reach the PC)") // l10n-ignore
        return result == GRAB_SUCCESS
    }

    override fun ungrab() {
        locked { x11.XUngrabKeyboard(display, CURRENT_TIME).also { x11.XFlush(display) } }
        DiagLog.i(TAG, "The keyboard is this computer's again") // l10n-ignore
    }

    private fun <T> locked(block: () -> T): T {
        lock.invoke(null)
        try { return block() } finally { unlock.invoke(null) }
    }

    companion object {
        private const val TAG = "Input"
        private const val GRAB_SUCCESS = 0
        private const val GRAB_MODE_ASYNC = 1
        private val CURRENT_TIME = NativeLong(0)

        /** The grab of [window]'s keyboard, or null where it cannot be made (not X11, AWT's internals closed). */
        fun of(window: Window): X11KeyboardGrab? = runCatching {
            if (java.awt.Toolkit.getDefaultToolkit().javaClass.name != "sun.awt.X11.XToolkit") return null
            val address = Class.forName("sun.awt.X11.XToolkit").getMethod("getDisplay").invoke(null) as Long
            if (address == 0L) return null
            val toolkit = Class.forName("sun.awt.SunToolkit")
            X11KeyboardGrab(window, X11.Display().apply { pointer = Pointer(address) }, toolkit.getMethod("awtLock"), toolkit.getMethod("awtUnlock"))
        }.onFailure { DiagLog.w(TAG, "No keyboard grab for the stream: ${it.javaClass.simpleName}") }.getOrNull() // l10n-ignore
    }
}
