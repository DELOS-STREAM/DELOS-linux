package com.limelight.xbox

/**
 * Plays the console's rumbles (9.6) through [play], which holds a level until the next one: an effect ends by itself after its duration, a
 * repeated one starts again after its pause, and a new effect of the same controller takes its place. All motors at 0 are a stop, whatever
 * times come with it. Games send 2550 ms with 235 repeats, the controllers' way to say "until I say otherwise" (ten minutes): it is held in
 * long pieces, so the motors do not start anew every 2.5 s.
 */
internal class XboxRumblePlayer(private val clock: XboxClock, private val play: (pad: Int, left: Int, right: Int, leftTrigger: Int, rightTrigger: Int) -> Unit) : AutoCloseable {
    private val pending = arrayOfNulls<AutoCloseable>(XboxChannels.MAX_CONTROLLERS)
    private val playing = BooleanArray(XboxChannels.MAX_CONTROLLERS)
    private var closed = false

    @Synchronized
    fun rumble(rumble: XboxRumble) {
        if (closed || rumble.pad !in pending.indices) return
        pending[rumble.pad]?.close()
        pending[rumble.pad] = null
        if (rumble.left == 0 && rumble.right == 0 && rumble.leftTrigger == 0 && rumble.rightTrigger == 0 || rumble.durationMs == 0) still(rumble.pad)
        else cycle(rumble, rumble.repeat)
    }

    private fun cycle(rumble: XboxRumble, repeats: Int) {
        playing[rumble.pad] = true
        play(rumble.pad, level(rumble.left), level(rumble.right), level(rumble.leftTrigger), level(rumble.rightTrigger))
        lateinit var own: AutoCloseable
        fun later(ms: Int, action: () -> Unit) {
            own = clock.later(ms.toLong()) { synchronized(this) { if (!closed && pending[rumble.pad] === own) action() } }
            pending[rumble.pad] = own
        }
        val joined = if (rumble.delayMs == 0) minOf(repeats, HELD_MS / rumble.durationMs) else 0
        later(rumble.durationMs * (1 + joined)) {
            val left = repeats - joined
            if (left > 0 && rumble.delayMs == 0) cycle(rumble, left - 1)
            else {
                still(rumble.pad)
                pending[rumble.pad] = null
                if (left > 0) later(rumble.delayMs) { cycle(rumble, left - 1) }
            }
        }
    }

    private fun still(pad: Int) {
        if (!playing[pad]) return
        playing[pad] = false
        play(pad, 0, 0, 0, 0)
    }

    /** Percent to the 16 bits of the app's motors. */
    private fun level(percent: Int) = percent.coerceIn(0, 100) * 65535 / 100

    @Synchronized
    override fun close() {
        closed = true
        for (pad in pending.indices) {
            pending[pad]?.close()
            pending[pad] = null
            still(pad)
        }
    }

    private companion object {
        /** The app's motors stop by themselves after 60 s (RumblePlayback): a longer effect is played again before that. */
        const val HELD_MS = 25_000
    }
}
