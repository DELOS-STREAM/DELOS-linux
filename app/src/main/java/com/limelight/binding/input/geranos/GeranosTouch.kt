package com.limelight.binding.input.geranos

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sign

/**
 * Finger distance as owed turn, in seconds of full stick: a swipe adds to the balance and the right stick pays it down, so the camera
 * turns by how far the finger went, not by how fast (the way of Valve's "Mouse Joystick").
 */
class OwedTurn(private val settings: GeranosSettings) {
    var x = 0f; private set
    var y = 0f; private set
    private var down = false
    private var movedAt = Long.MIN_VALUE / 2
    private var travelled = 0f
    private var travelledAt = Long.MIN_VALUE / 2

    /** The stick after [tick]. */
    var stickX = 0f; private set
    var stickY = 0f; private set

    fun start(now: Long) { down = true; movedAt = now }

    fun move(dx: Float, dy: Float, now: Long) {
        val ox = dx * GAIN * settings.sensitivity
        val oy = dy * GAIN * settings.sensitivity * VERTICAL * if (settings.invert) -1 else 1
        // A reversal starts at once: what is still owed the other way is forgotten
        if (ox * x < 0) x = 0f
        if (oy * y < 0) y = 0f
        x += ox; y += oy
        travelled = (if (now - travelledAt < STILL_MS) travelled else 0f) + hypot(dx, dy)
        travelledAt = now
        if (travelled > STILL_MM) movedAt = now
    }

    fun end() { down = false }

    fun clear() { x = 0f; y = 0f; stickX = 0f; stickY = 0f; down = false }

    /** Sets the stick for the next [seconds] and takes what it turns off the balance. */
    fun tick(seconds: Float, now: Long) {
        val cap = if (!down) CAP_LIFTED else if (now - movedAt > STILL_MS) CAP_STILL else settings.carry
        val owed = hypot(x, y)
        if (owed > cap) { x *= cap / owed; y *= cap / owed }
        var dx = x / PAY
        var dy = y / PAY
        val wanted = hypot(dx, dy)
        if (wanted < .004f) { x = 0f; y = 0f; stickX = 0f; stickY = 0f; return }
        val full = wanted > 1f
        if (full) {
            dx /= wanted; dy /= wanted
            x -= sign(dx) * min(abs(x), abs(dx) * seconds)
            y -= sign(dy) * min(abs(y), abs(dy) * seconds)
        } else {
            val part = min(1f, seconds / PAY)
            x -= x * part; y -= y * part
        }
        val m = min(1f, wanted)
        val out = settings.floor + (1 - settings.floor) * m
        stickX = dx / m * out; stickY = dy / m * out
    }

    companion object {
        /** 60 mm of swipe are one second of full stick. */
        const val GAIN = 1f / 60
        const val VERTICAL = .5f
        const val PAY = .05f
        const val CAP_STILL = .06f
        const val CAP_LIFTED = .10f
        const val STILL_MS = 40L
        const val STILL_MM = .3f
    }
}

/** An on-screen stick, lengths in mm: [floating] ones appear under the thumb and follow it lazily, fixed ones stay at their home. */
class GeranosStick(private var homeX: Float, private var homeY: Float, private val floating: Boolean) {
    var baseX = homeX; private set
    var baseY = homeY; private set
    var held = false; private set
    var x = 0f; private set
    var y = 0f; private set

    /** It rests elsewhere from now on; a held one stays where the thumb has it. */
    fun moveHome(x: Float, y: Float) {
        homeX = x; homeY = y
        if (!held) { baseX = x; baseY = y }
    }

    fun start(px: Float, py: Float) {
        if (floating) { baseX = px; baseY = py }
        held = true
        update(px, py)
    }

    fun move(px: Float, py: Float) {
        if (floating) {
            val dx = px - baseX
            val dy = py - baseY
            val d = hypot(dx, dy)
            if (d > SLACK) { baseX += dx * (1 - SLACK / d); baseY += dy * (1 - SLACK / d) }
        }
        update(px, py)
    }

    fun end() { held = false; baseX = homeX; baseY = homeY; x = 0f; y = 0f }

    private fun update(px: Float, py: Float) {
        val dx = px - baseX
        val dy = py - baseY
        val d = hypot(dx, dy)
        if (d < DEAD) { x = 0f; y = 0f; return }
        val out = START + (1 - START) * ((d - DEAD) / (TRAVEL - DEAD)).coerceIn(0f, 1f)
        x = dx / d * out; y = dy / d * out
    }

    companion object {
        /** The way to full deflection. */
        const val TRAVEL = GeranosLayout.TRAVEL
        private const val DEAD = 1f

        /** The deflection on leaving the dead zone, about where a game's own ends. */
        private const val START = .22f

        /** The base follows a finger that is farther than this. */
        private const val SLACK = TRAVEL * 1.25f
    }
}

/**
 * The touch core of DELOS Geranos: one owner of every finger, without any drawing (docs/gui/GERANOS.md). Lengths in mm, times in ms.
 * A finger on a button near the camera's area first shows what it wants: a tap or a hold presses, a swipe only turns the camera.
 */
class GeranosTouch(layout: GeranosLayout, private val onPress: (GeranosButton) -> Unit = {}) {
    var layout = layout; private set

    private enum class Role { NONE, STICK, RIGHT, LOOK, BUTTON, PAD }

    private class Finger(var x: Float, var y: Float, val at: Long) {
        val startX = x
        val startY = y
        var role = Role.NONE
        var control: GeranosControl? = null

        /** On a guarded button and still undecided, for [patience] ms at most. */
        var waiting = false
        var patience = 0L
        var wasLatched = false
        var looking = false
        var heldX = 0f
        var heldY = 0f
        var edge = false

        /** Where it rested as the layout moved under it, until it moves by itself. */
        var restX = Float.NaN
        var restY = 0f
    }

    private class Press(val at: Long) { var count = 1; var upAt = NEVER }

    private val settings get() = layout.settings
    private val fingers = HashMap<Int, Finger>()
    private val pressed = HashMap<GeranosButton, Press>()
    private val latched = HashSet<GeranosButton>()
    private val owed = OwedTurn(settings)
    private var usedAt = 0L
    private var lookedAt = Long.MIN_VALUE / 2
    val left = GeranosStick(layout.stickX, layout.stickY, layout.floating)
    val right = if (layout.look) null else GeranosStick(layout.rightX, layout.rightY, floating = false)

    /** The drawer of [GeranosKind.CLEAN] is open. */
    var open = false; private set
    val rightX: Float get() = right?.x ?: owed.stickX
    val rightY: Float get() = right?.y ?: owed.stickY

    /** The camera's way for the mouse since the last [takeMouse], in mm. */
    var mouseX = 0f; private set
    var mouseY = 0f; private set

    /** A finger lies on the console's touchpad ([GeranosButton.TOUCHPAD]) at ([padX], [padY]), 0 to 1 over it; it stays there until its click has ended. */
    var padHeld = false; private set
    var padX = 0f; private set
    var padY = 0f; private set

    /** The button as the finger landed on it: a layout that moves meanwhile does not move the finger over the pad. */
    private var pad: GeranosControl? = null

    /** Something still changes without a new touch: a finger, a press that ends, turn that is owed, an open drawer. */
    val busy: Boolean get() = fingers.isNotEmpty() || pressed.isNotEmpty() || owed.stickX != 0f || owed.stickY != 0f || owed.x != 0f || owed.y != 0f || open

    fun isDown(button: GeranosButton) = button in pressed || button in latched
    fun isLatched(button: GeranosButton) = button in latched

    /** An extra button shows in the open drawer, pinned, or while it is down. */
    fun shown(control: GeranosControl) = !control.extra || open || settings.pins.any { control.button in it.buttons } || isDown(control.button) || (padHeld && control.button == GeranosButton.TOUCHPAD)

    /** Takes what was sent as mouse movement off; a fraction of a count stays for the next time. */
    fun takeMouse(dx: Float = mouseX, dy: Float = mouseY) { mouseX -= dx; mouseY -= dy }

    /** The same controls stand elsewhere from now on. Every finger keeps what it holds. */
    fun moveTo(next: GeranosLayout) {
        for (finger in fingers.values) {
            finger.control = finger.control?.let { held -> next.controls.first { it.button == held.button } }
            finger.restX = finger.x; finger.restY = finger.y
        }
        left.moveHome(next.stickX, next.stickY)
        right?.moveHome(next.rightX, next.rightY)
        layout = next
    }

    /** Lets everything go (the stream menu, a lost window). */
    fun reset() {
        fingers.clear(); pressed.clear(); latched.clear(); owed.clear(); left.end(); right?.end(); takeMouse()
        open = false
        padHeld = false
        lookedAt = Long.MIN_VALUE / 2
    }

    fun down(id: Int, x: Float, y: Float, now: Long) {
        val finger = Finger(x, y, now)
        fingers[id] = finger
        val control = layout.at(x, y, ::shown)
        if (control != null) usedAt = now
        when {
            control?.button == GeranosButton.MORE && !control.look -> turnDrawer()
            // One finger at a time
            control?.button == GeranosButton.TOUCHPAD -> if (!used(Role.PAD)) {
                finger.role = Role.PAD
                finger.control = control
                finger.waiting = true
                pad = control
                padHeld = true
                onPad(x, y)
            }
            control != null -> {
                finger.role = Role.BUTTON
                finger.control = control
                finger.waiting = guarded(control)
                finger.patience = if (now - lookedAt < REGRIP_MS) PATIENCE_TURNING_MS else PATIENCE_MS
                if (!finger.waiting) commit(finger, now)
            }
            right != null && !used(Role.RIGHT) && hypot(x - layout.rightX, y - layout.rightY) < GeranosLayout.RIGHT * layout.scale -> { finger.role = Role.RIGHT; right.start(x, y) }
            !used(Role.STICK) && inStickZone(x, y) -> { finger.role = Role.STICK; left.start(x, y) }
            layout.look -> { finger.role = Role.LOOK; finger.edge = minOf(x, y, layout.width - x, layout.height - y) < GRIP }
        }
    }

    fun move(id: Int, x: Float, y: Float, now: Long) {
        val finger = fingers[id] ?: return
        val dx = x - finger.x
        val dy = y - finger.y
        finger.x = x; finger.y = y
        if (finger.role == Role.STICK) return left.move(x, y)
        if (finger.role == Role.RIGHT) { right?.move(x, y); return }
        if (finger.role == Role.PAD) {
            onPad(x, y)
            // A swipe never clicks
            if (hypot(x - finger.startX, y - finger.startY) > HOLD_MM) finger.waiting = false
            return
        }
        if (finger.waiting && !settle(finger, now)) return
        val control = finger.control
        if (finger.role == Role.BUTTON && control?.slide == true) {
            // Under a resting finger may lie another button since the layout moved: only its own way takes it there
            if (hypot(x - finger.restX, y - finger.restY) <= HOLD_MM) return
            finger.restX = Float.NaN
            val next = layout.at(x, y, ::shown)
            if (next != null && next !== control && next.slide) { release(control, now); finger.control = next; press(next, now) }
            return
        }
        if (finger.role != Role.LOOK && !(finger.role == Role.BUTTON && control?.look == true && layout.look)) return
        if (finger.looking) return look(finger, dx, dy, now)
        val fromX = x - finger.startX
        val fromY = y - finger.startY
        val d = hypot(fromX, fromY)
        val slop = if (finger.role == Role.LOOK && !finger.edge) SLOP else BUTTON_SLOP
        if (d <= slop) return
        finger.looking = true
        owed.start(now)
        look(finger, fromX * (1 - slop / d), fromY * (1 - slop / d), now)
    }

    fun up(id: Int, now: Long, canceled: Boolean = false) {
        val finger = fingers.remove(id) ?: return
        if (finger.looking) lookedAt = now
        when (finger.role) {
            Role.STICK -> left.end()
            Role.RIGHT -> right?.end()
            Role.PAD -> {
                if (finger.waiting && !canceled) press(finger.control!!, now)
                release(finger.control!!, now)
                endPad()
            }
            Role.BUTTON -> if (!(finger.waiting && canceled)) {
                if (finger.waiting) commit(finger, now)
                val control = finger.control!!
                release(control, now)
                if (control.toggle && layout.look && settings.toggles && !canceled && !finger.wasLatched && !finger.looking && now - finger.at < TOGGLE_MS) latched += control.button
            }
            else -> {}
        }
        if (finger.looking && fingers.values.none { it.looking }) owed.end()
    }

    /** Moves the time on by [seconds]: waiting fingers, ending presses, the drawer and the camera's stick. */
    fun tick(seconds: Float, now: Long) {
        if (open && now - usedAt > DRAWER_MS && !used(Role.BUTTON) && !used(Role.PAD)) open = false
        for ((id, finger) in fingers) {
            if (finger.role == Role.PAD) {
                // A finger that rests holds the click, as pressing the pad down does
                if (finger.waiting && now - finger.at >= PAD_TAP_MS) { finger.waiting = false; press(finger.control!!, now) }
                continue
            }
            if (finger.waiting && settle(finger, now)) move(id, finger.x, finger.y, now)
            if (finger.looking && (finger.heldX != 0f || finger.heldY != 0f) && now - finger.at >= BUTTON_HOLD_MS) look(finger, 0f, 0f, now)
        }
        pressed.values.removeAll { it.upAt <= now }
        endPad()
        if (layout.look && settings.camera == GeranosCamera.STICK) owed.tick(seconds, now)
    }

    /** RT as the main button fires at once; everywhere else a mispress costs more than the short wait. */
    private fun guarded(control: GeranosControl) = control.look && layout.look && !(control.button == GeranosButton.RT && settings.main == GeranosButton.RT)

    private fun commit(finger: Finger, now: Long) {
        val control = finger.control!!
        finger.waiting = false
        if (control.button == GeranosButton.MORE) return turnDrawer()
        finger.wasLatched = latched.remove(control.button)
        press(control, now)
    }

    private fun turnDrawer() { open = !open; onPress(GeranosButton.MORE) }

    /** Settles a waiting finger: true once it has become a camera swipe. */
    private fun settle(finger: Finger, now: Long): Boolean {
        val d = hypot(finger.x - finger.startX, finger.y - finger.startY)
        val late = now - finger.at >= finger.patience
        if (d > TAP_MM || (late && d > HOLD_MM)) { finger.waiting = false; finger.role = Role.LOOK; return true }
        if (late) commit(finger, now)
        return false
    }

    private fun look(finger: Finger, dx: Float, dy: Float, now: Long) {
        // From a button the turn waits a moment, so a sloppy tap turns nothing
        if (finger.role == Role.BUTTON && now - finger.at < BUTTON_HOLD_MS) { finger.heldX += dx; finger.heldY += dy; return }
        val x = dx + finger.heldX
        val y = dy + finger.heldY
        finger.heldX = 0f; finger.heldY = 0f
        if (settings.camera == GeranosCamera.STICK) owed.move(x, y, now)
        else { mouseX += x * settings.sensitivity; mouseY += y * settings.sensitivity * if (settings.invert) -1 else 1 }
    }

    private fun press(control: GeranosControl, now: Long) {
        val held = pressed[control.button]
        if (held != null && held.upAt == NEVER) held.count++ else pressed[control.button] = Press(now)
        onPress(control.button)
    }

    /** A press lasts at least [MIN_PRESS_MS], so no game misses it between two of its frames. */
    private fun release(control: GeranosControl, now: Long) {
        val held = pressed[control.button] ?: return
        if (--held.count <= 0) held.upAt = maxOf(now, held.at + MIN_PRESS_MS)
    }

    private fun onPad(x: Float, y: Float) {
        val pad = pad!!
        padX = ((x - pad.x) / pad.radius / 2 + .5f).coerceIn(0f, 1f)
        padY = ((y - pad.y) / pad.radius / 2 + .5f).coerceIn(0f, 1f)
    }

    /** The finger leaves the pad once it has lifted and its click is over: a game may ask where the click was. */
    private fun endPad() { if (!used(Role.PAD) && GeranosButton.TOUCHPAD !in pressed) padHeld = false }

    private fun used(role: Role) = fingers.values.any { it.role == role }

    private fun inStickZone(x: Float, y: Float) =
        if (layout.floating) x < min(layout.width * .4f, 75f) && y > layout.height * .3f
        else hypot(x - layout.stickX, y - layout.stickY) < 14 * layout.scale

    companion object {
        private const val NEVER = Long.MAX_VALUE

        /** How long a finger on a button may stay undecided; longer right after a camera swipe, when thumbs land anywhere. */
        const val PATIENCE_MS = 110L
        const val PATIENCE_TURNING_MS = 180L
        const val REGRIP_MS = 450L

        /** Farther than this is a swipe at once; after the wait already farther than [HOLD_MM]. */
        private const val TAP_MM = 3.5f
        private const val HOLD_MM = 2f
        /** A finger on the touchpad that lifts sooner has tapped it; one that still rests then holds the click. */
        const val PAD_TAP_MS = 250L
        const val DRAWER_MS = 4_000L
        const val MIN_PRESS_MS = 60L
        private const val TOGGLE_MS = 300L
        private const val BUTTON_HOLD_MS = 80L
        private const val BUTTON_SLOP = 2.5f
        private const val SLOP = .8f

        /** A finger this close to the screen's edge may only be holding the phone. */
        private const val GRIP = 3f
    }
}
