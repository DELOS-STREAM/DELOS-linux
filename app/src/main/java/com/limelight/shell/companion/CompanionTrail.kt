package com.limelight.shell.companion

import kotlin.math.hypot

/**
 * The trail behind the fingers on the touch surface: the touched points smoothed, a ribbon that narrows with their age and is gone after [LIFE_MS]. Fed with
 * uptime ms and units of the companion's canvas. Its arrays are made once and used again: nothing is allocated while a finger moves or a frame is drawn.
 */
internal class TouchTrail {
    private class Stroke {
        var finger = Fingers.NOBODY
        val x = FloatArray(POINTS)
        val y = FloatArray(POINTS)
        val time = LongArray(POINTS)
        var first = 0
        var size = 0
        var lastX = 0f
        var lastY = 0f
        var lastTime = LONG_AGO

        fun begin(px: Float, py: Float, at: Long) {
            size = 0
            add(px, py, at)
        }

        fun add(px: Float, py: Float, at: Long) {
            if (size == POINTS) dropFirst()
            val i = (first + size++) % POINTS
            x[i] = px; y[i] = py; time[i] = at
            lastX = px; lastY = py; lastTime = at
        }

        fun dropFirst() {
            first = (first + 1) % POINTS
            size--
        }

        fun shows(at: Long) = size > 1 && at - lastTime < LIFE_MS
    }

    private val strokes = Array(STROKES) { Stroke() }

    // The ribbon being built, and the spare arrays its smoothing swaps with
    private var sx = FloatArray(POINTS * 4)
    private var sy = FloatArray(POINTS * 4)
    private var age = FloatArray(POINTS * 4)
    private var tx = FloatArray(POINTS * 4)
    private var ty = FloatArray(POINTS * 4)
    private var tAge = FloatArray(POINTS * 4)

    /** The middle line of the last [ribbon]. */
    val x get() = sx
    val y get() = sy

    /** Across the line at every point (a unit vector), and how wide the ribbon is there, 1 where the finger is now to 0 where it fades. */
    val acrossX = FloatArray(POINTS * 4)
    val acrossY = FloatArray(POINTS * 4)
    val wide = FloatArray(POINTS * 4)

    fun down(time: Long, id: Long, x: Float, y: Float) {
        // A stroke that shows nothing any more, else the one that has faded the most
        var best: Stroke? = null
        for (s in strokes) if (s.finger == Fingers.NOBODY && (best == null || s.lastTime < best.lastTime)) best = s
        best?.let { it.finger = id; it.begin(x, y, time) }
    }

    fun move(time: Long, id: Long, x: Float, y: Float) {
        for (s in strokes) if (s.finger == id) {
            val px = s.lastX + (x - s.lastX) * FOLLOW
            val py = s.lastY + (y - s.lastY) * FOLLOW
            if (hypot(px - s.lastX, py - s.lastY) < CLOSEST) return
            // After a rest the trail starts again from where the finger stayed
            if (time - s.lastTime >= LIFE_MS) s.begin(s.lastX, s.lastY, time)
            s.add(px, py, time)
            return
        }
    }

    /** The finger is gone; its trail still fades. */
    fun up(id: Long) { for (s in strokes) if (s.finger == id) s.finger = Fingers.NOBODY }

    /** Whether any of it still shows. */
    fun alive(time: Long): Boolean {
        for (s in strokes) if (s.shows(time)) return true
        return false
    }

    /** Lays out trail [stroke] as it is at [time] and returns its number of points, 0 when it shows nothing. */
    fun ribbon(stroke: Int, time: Long): Int {
        val s = strokes[stroke]
        if (!s.shows(time)) return 0
        while (s.size > 0 && time - s.time[s.first] >= LIFE_MS) s.dropFirst()
        if (s.size < 2) return 0
        var n = s.size
        for (j in 0 until n) {
            val i = (s.first + j) % POINTS
            sx[j] = s.x[i]; sy[j] = s.y[i]
            age[j] = (time - s.time[i]).coerceAtLeast(0) / LIFE_MS.toFloat()
        }
        repeat(2) { n = smooth(n) }
        for (j in 0 until n) {
            val a = if (j > 0) j - 1 else 0
            val b = if (j < n - 1) j + 1 else j
            val dx = sx[b] - sx[a]
            val dy = sy[b] - sy[a]
            val d = hypot(dx, dy).let { if (it == 0f) 1f else it }
            acrossX[j] = -dy / d
            acrossY[j] = dx / d
            val left = 1f - age[j]
            wide[j] = left * left * (3f - 2f * left)
        }
        return n
    }

    /** Cuts every corner (Chaikin): n points become 2n. */
    private fun smooth(n: Int): Int {
        cut(0, 0, 0f, 0)
        for (j in 0 until n - 1) {
            cut(j, j + 1, .25f, 2 * j + 1)
            cut(j, j + 1, .75f, 2 * j + 2)
        }
        cut(n - 1, n - 1, 0f, 2 * n - 1)
        val x = sx; sx = tx; tx = x
        val y = sy; sy = ty; ty = y
        val a = age; age = tAge; tAge = a
        return 2 * n
    }

    /** Point [to] of the smoother line: [f] of the way from point [a] to point [b]. */
    private fun cut(a: Int, b: Int, f: Float, to: Int) {
        tx[to] = sx[a] + (sx[b] - sx[a]) * f
        ty[to] = sy[a] + (sy[b] - sy[a]) * f
        tAge[to] = age[a] + (age[b] - age[a]) * f
    }

    companion object {
        const val LIFE_MS = 420L

        /** Trails that fade at the same time: two fingers and the last few of quick strokes. */
        const val STROKES = 6

        /** The points of one trail: one every frame of its life, on a fast panel too. */
        const val POINTS = 96

        /** How much of the way to the finger a point takes, and the least way between two points. */
        const val FOLLOW = .6f
        const val CLOSEST = 3f
    }
}

/** What the touch surface draws of the fingers: a soft glow under each of two and the [trail] behind them. With [reduced] motion only the glow, there at once and gone at once. */
internal class TouchMarks(private val reduced: Boolean) {
    val trail = TouchTrail()
    private val finger = LongArray(GLOWS) { Fingers.NOBODY }
    private val lifted = LongArray(GLOWS) { LONG_AGO }
    val x = FloatArray(GLOWS)
    val y = FloatArray(GLOWS)

    fun down(time: Long, id: Long, px: Float, py: Float) {
        // The glow that has faded the most
        var free = -1
        for (g in 0 until GLOWS) if (finger[g] == Fingers.NOBODY && (free < 0 || lifted[g] < lifted[free])) free = g
        if (free < 0) return
        finger[free] = id
        x[free] = px
        y[free] = py
        if (!reduced) trail.down(time, id, px, py)
    }

    fun move(time: Long, id: Long, px: Float, py: Float) {
        val g = finger.indexOf(id)
        if (g < 0) return
        x[g] = px
        y[g] = py
        if (!reduced) trail.move(time, id, px, py)
    }

    fun up(time: Long, id: Long) {
        val g = finger.indexOf(id)
        if (g < 0) return
        finger[g] = Fingers.NOBODY
        lifted[g] = if (reduced) LONG_AGO else time
        trail.up(id)
    }

    fun clear(time: Long) { for (g in 0 until GLOWS) if (finger[g] != Fingers.NOBODY) up(time, finger[g]) }

    fun glow(g: Int, time: Long): Float = if (finger[g] != Fingers.NOBODY) 1f else (1f - (time - lifted[g]) / FADE_MS).coerceIn(0f, 1f)

    /** Whether the next frame differs from this one with no finger moving. */
    fun fading(time: Long): Boolean {
        for (g in 0 until GLOWS) if (finger[g] == Fingers.NOBODY && glow(g, time) > 0f) return true
        return trail.alive(time)
    }

    companion object {
        const val GLOWS = 2
        const val FADE_MS = 250f
    }
}
