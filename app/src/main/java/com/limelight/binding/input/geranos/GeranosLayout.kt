package com.limelight.binding.input.geranos

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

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

/** The user's choices. [size] scales every control from what suits the screen ([GeranosLayout.base]), [floor] is where the right stick starts (the game's dead zone), [carry] how long a flick turns on, in seconds of full stick. */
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
    /** A PlayStation stream: a button that is the touchpad, for its click and a finger's swipe. */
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

/**
 * Where everything lies in a window of [width] x [height] mm. Sizes are physical, along the thumb's arc from the lower right corner; [base] is
 * what suits a window of this size.
 * The compact statistics have the upper [top] mm, in need no more than [least]: what stands there makes room for them, always ([withRoom]).
 */
class GeranosLayout(val width: Float, val height: Float, val settings: GeranosSettings, val top: Float = 0f, val least: Float = top) {
    /** The controls in one size [k]. [row] and [corners] are what may stand lower: the rarely used buttons, and the shoulders like a gamepad's. */
    private class Plan(val k: Float, val controls: List<GeranosControl>, val row: Set<GeranosControl>, val corners: Set<GeranosControl>,
                       val stickX: Float, val stickY: Float, val rightX: Float = 0f, val rightY: Float = 0f)

    /**
     * Where L3 and R3 of the fan stand, with the drawer's button between them: [ABOVE] its topmost button, [BESIDE] it on the free side (without
     * the drawer's button only), or in the row at the top [EDGE].
     */
    private enum class Clicks { ABOVE, BESIDE, EDGE }

    /** The same in every size the statistics lead to: the right hand's controls stay one group. */
    private val clicks: Clicks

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
    val scale: Float

    init {
        val size = settings.size * base(minOf(width, height))
        val k = if (floating) minOf(size, (width - 3) / 103, height / 57) else minOf(size, width / 138, height / 61)
        clicks = if (floating) Clicks.entries.first { it == Clicks.EDGE || !(it == Clicks.BESIDE && settings.kind == GeranosKind.CLEAN) && fits(plan(k, it)) } else Clicks.EDGE
        val plan = plan(k).let { if (top > 0f) withRoom(it) else it }
        scale = plan.k
        controls = plan.controls
        stickX = plan.stickX; stickY = plan.stickY
        rightX = plan.rightX; rightY = plan.rightY
    }

    /** Whether L3, R3 and the drawer's button have their place in [plan]: under the top row's air, and clear of the row itself also where the usual compact statistics push it down. */
    private fun fits(plan: Plan): Boolean {
        val edge = maxOf((ROW - RARE) * plan.k, STATS)
        val down = edge - (ROW - RARE) * plan.k
        return plan.controls.filter { it.button == GeranosButton.L3 || it.button == GeranosButton.R3 || it.button == GeranosButton.MORE }
            .all { click -> click.y - click.radius >= edge && plan.row.all { gap(it.at(it.y + down), click) >= CLOSEST } }
    }

    private fun plan(k: Float, clicks: Clicks = this.clicks): Plan {
        val clean = settings.kind == GeranosKind.CLEAN
        val list = ArrayList<GeranosControl>(18)
        val row = HashSet<GeranosControl>()
        val corners = HashSet<GeranosControl>()
        fun arc(button: GeranosButton, distance: Float, degrees: Float, radius: Float, toggle: Boolean = false, extra: Boolean = false) {
            val a = Math.toRadians(degrees.toDouble())
            list += GeranosControl(button, width - distance * k * cos(a).toFloat(), height - distance * k * sin(a).toFloat(), radius * k, look = true, toggle = toggle, extra = extra)
        }
        fun dpad(cx: Float, cy: Float, step: Float) {
            fun arm(button: GeranosButton, dx: Int, dy: Int) { list += GeranosControl(button, cx + dx * step, cy + dy * step, 4f * k, look = floating, extra = clean) }
            arm(GeranosButton.UP, 0, -1); arm(GeranosButton.DOWN, 0, 1); arm(GeranosButton.LEFT, -1, 0); arm(GeranosButton.RIGHT, 1, 0)
        }
        fun rare(button: GeranosButton, x: Float, y: Float, toggle: Boolean = false, extra: Boolean = clean) {
            list += GeranosControl(button, x, y, RARE * k, toggle = toggle, extra = extra).also { if (y < height / 2) row += it }
        }
        rare(GeranosButton.BACK, width / 2 - PITCH * k, ROW * k); rare(GeranosButton.GUIDE, width / 2, ROW * k); rare(GeranosButton.START, width / 2 + PITCH * k, ROW * k)
        if (settings.touchpad) rare(GeranosButton.TOUCHPAD, width / 2 - 2 * PITCH * k, ROW * k)
        if (floating) {
            val main = settings.main
            arc(main, 21f, 45f, 6.5f)
            val first = listOf(GeranosButton.X, GeranosButton.Y, GeranosButton.B, GeranosButton.A, if (clean) GeranosButton.RT else GeranosButton.RB).filter { it != main }.take(4)
            first.forEachIndexed { i, button -> arc(button, 34f, 12f + 22f * i, 5f) }
            val second = if (clean) listOf(GeranosButton.LB, GeranosButton.RB, GeranosButton.RT, GeranosButton.LT) else listOf(GeranosButton.RT, GeranosButton.LT, GeranosButton.RB, GeranosButton.LB)
            second.filter { it != main && it !in first }.forEachIndexed { i, button ->
                arc(button, OUTER, 28f + STEP * i, 4.6f, toggle = button == GeranosButton.LT || button == GeranosButton.LB,
                    extra = clean && (button == GeranosButton.LB || button == GeranosButton.RB))
            }
            dpad(width - 64 * k, height - 15 * k, 7.6f * k)
            // Beside the fan's topmost button, the third of the outer half circle, with the same air as between the two half circles
            val far = 4.6f + AIR + RARE
            val topmost = Math.toRadians(28.0 + 2 * STEP)
            val between = Math.toRadians(28.0 + 1.5 * STEP)
            val half = OUTER * sin(Math.toRadians(STEP / 2.0)).toFloat()
            // Touching the air of the topmost button and of the next one alike
            val nook = OUTER * cos(Math.toRadians(STEP / 2.0)).toFloat() + sqrt(far * far - half * half)
            // Two stand on either side of its middle, three with one over it
            val aside = if (clean) 0f else PITCH / 2
            val (right, up) = when (clicks) {
                Clicks.ABOVE -> (OUTER * cos(topmost).toFloat() + aside - PITCH) to OUTER * sin(topmost).toFloat() + sqrt(far * far - aside * aside)
                Clicks.BESIDE -> nook * cos(between).toFloat() to nook * sin(between).toFloat()
                Clicks.EDGE -> 9f to 0f
            }
            fun click(button: GeranosButton, place: Int, toggle: Boolean = false, extra: Boolean = clean) {
                val x = width - (right + place * PITCH) * k
                if (clicks == Clicks.EDGE) rare(button, x, ROW * k, toggle, extra)
                else list += GeranosControl(button, x, height - up * k, RARE * k, look = true, toggle = toggle, extra = extra)
            }
            if (!clean) {
                click(GeranosButton.L3, 0, toggle = true); click(GeranosButton.R3, 1)
            } else {
                // The drawer's button is what shows while it is closed: over the fan it has the middle, at the edge the corner as ever
                val more = if (clicks == Clicks.EDGE) 0 else 1
                click(GeranosButton.MORE, more, extra = false); click(GeranosButton.L3, 1 - more, toggle = true); click(GeranosButton.R3, 2)
            }
            return Plan(k, list, row, corners, HOME * k + 3, height - HOME * k - 3)
        } else {
            val cx = width - 21 * k
            val cy = height - 27 * k
            val step = 9.4f * k
            fun face(button: GeranosButton, dx: Int, dy: Int) { list += GeranosControl(button, cx + dx * step, cy + dy * step, 5f * k, slide = true) }
            face(GeranosButton.A, 0, 1); face(GeranosButton.B, 1, 0); face(GeranosButton.X, -1, 0); face(GeranosButton.Y, 0, -1)
            fun shoulder(button: GeranosButton, x: Float, y: Float) { list += GeranosControl(button, x, y, 5f * k).also { corners += it } }
            shoulder(GeranosButton.RB, width - 12 * k, 20 * k); shoulder(GeranosButton.RT, width - 12 * k, 8 * k)
            shoulder(GeranosButton.LB, 12 * k, 20 * k); shoulder(GeranosButton.LT, 12 * k, 8 * k)
            dpad(47 * k, height - 13 * k, 7 * k)
            rare(GeranosButton.L3, width / 2 - 6 * k, height - 6 * k); rare(GeranosButton.R3, width / 2 + 6 * k, height - 6 * k)
            return Plan(k, list, row, corners, 19 * k, height - 25 * k, width - 49 * k, height - 14 * k)
        }
    }

    /**
     * [plain] with the top edge free for the statistics (owner, 2026-12-29), each step only as far as it takes: what stands there goes straight
     * down; the shoulders close up, so that RB is as far from RT as from Y; the statistics' air shrinks to [least]; everything gets smaller.
     */
    private fun withRoom(plain: Plan): Plan {
        lowered(plain, top, closer = false)?.let { return it }
        lowered(plain, top)?.let { return it }
        if (lowered(plain, least) != null) return lowered(plain, most(least, top) { lowered(plain, it) != null })!!
        val k = most(0f, plain.k) { lowered(plan(it), least) != null }
        return lowered(plan(k), least) ?: plain
    }

    /** The largest value between [good] and [bad] that still [fits]. */
    private inline fun most(good: Float, bad: Float, fits: (Float) -> Boolean): Float {
        var low = good
        var high = bad
        repeat(16) { ((low + high) / 2).let { if (fits(it)) low = it else high = it } }
        return low
    }

    /**
     * [plan] with nothing above [edge] mm; null when something else is in the way, or a control that moved would stand too close to another:
     * closer than the closest two of the layout or, once the shoulders may close up ([closer]), than [CLOSEST].
     */
    private fun lowered(plan: Plan, edge: Float, closer: Boolean = true): Plan? {
        val closest = if (closer) CLOSEST else closest(plan)
        val down = plan.row.maxOf { maxOf(0f, edge - it.y + it.radius) }
        val trigger = plan.corners.minByOrNull { it.y }
        val triggerY = trigger?.let { maxOf(it.y, edge + it.radius) } ?: 0f
        // As far below the trigger as always, or, where Y is near, in the middle between the two
        val step = trigger?.let {
            val face = plan.controls.first { c -> c.button == GeranosButton.Y }
            val shoulder = plan.controls.first { c -> c.button == GeranosButton.RB }
            val far = face.y - triggerY
            val beside = face.x - shoulder.x
            if (far <= 0f) return null
            val usual = shoulder.y - it.y
            if (closer) minOf(usual, (far * far + beside * beside) / (2 * far)) else usual
        } ?: 0f
        val moved = plan.controls.map {
            when (it) {
                in plan.row -> it.at(it.y + down)
                in plan.corners -> it.at(if (it.y > trigger!!.y) triggerY + step else triggerY)
                else -> it
            }
        }
        if (moved.any { it.y - it.radius < edge - EVEN } || plan.stickY - STICK * plan.k < edge) return null
        val before = plan.controls + sticks(plan)
        val after = moved + sticks(plan)
        for (i in after.indices) for (j in 0 until i)
            if ((after[i].y != before[i].y || after[j].y != before[j].y) && gap(after[i], after[j]) < minOf(closest, gap(before[i], before[j])) - EVEN) return null
        return Plan(plan.k, moved, plan.row, plan.corners, plan.stickX, plan.stickY, plan.rightX, plan.rightY)
    }

    /** The sticks at rest as controls, for the gaps. */
    private fun sticks(plan: Plan) = listOfNotNull(GeranosControl(GeranosButton.L3, plan.stickX, plan.stickY, STICK * plan.k),
        if (look) null else GeranosControl(GeranosButton.R3, plan.rightX, plan.rightY, STICK * plan.k))

    /** The gap between the two controls that stand closest. */
    private fun closest(plan: Plan): Float {
        val all = plan.controls + sticks(plan)
        var closest = Float.MAX_VALUE
        for (i in all.indices) for (j in 0 until i) closest = minOf(closest, gap(all[i], all[j]))
        return closest
    }

    private fun gap(a: GeranosControl, b: GeranosControl) = hypot(a.x - b.x, a.y - b.y) - a.radius - b.radius
    private fun GeranosControl.at(y: Float) = if (y == this.y) this else GeranosControl(button, x, y, radius, look, toggle, extra, slide)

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

    /**
     * Whether a finger at ([x], [y]) is the stream menu's: in a low strip of the free middle, above the edge's lowest [dead] mm, which are the
     * system's, and never on a button that is [shown]. The middle is right of the stick with its reach and left of the right hand's leftmost button;
     * like a gamepad between the D-pad and the right stick. There is one on every screen: a player with nothing but touch needs it.
     */
    fun beginsMenuSwipe(x: Float, y: Float, dead: Float, shown: (GeranosControl) -> Boolean): Boolean {
        if (y >= height - dead || at(x, y, shown) != null) return false
        val from: Float
        val to: Float
        var strip = maxOf(STRIP, dead + STRIP_LEAST)
        if (floating) {
            from = stickX + STICK * scale + TRAVEL
            val hand = controls.filter { it.look && shown(it) }
            val beside = hand.minOf { it.x - it.radius } - REACH
            // Too narrow beside the D-pad: around it, up to the lowest button of the fan
            to = if (beside - from >= MIDDLE) beside else hand.filter { it.button !in GeranosPin.DPAD.buttons }.maxBy { it.y }.let { it.x - it.radius } - REACH
        } else {
            from = controls.first { it.button == GeranosButton.RIGHT }.let { it.x + it.radius } + REACH
            to = rightX - RIGHT * scale
            // Too narrow beside L3 and R3: above them, where a finger does nothing else
            val (l3, r3) = controls.first { it.button == GeranosButton.L3 } to controls.first { it.button == GeranosButton.R3 }
            if (maxOf(l3.x - l3.radius - REACH - from, to - r3.x - r3.radius - REACH) < MIDDLE) strip = maxOf(strip, height - l3.y + l3.radius + REACH + STRIP_LEAST)
        }
        return x in from..to && y >= height - strip
    }

    companion object {
        /** The short side of a window up to which the size stays: every phone and handheld; from there it grows to [LARGEST] at [LARGE], a 13 inch iPad's. */
        private const val HAND = 100f
        private const val LARGE = 199f
        private const val LARGEST = 1.6f

        /**
         * The size that suits a window with this [short] side, mm, as a factor (owner, 2026-12-30: 160 % was right on a 13 inch iPad). A large
         * tablet is held farther from its corner, so the same control lies farther in and has to be larger.
         */
        fun base(short: Float): Float = 1 + (LARGEST - 1) * ((short - HAND) / (LARGE - HAND)).coerceIn(0f, 1f)

        /** The outer half circle of the fan: its distance from the corner, degrees from one button to the next, and the air to the inner one. */
        private const val OUTER = 47f
        private const val STEP = 17f
        private const val AIR = 3.4f

        /** The rarely used buttons at the top edge: how far down their centres are, and from one to the next. */
        private const val ROW = 7f
        private const val PITCH = 11f

        /** What one line of the compact statistics takes on a handheld in the usual size, with its least air, mm. */
        private const val STATS = 6f

        /** The strip of the bottom edge where the stream menu's swipe begins, never less than so much above the system's; and how wide the middle should be. */
        private const val STRIP = 12f
        private const val STRIP_LEAST = 6f
        private const val MIDDLE = 10f

        /** How far from the fixed right stick's centre a finger still takes it. */
        const val RIGHT = 12f

        /** The radius of a stick at rest, and the thumb's way to its full deflection. */
        const val STICK = 10f
        const val TRAVEL = 8f

        /** The radius of a rarely used button. */
        const val RARE = 3.75f

        /** The stick's resting place from the lower left corner. */
        const val HOME = 17f

        /** The least gap between two controls after one of them made room, mm. */
        const val CLOSEST = 1.3f

        /** What the arithmetic of lengths may lose, mm. */
        private const val EVEN = .001f

        /** How far outside its edge a control still takes a finger. */
        const val REACH = 1.5f
    }
}
