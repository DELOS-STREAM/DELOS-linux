// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.shell.platform.SystemClock
import java.net.SocketTimeoutException

/**
 * Quit game after a stream: the PC keeps tearing the stream down for a while and refuses the quit until then, so it is asked again
 * (DelosStreamActivity's stop thread). A PC that went to sleep answers none of the tries, and a new stream waits until they are over.
 */
internal object QuitTries {
    private const val TRIES = 12
    /** How long after the first one Quit game still starts another try. */
    private const val TRIES_MS = 30_000L

    /** Whether the game was quit; else what the PC said ([refusal]), null when it did not answer or gave no reason. */
    class Result(val quit: Boolean, val refusal: String?)

    fun run(clock: () -> Long = SystemClock::elapsedRealtime, pause: (Long) -> Unit = Thread::sleep, quit: () -> Boolean): Result {
        var refusal: String? = null
        val lastTry = clock() + TRIES_MS
        var attempt = 0
        while (attempt < TRIES && clock() < lastTry) {
            pause(if (attempt == 0) 1000L else 1500L)
            refusal = try {
                if (quit()) return Result(true, null)
                null
            } catch (e: Exception) {
                // AppLaunchTitle.quitRefusal
                e.message?.takeIf { e !is SocketTimeoutException && it.isNotEmpty() }
            }
            attempt++
        }
        return Result(false, refusal)
    }
}
