package com.limelight.xbox

/**
 * The player's microphone in an XBOX stream (protocol 11): asked for once, with [offer], while the stream runs, and captured only while the
 * service took it, the player did not mute it and the stream is in front. [offer] says why it was refused, or null; [capture] opens the device's
 * microphone until it is closed, and says when nothing comes from it. Any thread may call.
 */
internal class XboxMicrophone(
    private val offer: () -> String?, private val capture: (failed: () -> Unit) -> AutoCloseable, private val refused: () -> Unit, private val log: XboxLog,
    /** Runs the offer beside the stream until it is closed. */
    private val beside: (() -> Unit) -> AutoCloseable,
) : AutoCloseable {
    enum class State { WAITING, ASKING, ON, UNAVAILABLE, CLOSED }

    @Volatile var state = State.WAITING
        private set

    @Volatile var muted = false
        set(value) { field = value; follow() }

    /** Whether the player sees the stream: another app in front, or a small window of it, does not hear him. */
    @Volatile var inFront = true
        set(value) { field = value; follow() }

    private var asking: AutoCloseable? = null
    private var capturing: AutoCloseable? = null
    private var captures = 0

    /** Asks the service, once. */
    fun start() {
        synchronized(this) {
            if (state != State.WAITING) return
            state = State.ASKING
        }
        val asked = beside {
            val problem = try {
                offer()
            } catch (e: XboxException) {
                e.message
            }
            answered(problem)
        }
        synchronized(this) { if (state == State.CLOSED) asked.close() else asking = asked }
    }

    private fun answered(problem: String?) {
        synchronized(this) {
            if (state != State.ASKING) return
            state = if (problem == null) State.ON else State.UNAVAILABLE
        }
        log.line(if (problem == null) "microphone: taken" else "microphone: not taken, the stream goes on without it: $problem")
        if (problem == null) follow() else refused()
    }

    /** Opens or closes the device's microphone, whichever is right now. */
    @Synchronized private fun follow() {
        val wanted = state == State.ON && !muted && inFront
        if (wanted == (capturing != null)) return
        log.line(if (wanted) "microphone: open" else "microphone: closed")
        if (wanted) {
            val number = ++captures
            capturing = capture { died(number) }
        } else {
            capturing?.close()
            capturing = null
        }
    }

    /** Capture [number] gives nothing: the player learns it from the menu, in this stream it is not tried again. */
    private fun died(number: Int) {
        synchronized(this) {
            if (state != State.ON || capturing == null || number != captures) return
            state = State.UNAVAILABLE
        }
        log.line("microphone: the device's gives nothing")
        follow()
    }

    override fun close() {
        synchronized(this) {
            state = State.CLOSED
            asking?.close()
            asking = null
        }
        follow()
    }
}
