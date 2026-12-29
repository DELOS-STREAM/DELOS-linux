package com.limelight.shell.ui

/**
 * What this device can draw of a tunnel: all of it; fewer particles; or none ([calm]), when even with a quarter of them it stays under about
 * 30 frames a second. Measured on the tunnel's own frames, never by a list of devices. A frame is behind when another one had to be left out,
 * because the one before it took too long: a slow display or a busy interface is not the tunnel's fault.
 *
 * The particles go a few in every frame, so nothing is seen to jump. The next flight tries one step more again: a device may only have been
 * busy. Particles are independent of each other: the first ones of them are as evenly spread as all.
 */
internal class TunnelBudget(private val all: Int = TunnelScenes.DUST) {
    /** How many particles to draw now. */
    var count = all
        private set

    /** The tunnel is too much for this device, in this flight ([CalmTunnel] decides about later ones). */
    var calm = false
        private set

    /** This flight was judged and kept the pace. */
    var held = false
        private set
    private var aim = all
    private var last = 0L
    private var frames = 0
    private var late = 0
    private var time = 0L
    private var settling = true

    /** Looks in a row that no particle less could help; any look that holds the pace ends them, also in a later flight: many are too short for two. */
    private var slow = 0

    /** Looks in a row that held the pace, in this flight. */
    private var good = 0

    /** A flight begins: its first frames, with a program that is new to the GPU, tell nothing. */
    fun begin() {
        aim = minOf(all, (aim / STEP).toInt())
        count = aim
        last = 0L
        if (calm) slow = 0
        calm = false
        held = false
        good = 0
        look(settle = true)
    }

    /** One more frame is due at [now], in ns; [behind]: at least one was left out before it; [opening]: into the stream, where a tunnel is never given up. */
    fun frame(now: Long, behind: Boolean, opening: Boolean = false) {
        // One long hiccup is not a slow tunnel
        val took = if (last == 0L) 0L else (now - last).coerceIn(0L, LONGEST_NS)
        last = now
        if (count > aim) count = maxOf(aim, count - maxOf(1, (all * took / FADE_NS).toInt()))
        frames++
        time += took
        if (behind) late++
        if (settling) {
            if (frames >= SETTLE || time >= LOOK_NS) look(settle = false)
            return
        }
        if (frames < WINDOW && time < LOOK_NS) return
        judge(opening)
    }

    private fun judge(opening: Boolean) {
        val least = all / LEAST
        val average = time / frames
        val tooSlow = late * 2 >= frames && average > SLOW_NS
        val hopeless = tooSlow && average > HOPELESS_NS
        if (tooSlow) {
            good = 0
            if (!opening && (hopeless || aim <= least)) calm = ++slow >= LOOKS || calm
        } else {
            slow = 0
            // What has opened costs nothing, so the opening proves nothing
            if (!opening) held = ++good >= LOOKS || held
        }
        val fewer = late > 0 && late * 5 >= frames && aim > least
        // Where every frame is too long the walls are the cost, so the particles need not go step by step
        if (fewer) aim = if (tooSlow) least else maxOf(least, (aim * STEP).toInt())
        look(settle = fewer && !hopeless)
    }

    private fun look(settle: Boolean) {
        settling = settle
        frames = 0
        late = 0
        time = 0L
    }

    private companion object {
        /** One look: about three quarters of a second at 60 Hz, a second where the frames are longer. */
        const val WINDOW = 45
        const val LOOK_NS = 1_000_000_000L
        /** Frames that do not count: at the beginning of a flight, and while particles go. */
        const val SETTLE = 30
        const val STEP = .66f
        /** At the least a quarter of the particles stays, about as many as the tunnels had before. */
        const val LEAST = 4
        /** All particles would go in this time. */
        const val FADE_NS = 1_000_000_000L
        /** Longer frames than these, on average: under about 30 a second; and so far from it that particles cannot matter. */
        const val SLOW_NS = 36_000_000L
        const val HOPELESS_NS = 80_000_000L
        /** What one frame counts for at the most. */
        const val LONGEST_NS = 250_000_000L
        /** So many in a row decide. */
        const val LOOKS = 2
    }
}
