// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.desktop.streaming.NativeStream
import com.limelight.desktop.streaming.StreamWindowHost
import com.limelight.diag.DiagLog
import com.limelight.shell.StreamOutcome
import com.limelight.shell.StreamSession
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent

/**
 * The shell's stream requests (Context.startActivity of DelosStreamActivity): a [NativeStream] through the in-process engine in the
 * shell's own window ([active]), with the shell's own stream interface over the video. The shell comes back with the result through
 * the shared [StreamOutcome] as on Android.
 */
class LinuxStreams(private val app: Context) {
    /** The in-process stream the window shows instead of the shell, null when none runs. */
    internal var active by mutableStateOf<NativeStream?>(null)
        private set

    /**
     * Where a key of an HDR stream's own window goes (LinuxInput takes it as the DELOS window's): its AWT key code and location, down
     * or up, AWT's extended modifiers. UI thread.
     */
    @Volatile var windowKey: ((code: Int, location: Int, down: Boolean, modifiersEx: Int) -> Unit)? = null

    /** The DELOS window (LinuxInput): an HDR stream's window opens on its display. */
    @Volatile var window: java.awt.Window? = null

    private val host = object : StreamWindowHost {
        override val window: java.awt.Window? get() = this@LinuxStreams.window
        override fun key(code: Int, location: Int, down: Boolean, modifiersEx: Int) {
            windowKey?.invoke(code, location, down, modifiersEx)
        }
    }

    /** Starts the stream [intent] asks for; a request while one runs is ignored (Android's stream activity is single-top). */
    fun start(intent: Intent) {
        if (StreamSession.instance != null) {
            DiagLog.w("Stream", "A stream request arrived while a stream runs; ignored") // l10n-ignore
            return
        }
        // The core bridge loads at startup (runLinuxShell); a bridge that did not load fails the stream's start on the result screen
        val stream = NativeStream(app, intent, host = host) { ended ->
            if (StreamSession.instance === ended) StreamSession.instance = null
            if (active === ended) active = null
        }
        StreamSession.instance = stream
        stream.start()
        active = stream
    }
}
