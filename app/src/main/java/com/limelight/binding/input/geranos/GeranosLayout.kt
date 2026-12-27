package com.limelight.binding.input.geranos

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** What a control of DELOS Geranos stands for; [MORE] is the drawer's button and never reaches the PC. */
enum class GeranosButton { A, B, X, Y, LB, RB, LT, RT, L3, R3, UP, DOWN, LEFT, RIGHT, BACK, GUIDE, START, TOUCHPAD, MORE }

/**
 * The layouts: [CLEAN] shows the stick, the face buttons and the triggers and keeps the rest in a drawer, [ACTION] shows every button
 * around the camera's area, [GAMEPAD] has the fixed sticks and the cross of a gamepad and no camera area.
 */
enum class GeranosKind { CLEAN, ACTION, GAMEPAD }

/** Where the camera's swipes go: the right stick (every game, PlayStation too) or the PC's mouse. */
enum class GeranosCamera { STICK, MOUSE }

/** What can be pinned in [GeranosKind.CLEAN], so that it stays out of the drawer. */
enum class GeranosPin(vararg val buttons: GeranosButton) {
    LB(GeranosButton.LB), RB(GeranosButton.RB), DPAD(GeranosButton.UP, GeranosButton.DOWN, GeranosButton.LEFT, GeranosButton.RIGHT),
    L3(GeranosButton.L3), R3(GeranosButton.R3), START(GeranosButton.START),
}

/** The user's choices. [size] scales every control, [floor] is where the right stick starts (the game's dead zone), [carry] how long a flick turns on, in seconds of full stick. */
data class GeranosSettings(
    val kind: GeranosKind = GeranosKind.CLEAN,
    val camera: GeranosCamera = GeranosCamera.STICK,
    val main: GeranosButton = GeranosButton.A,
    val pins: Set<GeranosPin> = emptySet(),
    val sensitivity: Float = 1f,
    val invert: Boolean = false,
    val size: Float = 1f,
    val floor: Float = .25f,
    val carry: Float = .2f,
    /** LT, LB and L3 stay down after a tap until the next one: two thumbs cannot hold them and play. */
    val toggles: Boolean = true,
    /** A PlayStation stream: a button for the touchpad's click. */
    val touchpad: Boolean = false,
)

/** A round control: its centre and radius in mm from the top left corner. */
class GeranosControl(
    val button: GeranosButton, val x: Float, val y: Float, val radius: Float,
    /** A swipe that starts on it turns the camera. */
    val look: Boolean = false,
    /** A tap keeps it down. */
    val toggle: Boolean = false,
    /** In the drawer unless pinned. */
    val extra: Boolean = false,
    /** A finger may slide from one of these to another. */
    val slide: Boolean = false,
)

/** Where everything lies on a screen of [width] x [height] mm. Sizes are physical, along the thumb's arc from the lower right corner. */
class GeranosLayout(val width: Float, val height: Float, val settings: GeranosSettings) {
    val controls: List<GeranosControl>

    /** The left stick's resting place; [floating] sticks appear under the thumb. */
    val stickX: Float
    val stickY: Float
    val floating: Boolean get() = settings.kind != GeranosKind.GAMEPAD

    /** Whether free space turns the camera; without it there is a right stick at [rightX], [rightY]. */
    val look: Boolean get() = floating
    val rightX: Float
    val rightY: Float

    /** The size the controls have here: the user's, smaller where the screen has no room for it. */
    val scale: Float = if (settings.kind == GeranosKind.GAMEPAD) minOf(settings.size, width / 138, height / 61)
        else minOf(settings.size, (width - 3) / 103, height / 57)

    init {
        val k = scale
        val clean = settings.kind == GeranosKind.CLEAN
        val list = ArrayList<GeranosControl>(18)
        fun arc(button: GeranosButton, distance: Float, degrees: Float, radius: Float, toggle: Boolean = false, extra: Boolean = false) {
            val a = Math.toRadians(degrees.toDouble())
            list += GeranosControl(button, width - distance * k * cos(a).toFloat(), height - distance * k * sin(a).toFloat(), radius * k, look = true, toggle = toggle, extra = extra)
        }
        fun dpad(cx: Float, cy: Float, step: Float) {
            fun arm(button: GeranosButton, dx: Int, dy: Int) { list += GeranosControl(button, cx + dx * step, cy + dy * step, 4f * k, look = floating, extra = clean) }
            arm(GeranosButton.UP, 0, -1); arm(GeranosButton.DOWN, 0, 1); arm(GeranosButton.LEFT, -1, 0); arm(GeranosButton.RIGHT, 1, 0)
        }
        fun rare(button: GeranosButton, x: Float, y: Float, toggle: Boolean = false, extra: Boolean = clean) { list += GeranosControl(button, x, y, RARE * k, toggle = toggle, extra = extra) }
        rare(GeranosButton.BACK, width / 2 - 11 * k, 7 * k); rare(GeranosButton.GUIDE, width / 2, 7 * k); rare(GeranosButton.START, width / 2 + 11 * k, 7 * k)
        if (settings.touchpad) rare(GeranosButton.TOUCHPAD, width / 2 - 22 * k, 7 * k)
        if (floating) {
            val main = settings.main
            arc(main, 21f, 45f, 6.5f)
            val first = listOf(GeranosButton.X, GeranosButton.Y, GeranosButton.B, GeranosButton.A, if (clean) GeranosButton.RT else GeranosButton.RB).filter { it != main }.take(4)
            first.forEachIndexed { i, button -> arc(button, 34f, 12f + 22f * i, 5f) }
            val second = if (clean) listOf(GeranosButton.LB, GeranosButton.RB, GeranosButton.RT, GeranosButton.LT) else listOf(GeranosButton.RT, GeranosButton.LT, GeranosButton.RB, GeranosButton.LB)
            second.filter { it != main && it !in first }.forEachIndexed { i, button ->
                arc(button, 47f, 28f + 17f * i, 4.6f, toggle = button == GeranosButton.LT || button == GeranosButton.LB,
                    extra = clean && (button == GeranosButton.LB || button == GeranosButton.RB))
            }
            dpad(width - 64 * k, height - 15 * k, 7.6f * k)
            val aside = if (clean) 11 * k else 0f
            if (clean) rare(GeranosButton.MORE, width - 9 * k, 7 * k, extra = false)
            rare(GeranosButton.L3, width - 9 * k - aside, 7 * k, toggle = true); rare(GeranosButton.R3, width - 20 * k - aside, 7 * k)
            stickX = HOME * k + 3; stickY = height - HOME * k - 3
            rightX = 0f; rightY = 0f
        } else {
            val cx = width - 21 * k
            val cy = height - 27 * k
            val step = 9.4f * k
            fun face(button: GeranosButton, dx: Int, dy: Int) { list += GeranosControl(button, cx + dx * step, cy + dy * step, 5f * k, slide = true) }
            face(GeranosButton.A, 0, 1); face(GeranosButton.B, 1, 0); face(GeranosButton.X, -1, 0); face(GeranosButton.Y, 0, -1)
            fun shoulder(button: GeranosButton, x: Float, y: Float) { list += GeranosControl(button, x, y, 5f * k) }
            shoulder(GeranosButton.RB, width - 12 * k, 20 * k); shoulder(GeranosButton.RT, width - 12 * k, 8 * k)
            shoulder(GeranosButton.LB, 12 * k, 20 * k); shoulder(GeranosButton.LT, 12 * k, 8 * k)
            dpad(47 * k, height - 13 * k, 7 * k)
            rare(GeranosButton.L3, width / 2 - 6 * k, height - 6 * k); rare(GeranosButton.R3, width / 2 + 6 * k, height - 6 * k)
            stickX = 19 * k; stickY = height - 25 * k
            rightX = width - 49 * k; rightY = height - 14 * k
        }
        controls = list
    }

    /** The control under a finger: the nearest centre within reach, of those [shown]. */
    inline fun at(x: Float, y: Float, shown: (GeranosControl) -> Boolean): GeranosControl? {
        var best: GeranosControl? = null
        var distance = Float.MAX_VALUE
        for (control in controls) {
            val d = hypot(x - control.x, y - control.y)
            if (d <= control.radius + REACH && d < distance && shown(control)) { best = control; distance = d }
        }
        return best
    }

    companion object {
        /** The radius of a stick at rest. */
        const val STICK = 10f

        /** The radius of a rarely used button. */
        const val RARE = 3.75f

        /** The stick's resting place from the lower left corner. */
        const val HOME = 17f

        /** How far outside its edge a control still takes a finger. */
        const val REACH = 1.5f
    }
}
