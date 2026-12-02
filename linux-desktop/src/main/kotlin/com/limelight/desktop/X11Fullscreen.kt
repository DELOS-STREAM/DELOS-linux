// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.platform.unix.X11
import java.awt.Window

/** EWMH client request, not a borderless resize or an exclusive display mode. */
internal object X11Fullscreen {
    fun request(window: Window, enabled: Boolean): Boolean {
        val x11 = X11.INSTANCE
        val display = checkNotNull(x11.XOpenDisplay(null)) { "Cannot open the AWT X11 display" }
        try {
            val xid = X11.Window(Native.getWindowID(window))
            val attributes = X11.XWindowAttributes()
            if (x11.XGetWindowAttributes(display, xid, attributes) == 0 || attributes.map_state != X11.IsViewable) return false
            val state = x11.XInternAtom(display, "_NET_WM_STATE", false)
            val fullscreen = x11.XInternAtom(display, "_NET_WM_STATE_FULLSCREEN", false)
            val event = message(xid, state, fullscreen, enabled)
            check(x11.XSendEvent(display, attributes.root, 0,
                NativeLong((X11.SubstructureRedirectMask or X11.SubstructureNotifyMask).toLong()), event) != 0) {
                "The fullscreen client message could not be sent"
            }
            x11.XFlush(display)
            return true
        } finally { x11.XCloseDisplay(display) }
    }

    internal fun message(window: X11.Window, state: X11.Atom, fullscreen: X11.Atom, enabled: Boolean): X11.XEvent {
        val client = X11.XClientMessageEvent().apply {
            type = X11.ClientMessage
            this.window = window
            message_type = state
            format = 32
            data.setType(Array<NativeLong>::class.java)
            // REMOVE/ADD (never TOGGLE), fullscreen atom, no second state,
            // source=normal application, reserved. Xlib longs are native-sized.
            data.l = arrayOf(NativeLong(if (enabled) 1 else 0), NativeLong(fullscreen.toLong()),
                NativeLong(0), NativeLong(1), NativeLong(0))
        }
        return X11.XEvent().apply {
            setType(X11.XClientMessageEvent::class.java)
            xclient = client
            write()
        }
    }
}
