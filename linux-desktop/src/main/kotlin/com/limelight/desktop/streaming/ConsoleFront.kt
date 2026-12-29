// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.console.ConsoleConnection
import com.limelight.ps.PsConnection

/**
 * Tells a stream's console whether the stream is in front, also when that changed while there was none yet: a console hears the microphone
 * only then. Any thread.
 */
internal class ConsoleFront {
    private var console: ConsoleConnection? = null
    private var inFront = true

    @Synchronized fun changed(inFront: Boolean) {
        this.inFront = inFront
        tell()
    }

    @Synchronized fun take(console: ConsoleConnection) {
        this.console = console
        tell()
    }

    private fun tell() {
        val console = console ?: return
        console.setInFront(inFront)
        (console as? PsConnection)?.setMicrophoneInFront(inFront)
    }
}
