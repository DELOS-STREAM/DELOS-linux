package com.limelight.shell.companion

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.Composable
import kotlin.math.hypot

/** The buttons of a console's pad the touchpad page presses. */
internal enum class ConsoleButton { CREATE, PS, OPTIONS, TOUCHPAD }

/** What a finger on a console's touchpad does. */
internal enum class ContactPhase { DOWN, MOVE, UP }

/**
 * What the Companion Screen's touchpad does in the running stream ([StreamCommands.touch]): a PC takes the mouse, a console the contacts and its own buttons,
 * each ignores the other's. Whoever presses something here also lets it go ([PointerPad], [ConsolePad], [ConsoleKeys]): nothing else does it for them.
 */
internal interface StreamTouch {
    /** Moves the PC's pointer by whole pixels of its screen. */
    fun moveMouse(dx: Int, dy: Int) {}

    /** Turns the PC's wheel: 120 is one notch, positive away from the player (the page moves down). */
    fun scroll(amount: Int) {}

    fun mouseButton(right: Boolean, down: Boolean) {}

    /** A finger on the console's touchpad: [finger] is 0 or 1 and stays the finger's, [x] and [y] from 0 to 1 over the pad. */
    fun contact(phase: ContactPhase, finger: Int, x: Float, y: Float) {}

    fun consoleButton(button: ConsoleButton, down: Boolean) {}

    /** A game's rumble plays on this device's motor: a tick now would end it. */
    val motorBusy: Boolean get() = false
}

/** What the Companion Screen is felt with: every touch answers with a click of its own weight. */
internal interface TouchHaptics {
    /** A short click along the way of the finger or the roll. */
    fun tick()

    /** A button, a tab, a switch or a key goes down. */
    fun key()

    /** The touchpad clicks: a tap, a button held by the finger, a console's pad. */
    fun click()
}

internal object NoTouchHaptics : TouchHaptics {
    override fun tick() = Unit
    override fun key() = Unit
    override fun click() = Unit
}

/** [motor] shared with the game: silent while the game's rumble plays on it ([StreamTouch.motorBusy]). */
internal class SharedTouchHaptics(private val motor: TouchHaptics, private val touch: StreamTouch) : TouchHaptics {
    override fun tick() { if (!touch.motorBusy) motor.tick() }
    override fun key() { if (!touch.motorBusy) motor.key() }
    override fun click() { if (!touch.motorBusy) motor.click() }
}

/** What the companion's buttons, keys and touchpads are felt with; nothing while the player has the vibration off ([CompanionTouchSettings.haptics]). */
internal val LocalTouchHaptics = staticCompositionLocalOf<TouchHaptics> { NoTouchHaptics }

/** The haptics for what follows; in a stream ([touch]) the game's rumble goes first. */
@Composable
internal fun rememberCompanionHaptics(touch: StreamTouch?): TouchHaptics {
    val motor = rememberTouchHaptics()
    val (settings, _) = rememberCompanionTouchSettings()
    return remember(motor, touch, settings.haptics) { if (!settings.haptics) NoTouchHaptics else if (touch == null) motor else SharedTouchHaptics(motor, touch) }
}

/**
 * Turns the fingers on the touch surface into commands. Pure: it is fed with times (uptime ms) and places in units of the companion's canvas and keeps no clock
 * of its own. One touch event is [place] for every finger that was down, [moved], then [down] and [up]; when nothing happens before [deadline], [expire].
 */
internal interface TouchPad {
    /** When [expire] is due, [NEVER] when nothing is awaited. */
    val deadline: Long

    var haptics: TouchHaptics

    /** Whether the surface shows itself pressed. */
    val pressed: Boolean get() = false

    fun resize(width: Float, height: Float) {}
    fun down(time: Long, id: Long, x: Float, y: Float)
    fun place(id: Long, x: Float, y: Float)

    /**
     * The fingers are placed. [lifting]: one of them lifts with this event. The system shows a moving finger a little ahead of where it is and takes that back as it
     * lifts: the place counts, the step to it is no movement of the finger.
     */
    fun moved(time: Long, lifting: Boolean = false)
    fun up(time: Long, id: Long)
    fun expire(time: Long)

    /** A frame after the fingers have lifted: rolls on after a flick; false once it has come to rest. */
    fun frame(time: Long): Boolean = false

    /** Lets go of everything at once and forgets the gesture: the page leaves, the window stops, the system took the fingers away. Safe at any time. */
    fun cancel()

    companion object {
        const val NEVER = Long.MAX_VALUE
    }
}

/** The fingers on a pad, each in a place that stays its own until it lifts. The arrays are made once: nothing is allocated while fingers move. */
internal class Fingers(val places: Int) {
    private val ids = LongArray(places) { NOBODY }
    private val landedX = FloatArray(places)
    private val landedY = FloatArray(places)
    val x = FloatArray(places)
    val y = FloatArray(places)

    /** How many are down. */
    var count = 0
        private set

    /** The place of finger [id], -1 when it has none. */
    fun of(id: Long): Int = ids.indexOf(id)

    fun taken(place: Int): Boolean = ids[place] != NOBODY

    /** Gives finger [id] a place, -1 when all are taken. */
    fun add(id: Long, px: Float, py: Float): Int {
        val place = of(NOBODY)
        if (place < 0) return -1
        ids[place] = id
        x[place] = px; y[place] = py
        landedX[place] = px; landedY[place] = py
        count++
        return place
    }

    fun remove(id: Long): Int = of(id).also { if (it >= 0) { ids[it] = NOBODY; count-- } }

    fun clear() {
        ids.fill(NOBODY)
        count = 0
    }

    /** How far the finger is from where it landed. */
    fun travel(place: Int): Float = hypot(x[place] - landedX[place], y[place] - landedY[place])

    companion object {
        const val NOBODY = Long.MIN_VALUE
    }
}

/** The clicks felt along the way, one every [STEP] units and never closer than [GAP_MS], so each is felt on its own like the notch of a wheel. */
internal class TouchTicks {
    private var way = 0f
    private var last = LONG_AGO

    /** [distance] units went by. */
    fun travelled(haptics: TouchHaptics, time: Long, distance: Float) {
        way += distance
        if (way < STEP) return
        way %= STEP
        if (time - last < GAP_MS) return
        last = time
        haptics.tick()
    }

    companion object {
        /** Under 3 mm on the AYN Thor, like the crown of a watch (owner, 2026-12-23); every 65 units was still too far apart. */
        const val STEP = 45f

        /** Closer ticks run into one buzz: measured with the AYN Thor's accelerometer, its motor needs 25 ms to swing up and about 80 to come to rest. */
        const val GAP_MS = 50
    }
}

/** A time long before any other, safe to subtract. */
internal const val LONG_AGO = Long.MIN_VALUE / 2
