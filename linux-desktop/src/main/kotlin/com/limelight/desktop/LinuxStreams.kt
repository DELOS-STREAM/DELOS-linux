// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.desktop.input.SdlKeys
import com.limelight.desktop.streaming.NativeStream
import com.limelight.desktop.streaming.StreamWindowHost
import com.limelight.diag.DiagLog
import com.limelight.shell.StreamOutcome
import com.limelight.shell.StreamSession
import com.limelight.shell.StreamStops
import java.awt.EventQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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
     * Where a key of an HDR stream's own window goes (LinuxInput takes it as the DELOS window's): its AWT key code and location (and
     * Android's key code where AWT has none), down or up, AWT's extended modifiers. UI thread.
     */
    @Volatile var windowKey: ((key: SdlKeys.AwtKey, down: Boolean, modifiersEx: Int) -> Unit)? = null

    /** Where text an HDR stream's own window typed goes (Steam's on-screen keyboard; LinuxInput hands it to the stream). UI thread. */
    @Volatile var windowText: ((String) -> Unit)? = null

    /** The DELOS window (LinuxInput): an HDR stream's window opens on its display. */
    @Volatile var window: java.awt.Window? = null

    private val host = object : StreamWindowHost {
        override val window: java.awt.Window? get() = this@LinuxStreams.window
        override fun key(key: SdlKeys.AwtKey, down: Boolean, modifiersEx: Int) {
            windowKey?.invoke(key, down, modifiersEx)
        }

        override fun text(text: String) {
            windowText?.invoke(text)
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

    /**
     * DELOS went to the background while the player still streams (the window minimised, Steam's menus over it in Game Mode): a
     * console stream keeps its session and ends ([NativeStream.park]); a PC stream goes on. UI thread.
     */
    fun background() { active?.park() }

    companion object {
        /** How long DELOS's exit waits for a running stream's stop (LiStopConnection takes a few hundred milliseconds). */
        const val EXIT_STOP_MS = 3_000L

        /**
         * DELOS is closing (the window's close button, Alt+F4, Steam's Exit game, the process being terminated) while a stream may run:
         * the stream ends as DelosStreamActivity.onStop ends it (stopConnection, the game keeps running on the PC), the keys, buttons
         * and pad the PC holds let go first ([NativeStream.finish]), and the exit waits for the stop ([StreamStops]) at most [timeoutMs].
         * Any thread: the stream finishes on the window's thread when that answers within the time, else here. Returns whether every
         * stop ended in time.
         */
        fun endForExit(timeoutMs: Long = EXIT_STOP_MS): Boolean {
            val deadline = System.nanoTime() + timeoutMs * 1_000_000
            StreamSession.instance?.let { stream ->
                DiagLog.i("Stream", "DELOS is closing: the stream ends") // l10n-ignore
                if (EventQueue.isDispatchThread()) stream.finish()
                else {
                    val finished = CountDownLatch(1)
                    EventQueue.invokeLater { try { stream.finish() } finally { finished.countDown() } }
                    if (!finished.await(timeoutMs, TimeUnit.MILLISECONDS)) stream.finish()
                }
            }
            return StreamStops.awaitIdle { System.nanoTime() < deadline }.also { stopped ->
                if (!stopped) DiagLog.w("Stream", "DELOS closed before the stream's stop ended") // l10n-ignore
            }
        }
    }
}
