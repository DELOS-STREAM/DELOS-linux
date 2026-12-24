package com.limelight.shell.companion

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * The way that is left after a flick, like the Steam Deck's trackball: the speed fades exponentially with the time constant of [TouchGlide.tauMs]. Every step is
 * the exact way since the last one, so a flick rolls equally far at every frame rate.
 */
internal class Glide {
    private var tau = 0f
    private var last = 0L
    private var vx = 0f
    private var vy = 0f

    /** The last step ([advance]), in units. */
    var dx = 0f
        private set
    var dy = 0f
        private set

    val active get() = tau > 0f

    /** Units per ms. */
    val speed get() = hypot(vx, vy)

    /** Rolls on from [vx], [vy] units per ms; not from a finger that was hardly moving, and not at all with [tauMs] 0. */
    fun start(time: Long, vx: Float, vy: Float, tauMs: Int) {
        this.vx = vx
        this.vy = vy
        last = time
        tau = if (speed >= FROM) tauMs.toFloat() else 0f
    }

    fun stop() { tau = 0f }

    fun advance(time: Long) {
        // A frame that comes very late makes the roll last longer instead of the pointer jump
        val dt = (time - last).coerceIn(0, MAX_STEP_MS)
        last = time
        val fade = exp(-dt / tau)
        dx = vx * tau * (1f - fade)
        dy = vy * tau * (1f - fade)
        vx *= fade
        vy *= fade
        if (speed < REST) tau = 0f
    }

    companion object {
        /** The speed a roll starts from and the one it rests at, units per ms. */
        const val FROM = .35f
        const val REST = .02f
        const val MAX_STEP_MS = 40L
    }
}

/**
 * The touchpad of a PC: one finger moves the pointer (faster fingers move it further), a tap clicks left, a tap of two fingers right, two fingers scroll, and a
 * tap followed by a touch holds the left button until that finger lifts. After a flick the pointer or the page rolls on ([Glide]) until the next touch.
 *
 * What is held is always known here ([click], [holder]) and let go on every way out: the finger lifts, the next touch, [cancel].
 */
internal class PointerPad(private val touch: StreamTouch) : TouchPad {
    var settings = CompanionTouchSettings()
    override var haptics: TouchHaptics = NoTouchHaptics
    override var deadline = TouchPad.NEVER
        private set

    private val fingers = Fingers(PLACES)
    private val glide = Glide()
    private val ticks = TouchTicks()

    // Where each finger was at the last event
    private val fromX = FloatArray(PLACES)
    private val fromY = FloatArray(PLACES)

    // The gesture: when it began and with which finger, the most fingers it had, how far one got from where it landed, whether it moves anything yet
    private var start = 0L
    private var first = Fingers.NOBODY
    private var most = 0
    private var far = 0f
    private var moving = false

    /** The speed of the fingers, units per ms, smoothed over [SMOOTH_MS]; and when they last moved. */
    private var vx = 0f
    private var vy = 0f
    private var lastMove = 0L

    private var lastTap = LONG_AGO

    /** The touch after a tap: it holds the left button as soon as it moves or stays, unless a second finger comes ([SECOND_FINGER_MS]). */
    private var armed = false

    /** The finger that holds the left button. */
    private var holder = Fingers.NOBODY
    private var held = false
    private var click = Click.NONE

    // What is left of a pixel or a wheel unit: slow moves add up instead of being lost
    private var restX = 0f
    private var restY = 0f
    private var restScroll = 0f
    private var waitX = 0f
    private var waitY = 0f

    private enum class Click { NONE, LEFT, RIGHT }

    override fun down(time: Long, id: Long, x: Float, y: Float) {
        settle(time)
        glide.stop()
        endClick()
        if (fingers.count == 0) {
            start = time
            first = id
            most = 0
            far = 0f
            moving = false
            held = false
            waitX = 0f
            waitY = 0f
            armed = settings.tapClicks && time - lastTap < DOUBLE_TAP_MS
            if (armed) deadline = time + SECOND_FINGER_MS
        } else {
            disarm()
        }
        val place = fingers.add(id, x, y)
        if (place < 0) return
        fromX[place] = x
        fromY[place] = y
        most = max(most, fingers.count)
        vx = 0f
        vy = 0f
        lastMove = time
    }

    override fun place(id: Long, x: Float, y: Float) {
        val place = fingers.of(id)
        if (place < 0) return
        fingers.x[place] = x
        fingers.y[place] = y
    }

    override fun moved(time: Long, lifting: Boolean) {
        settle(time)
        val count = fingers.count
        if (count == 0) return
        var dx = 0f
        var dy = 0f
        for (p in 0 until PLACES) if (fingers.taken(p)) {
            dx += fingers.x[p] - fromX[p]
            dy += fingers.y[p] - fromY[p]
            fromX[p] = fingers.x[p]
            fromY[p] = fingers.y[p]
            far = max(far, fingers.travel(p))
        }
        if (dx == 0f && dy == 0f) return
        // The finger that stays behind when the other one has lifted moves nothing
        if (count < most && holder == Fingers.NOBODY) return
        dx /= count
        dy /= count
        if (!lifting) {
            val dt = (time - lastMove).coerceAtLeast(1)
            lastMove = time
            val share = min(dt / SMOOTH_MS, 1f)
            vx += (dx / dt - vx) * share
            vy += (dy / dt - vy) * share
        }
        if (!moving) {
            if (far <= MOVE_SLOP && time - start < TAP_MS) return
            moving = true
        }
        if (armed) hold()
        go(time, dx, dy, hypot(vx, vy), scrolls = most > 1 && !held)
    }

    override fun up(time: Long, id: Long) {
        settle(time)
        if (fingers.remove(id) < 0) return
        if (id == holder) letGo()
        if (fingers.count > 0) return
        // Nothing of the finger's own way is left for the roll
        send(1f)
        disarm()
        val short = time - start < TAP_MS && far <= TAP_SLOP
        lastTap = LONG_AGO
        when {
            held -> if (short) lastTap = time
            short && settings.tapClicks -> when (most) {
                1 -> { click(Click.LEFT, time); lastTap = time }
                2 -> click(Click.RIGHT, time)
            }
            // The two fingers of a scroll never lift at the same moment
            most > 1 -> if (time - lastMove < LIFT_TWO_MS) glide.start(time, 0f, vy, settings.glide.tauMs)
            time - lastMove < LIFT_MS -> glide.start(time, vx, vy, settings.glide.tauMs)
        }
    }

    override fun expire(time: Long) {
        if (click != Click.NONE) endClick() else if (armed) hold()
        deadline = TouchPad.NEVER
    }

    override fun frame(time: Long): Boolean {
        if (!glide.active) return false
        glide.advance(time)
        go(time, glide.dx, glide.dy, glide.speed, scrolls = most > 1, rolls = true)
        return glide.active
    }

    override fun cancel() {
        glide.stop()
        endClick()
        disarm()
        letGo()
        fingers.clear()
        lastTap = LONG_AGO
    }

    /** What was due before [time] happens first, also when the timer comes late. */
    private fun settle(time: Long) { if (time >= deadline) expire(time) }

    private fun click(button: Click, time: Long) {
        click = button
        haptics.click()
        touch.mouseButton(right = button == Click.RIGHT, down = true)
        deadline = time + CLICK_MS
    }

    private fun endClick() {
        if (click == Click.NONE) return
        touch.mouseButton(right = click == Click.RIGHT, down = false)
        click = Click.NONE
        deadline = TouchPad.NEVER
    }

    private fun disarm() {
        if (!armed) return
        armed = false
        deadline = TouchPad.NEVER
    }

    private fun hold() {
        disarm()
        holder = first
        held = true
        haptics.click()
        touch.mouseButton(right = false, down = true)
    }

    private fun letGo() {
        if (holder == Fingers.NOBODY) return
        holder = Fingers.NOBODY
        touch.mouseButton(right = false, down = false)
    }

    /** Moves the pointer by [share] of the way that waits, in whole pixels. */
    private fun send(share: Float) {
        restX += waitX * share
        restY += waitY * share
        waitX -= waitX * share
        waitY -= waitY * share
        val x = restX.toInt()
        val y = restY.toInt()
        if (x == 0 && y == 0) return
        restX -= x
        restY -= y
        touch.moveMouse(x, y)
    }

    /** The fingers, or the roll after them, went [dx], [dy] at [speed]. */
    private fun go(time: Long, dx: Float, dy: Float, speed: Float, scrolls: Boolean, rolls: Boolean = false) {
        if (scrolls) {
            restScroll += dy * SCROLL * (if (settings.naturalScroll) 1 else -1)
            val amount = restScroll.toInt()
            if (amount != 0) {
                restScroll -= amount
                touch.scroll(amount)
            }
            ticks.travelled(haptics, time, abs(dy))
        } else {
            val gain = gain(speed, rolls) * settings.speed / 100f
            // A slow finger trembles and the panel measures it to the pixel: part of each small step waits for the next one, so the trembling cancels out
            waitX += dx * gain
            waitY += dy * gain
            // The roll is even by itself
            send(if (rolls) 1f else steady(speed))
            ticks.travelled(haptics, time, hypot(dx, dy))
        }
    }

    companion object {
        private const val PLACES = 5

        /**
         * Pixels of the PC's screen for one unit of the finger at 100 %, by its speed in units per ms, put together from what the owner liked best of four
         * curves (2026-12-23): [SLOW] for a gentle finger, from [MIDDLE_AT] on 1 and more the faster it goes ([TWICE_AT]), a swipe at most [FAST]. While the finger
         * is on the panel all but the gentle end is [HELD] of that; the roll after it is not.
         */
        const val SLOW = .66f
        const val FAST = 1.5f
        const val SLOW_TO = .08f
        const val MIDDLE_AT = .5f
        const val TWICE_AT = 1.56f
        const val HELD = .8f

        fun gain(speed: Float, rolls: Boolean = false): Float {
            val x = ((speed - SLOW_TO) / (MIDDLE_AT - SLOW_TO)).coerceIn(0f, 1f)
            val full = min(1f + speed / TWICE_AT, FAST) * (if (rolls) 1f else HELD)
            return SLOW + (full - SLOW) * x * x * (3f - 2f * x)
        }

        /** The share of a step that goes out at once, the rest joins the next one: [STEADY] at a crawl, [SMOOTH] from [MIDDLE_AT] on (owner, 2026-12-23). */
        const val STEADY = .4f
        const val SMOOTH = .85f

        fun steady(speed: Float): Float = STEADY + (SMOOTH - STEADY) * min(speed / MIDDLE_AT, 1f)

        /** Wheel units for one unit of the fingers: the page follows them closely where a notch (120) is about 100 pixels. */
        const val SCROLL = 1.6f

        /** A tap: shorter than this and never further than this from where it landed (Android's touch slop on the AYN Thor's panel). */
        const val TAP_MS = 300L
        const val TAP_SLOP = 20f

        /** How far a finger gets before it moves anything; one that has stayed longer than a tap moves it at once. */
        const val MOVE_SLOP = 8f

        /** A touch this soon after a tap holds the button; how long it waits for a second finger, which makes it a scroll. */
        const val DOUBLE_TAP_MS = 280L
        const val SECOND_FINGER_MS = 100L

        /** How long a click stays down: games that read the button once a frame see it too. */
        const val CLICK_MS = 50L

        /** A finger that rested this long before it lifted does not flick. */
        const val LIFT_MS = 60L
        const val LIFT_TWO_MS = 110L

        const val SMOOTH_MS = 40f
    }
}
