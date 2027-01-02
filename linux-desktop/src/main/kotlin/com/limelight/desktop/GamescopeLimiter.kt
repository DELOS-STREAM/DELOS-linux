// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.sun.jna.Library
import com.sun.jna.Native

/**
 * SteamOS's Mesa makes every GL swap wait for the display while Game Mode's frame limiter is on, whatever swap interval the program
 * asked for: it reads the limiter's state from the file GAMESCOPE_LIMITER_FILE names. The DELOS window draws an SDR stream on the UI
 * thread and swaps without waiting (WindowFramePacer), so that wait took two thirds of the thread's time, and the statistics or the
 * mouse then cost a frame. A stream's rate is the PC's: DELOS takes the variable out of its own process. gamescope's Vulkan layer reads
 * the limiter from the same file where gamescope has no gamescope_limiter protocol (3.16), so an HDR stream's MAILBOX pictures are not
 * turned into FIFO there either: [com.limelight.desktop.nativeapi.StreamPacing] keeps them one a refresh, as in the DELOS window.
 */
internal object GamescopeLimiter {
    const val VARIABLE = "GAMESCOPE_LIMITER_FILE"

    @Suppress("FunctionName")
    private interface C : Library {
        fun unsetenv(name: String): Int
        fun getenv(name: String): String?
    }

    /** Before the first GL context: Mesa reads the variable once. The process's own environment, not Java's copy of it. */
    fun leave(): Boolean = runCatching {
        val c = Native.load("c", C::class.java)
        c.unsetenv(VARIABLE) == 0 && c.getenv(VARIABLE) == null
    }.getOrDefault(false)
}
