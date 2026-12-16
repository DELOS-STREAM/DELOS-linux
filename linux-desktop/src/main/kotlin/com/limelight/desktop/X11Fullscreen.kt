// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.platform.unix.X11
import java.awt.Window

/**
 * EWMH client request, not a borderless resize or an exclusive display mode. The windowed request also drops the maximised
 * states: KWin maximises a window that opens as big as the usable area (the Steam Deck's 1280 x 800 desktop), and a maximised
 * window ignores the frame's own resize edges, so DELOS could not be made smaller (owner, 2026-12-16).
 */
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
            val events = buildList {
                add(message(xid, state, fullscreen, null, enabled))
                if (!enabled) add(message(xid, state, x11.XInternAtom(display, "_NET_WM_STATE_MAXIMIZED_VERT", false),
                    x11.XInternAtom(display, "_NET_WM_STATE_MAXIMIZED_HORZ", false), false))
            }
            for (event in events) {
                check(x11.XSendEvent(display, attributes.root, 0,
                    NativeLong((X11.SubstructureRedirectMask or X11.SubstructureNotifyMask).toLong()), event) != 0) {
                    "The window state client message could not be sent"
                }
            }
            x11.XFlush(display)
            return true
        } finally { x11.XCloseDisplay(display) }
    }

    internal fun message(window: X11.Window, state: X11.Atom, first: X11.Atom, second: X11.Atom?, enabled: Boolean): X11.XEvent {
        val client = X11.XClientMessageEvent().apply {
            type = X11.ClientMessage
            this.window = window
            message_type = state
            format = 32
            data.setType(Array<NativeLong>::class.java)
            // REMOVE/ADD (never TOGGLE), first state, second state or none,
            // source=normal application, reserved. Xlib longs are native-sized.
            data.l = arrayOf(NativeLong(if (enabled) 1 else 0), NativeLong(first.toLong()),
                NativeLong(second?.toLong() ?: 0), NativeLong(1), NativeLong(0))
        }
        return X11.XEvent().apply {
            setType(X11.XClientMessageEvent::class.java)
            xclient = client
            write()
        }
    }
}
