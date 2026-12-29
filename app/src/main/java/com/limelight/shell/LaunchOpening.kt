package com.limelight.shell

import com.limelight.binding.audio.LaunchSound
import com.limelight.binding.video.LaunchArrival
import com.limelight.binding.video.LaunchFlow
import com.limelight.binding.video.LaunchVideo

/** What the loader's last act works with: the stream's pictures, the effect they arrive with, and the opening of the scene. */
internal interface LaunchDoor {
    /** Milliseconds on any clock that does not jump. */
    fun now(): Long

    /** The stream ends, so nothing opens any more. */
    val finishing: Boolean

    /** A black loader (a return into a kept console session): it goes with the first picture, without an opening. */
    val quiet: Boolean

    fun video(): LaunchVideo

    val arrivalReady: Boolean
    val arrivalComplete: Boolean
    val arrivalError: String?
    fun arrival(progress: Float)
    fun arrivalFailed(error: String)

    /** A few milliseconds. */
    suspend fun pause()

    /** Runs the opening from 0 to 1 in one go, whatever happens to the stream meanwhile, and tells each step. */
    suspend fun open(step: (Float) -> Unit)
}

/**
 * The end of a start: waits until the stream really runs ([LaunchFlow]) and the arrival's effect has shown a picture, all of it while the
 * tunnel flies on, and then opens in one go. Nothing waits inside the opening: what is not ready when it begins is left out.
 */
internal class LaunchOpening(
    private val door: LaunchDoor,
    private val effect: Boolean,
    /** The game's sound, which rises with the opening from [pictureFrom] on, where the picture is first seen; asked at each step, as a tunnel may have given way to the calm scene. */
    private val sound: LaunchSound.Hold,
    private val pictureFrom: () -> Float,
) {
    private val flow = LaunchFlow()
    private val connectedAt = door.now()
    private var firstAt = -1L
    private var runningAt = -1L
    private var readyAt = -1L
    private var openedAt = -1L
    private var doneAt = -1L
    private var fullAt = -1L
    /** Why the effect did not take part; null: it did, or was not asked for. */
    private var leftOut: String? = null

    /** [opening]: called once, right before the scene opens. False when the stream ended first. */
    suspend fun run(inputOnly: Boolean, opening: () -> Unit): Boolean = try {
        open(inputOnly, opening)
    } finally {
        // Whatever happened: only a stream that ends may stay silent
        if (!door.finishing) full()
    }

    private fun full() {
        sound.full()
        if (fullAt < 0) fullAt = door.now()
    }

    private suspend fun open(inputOnly: Boolean, opening: () -> Unit): Boolean {
        val effect = !inputOnly && awaitStream() ?: return false
        if (door.quiet) return true
        opening()
        openedAt = door.now()
        door.open {
            val from = pictureFrom()
            sound.opening(it, from)
            // The effect rests until [LaunchArrival.DRAWN_FROM] behind a tunnel; a scene that hides nothing would show a picture that stands
            if (effect) door.arrival(if (from > 0f) it else maxOf(it, LaunchArrival.DRAWN_FROM))
        }
        doneAt = door.now()
        full()
        if (effect) handOver()
        return true
    }

    /** Whether the effect takes part, or null when the stream ended. */
    private suspend fun awaitStream(): Boolean? {
        var warmFrom = -1L
        var starts = 0
        while (!door.finishing) {
            val now = door.now()
            val video = door.video()
            val state = flow.at(now, video)
            // A decoder that started again has its effect prepared anew, in a time of its own
            if (video.starts != starts) {
                starts = video.starts
                if (warmFrom >= 0) warmFrom = now
            }
            if (firstAt < 0) firstAt = flow.firstMs
            if (door.quiet && firstAt >= 0) return false
            if (effect && warmFrom < 0 && state != LaunchFlow.State.WAITING) {
                warmFrom = now
                door.arrival(0f)
            }
            val failed = effect && door.arrivalError != null
            val ready = effect && !failed && warmFrom >= 0 && door.arrivalReady
            if (ready && readyAt < 0) readyAt = now
            if (state == LaunchFlow.State.RUNNING) {
                if (runningAt < 0) runningAt = now
                if (ready) return true
                if (!effect || failed || now - warmFrom >= LaunchArrival.READY_WAIT_MS) {
                    if (effect) giveUp(door.arrivalError ?: "Arrival preparation timed out") // l10n-ignore
                    return false
                }
            }
            door.pause()
        }
        return null
    }

    /** The scene is open and hides nothing any more; the effect gives the picture back. */
    private suspend fun handOver() {
        door.arrival(1f)
        while (!door.finishing && !door.arrivalComplete) {
            val error = door.arrivalError ?: "Arrival handover timed out".takeIf { door.now() - doneAt >= LaunchArrival.COMPLETE_WAIT_MS } // l10n-ignore
            if (error != null) return giveUp(error)
            door.pause()
        }
    }

    private fun giveUp(error: String) {
        leftOut = error
        door.arrivalFailed(error)
    }

    /** One line for the log: when each step came, in ms after the connection, which stood [sinceLaunchMs] after the launch. */
    fun line(sinceLaunchMs: Long): String = buildString {
        fun step(name: String, at: Long) = append(", $name ").append(if (at < 0) "never" else "+${at - connectedAt}") // l10n-ignore
        append("Start: connected after $sinceLaunchMs ms") // l10n-ignore
        step("first picture", firstAt) // l10n-ignore
        step("running", runningAt) // l10n-ignore
        if (effect) step("effect ready", readyAt) // l10n-ignore
        step("opened", openedAt) // l10n-ignore
        step("done", doneAt) // l10n-ignore
        step("full sound", fullAt) // l10n-ignore
        if (effect) append(", effect ").append(leftOut?.let { if (openedAt < 0 || doneAt < 0 || readyAt < 0) "left out: $it" else "ended with: $it" } ?: if (doneAt < 0) "never shown" else "shown") // l10n-ignore
    }
}
