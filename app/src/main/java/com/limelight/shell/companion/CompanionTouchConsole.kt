package com.limelight.shell.companion

import kotlin.math.max

/**
 * The touchpad of a console, 1:1 as a DualSense's: up to two fingers go out as the places they touch, nothing moves on its own. The panel cannot be pressed down,
 * so a tap is one press of the touchpad button at its place (the finger stays on the console's pad until the button is up again: games read where the press was),
 * and a finger that holds still for [HOLD_MS] holds the button until it lifts.
 */
internal class ConsolePad(private val touch: StreamTouch) : TouchPad {
    override var haptics: TouchHaptics = NoTouchHaptics
    override var deadline = TouchPad.NEVER
        private set

    private val fingers = Fingers(FINGERS)
    private var width = 1f
    private var height = 1f

    /** The only finger of the gesture so far, still where it landed: a tap or a hold may come of it. */
    private var still = Fingers.NOBODY

    /** The finger that holds the button, and since when. */
    private var holder = Fingers.NOBODY
    private var pressedAt = 0L

    /** The finger of a tap: it has lifted, but its press is still down. */
    private var tapped = Fingers.NOBODY

    override val pressed get() = holder != Fingers.NOBODY || tapped != Fingers.NOBODY

    override fun resize(width: Float, height: Float) {
        this.width = max(width, 1f)
        this.height = max(height, 1f)
    }

    override fun down(time: Long, id: Long, x: Float, y: Float) {
        settle(time)
        endTap()
        val place = fingers.add(id, x, y)
        if (place < 0) return
        send(ContactPhase.DOWN, place)
        if (fingers.count == 1) {
            still = id
            deadline = time + HOLD_MS
        } else {
            unsettle()
        }
    }

    override fun place(id: Long, x: Float, y: Float) {
        val place = fingers.of(id)
        if (place < 0 || id == tapped || (fingers.x[place] == x && fingers.y[place] == y)) return
        fingers.x[place] = x
        fingers.y[place] = y
        send(ContactPhase.MOVE, place)
        if (id == still && fingers.travel(place) > SLOP) unsettle()
    }

    override fun moved(time: Long, lifting: Boolean) = settle(time)

    override fun up(time: Long, id: Long) {
        settle(time)
        if (id == tapped || fingers.of(id) < 0) return
        when (id) {
            holder -> {
                holder = Fingers.NOBODY
                if (time - pressedAt < PRESS_MS) endAfter(id, pressedAt + PRESS_MS) else { touch.consoleButton(ConsoleButton.TOUCHPAD, false); lift(id) }
            }
            still -> {
                unsettle()
                press()
                endAfter(id, time + PRESS_MS)
            }
            else -> lift(id)
        }
    }

    override fun expire(time: Long) {
        val finger = still
        deadline = TouchPad.NEVER
        if (tapped != Fingers.NOBODY) endTap()
        else if (finger != Fingers.NOBODY) {
            still = Fingers.NOBODY
            holder = finger
            pressedAt = time
            press()
        }
    }

    override fun cancel() {
        still = Fingers.NOBODY
        deadline = TouchPad.NEVER
        if (pressed) touch.consoleButton(ConsoleButton.TOUCHPAD, false)
        holder = Fingers.NOBODY
        tapped = Fingers.NOBODY
        for (p in 0 until FINGERS) if (fingers.taken(p)) send(ContactPhase.UP, p)
        fingers.clear()
    }

    private fun settle(time: Long) { if (time >= deadline) expire(time) }

    /** It moves or is not alone: no tap and no hold comes of it any more. */
    private fun unsettle() {
        if (still == Fingers.NOBODY) return
        still = Fingers.NOBODY
        deadline = TouchPad.NEVER
    }

    private fun press() {
        touch.consoleButton(ConsoleButton.TOUCHPAD, true)
        haptics.click()
    }

    private fun endAfter(id: Long, time: Long) {
        tapped = id
        deadline = time
    }

    private fun endTap() {
        if (tapped == Fingers.NOBODY) return
        val finger = tapped
        tapped = Fingers.NOBODY
        deadline = TouchPad.NEVER
        touch.consoleButton(ConsoleButton.TOUCHPAD, false)
        lift(finger)
    }

    private fun lift(id: Long) {
        send(ContactPhase.UP, fingers.of(id))
        fingers.remove(id)
    }

    private fun send(phase: ContactPhase, place: Int) =
        touch.contact(phase, place, (fingers.x[place] / width).coerceIn(0f, 1f), (fingers.y[place] / height).coerceIn(0f, 1f))

    companion object {
        const val FINGERS = 2
        const val HOLD_MS = 350L

        /** How far a finger may get from where it landed and still tap or hold, units. */
        const val SLOP = 24f

        /** How long a tap keeps the button down: a few frames of a game. */
        const val PRESS_MS = 100L
    }
}

/** The console's buttons under the touchpad: which of them are down here, so that every one is let go once and none is forgotten. */
internal class ConsoleKeys(private val touch: StreamTouch) {
    private val down = BooleanArray(ConsoleButton.entries.size)

    fun press(button: ConsoleButton) = set(button, true)
    fun release(button: ConsoleButton) = set(button, false)
    fun releaseAll() = ConsoleButton.entries.forEach(::release)

    private fun set(button: ConsoleButton, on: Boolean) {
        if (down[button.ordinal] == on) return
        down[button.ordinal] = on
        touch.consoleButton(button, on)
    }
}
