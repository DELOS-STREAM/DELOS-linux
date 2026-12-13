// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.platform.unix.X11
import java.awt.Window

/**
 * The window's `_NET_WM_WINDOW_OPACITY`. gamescope never shows or focuses a fully transparent window (its focus candidates need an
 * opacity above 0), so the DELOS window can come back under the HDR stream window and draw before gamescope switches to it.
 */
internal object X11Opacity {
    /** Makes [window] fully transparent ([transparent]) or takes the property away (opaque again). False when X11 refused. */
    fun set(window: Window, transparent: Boolean): Boolean = runCatching { set(Native.getWindowID(window), transparent) }.getOrDefault(false)

    /** The same for the X window [xid] (another toolkit's window: JavaFX's, LinuxPsSignIn). */
    fun set(xid: Long, transparent: Boolean): Boolean = runCatching {
        val x11 = X11.INSTANCE
        val display = x11.XOpenDisplay(null) ?: return false
        try {
            val window = X11.Window(xid)
            val opacity = x11.XInternAtom(display, "_NET_WM_WINDOW_OPACITY", false)
            if (transparent) {
                // Format 32 is a C long a value
                val value = Memory(NativeLong.SIZE.toLong()).apply { setNativeLong(0, NativeLong(0)) }
                x11.XChangeProperty(display, window, opacity, X11.XA_CARDINAL, 32, X11.PropModeReplace, value, 1)
            } else {
                x11.XDeleteProperty(display, window, opacity)
            }
            x11.XFlush(display)
            true
        } finally {
            x11.XCloseDisplay(display)
        }
    }.getOrDefault(false)
}
