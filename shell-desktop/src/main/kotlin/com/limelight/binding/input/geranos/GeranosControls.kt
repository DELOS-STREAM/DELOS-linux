package com.limelight.binding.input.geranos

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import com.limelight.binding.input.OscStyle
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Handler
import com.limelight.shell.platform.Looper
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.EaseOut
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.panelMmPerDp
import com.limelight.shell.ui.rememberPanelMmPerDp
import java.awt.GraphicsEnvironment
import kotlin.math.abs
import kotlin.math.hypot

/** Takes the controls as a gamepad's state (Android: ControllerHandler.reportOscState): the triggers from 0 to 255. */
fun interface GeranosPad {
    fun report(buttons: Int, leftX: Int, leftY: Int, rightX: Int, rightY: Int, leftTrigger: Int, rightTrigger: Int)
}

/** Takes the camera's mouse movement, in counts. */
fun interface GeranosMouse { fun move(dx: Short, dy: Short) }

/** A finger on the console's touchpad: a `MoonBridge.LI_TOUCH_EVENT_*`, its id, and its place from 0 to 1 over the pad (`PsConnection.touchpadContact`). */
fun interface GeranosTouchpad { fun contact(event: Byte, id: Int, x: Float, y: Float) }

/** Learns where the visible controls stand, pixels of the window they lie on; empty while they are hidden. */
fun interface GeranosPlaces { fun changed(places: List<Rect>) }

/**
 * DELOS Geranos over a desktop stream (docs/gui/GERANOS.md; GeranosControls.kt's twin, a Compose layer in place of an Android view): it owns
 * every finger ([fingers] on the layer around the picture, [GeranosTouch] behind it) and draws the controls ([Picture]) in the colours and
 * with the names of the stream's [side]. The mouse is not a finger: it goes past them. [pad] null draws and reacts without sending
 * anything (a preview). A computer has no motor of its own, so a press does not tick. UI thread.
 */
class GeranosControls(
    private val pad: GeranosPad?, context: Context, settings: GeranosSettings, side: PlatformSide, opacity: Int,
    private val mouse: GeranosMouse?, private val touchpad: GeranosTouchpad? = null,
) {
    private val playStation = side == PlatformSide.PLAYSTATION
    private val pc = side == PlatformSide.PC
    private var settings = here(settings)
    private val style = OscStyle.refresh(context, side)
    private var opacity = opacity / 100f
    private var watcher: GeranosPlaces? = null

    private var width = 0
    private var height = 0
    private var pxPerMm = 160f / 25.4f
    private var touch: GeranosTouch? = null

    /** How visible each control is, 0 to 1: a hidden button grows out of its place. */
    private var visible = FloatArray(0)

    /** What [makeRoom] was asked for. */
    private var topRoom = 0f
    private var leastRoom = 0f

    /** Where the controls glide from, [glided] of 1 on their way: x, y and radius of each, then of the sticks, mm. */
    private var from = FloatArray(0)
    private var glided = 1f

    /** The controls the [watcher] knows, a bit each; 0 while hidden. */
    private var placed = 0
    private val sent = PadState()
    private val state = PadState()
    private var resend = 0

    /** The finger the console knows on its touchpad. */
    private var padSent = false
    private var padX = 0f
    private var padY = 0f
    private val main = Handler(Looper.getMainLooper())

    /** Counts what [Picture] draws again for. */
    private var drawn by mutableIntStateOf(0)

    /** What the fingers change of the picture, as drawn last: the controls that are down and that stay down by themselves, a bit each, and the sticks. */
    private var drawnOn = 0
    private var drawnLatched = 0
    private val drawnLeft = DrawnStick()
    private val drawnRight = DrawnStick()

    /** Something moves without a new touch: [Picture] runs its frames. */
    private var ticking by mutableStateOf(false)

    /** Whether they are to lie over the stream: they are there or on their way in. On their way out they take no finger and no room. */
    var isShown by mutableStateOf(false)
        private set

    /** How far they are in, 0 to 1, for all of them. */
    private var entered = 0f
    private val entry get() = if (isShown) 1f else 0f

    // A lost packet must not leave a stick or a button held: the last state goes out three more times
    private val resender = object : Runnable {
        override fun run() {
            if (resend <= 0) return
            resend--
            report(sent)
            main.postDelayed(this, RESEND_MS)
        }
    }

    /** Tells [places] where the visible controls stand (the sticks at rest), now and each time that changes: never for a touch alone. */
    fun watch(places: GeranosPlaces) {
        watcher = places
        findPlaces(anew = true)
    }

    /** A console has no mouse, and a PlayStation a touchpad to click. */
    private fun here(settings: GeranosSettings) = if (pc) settings else settings.copy(camera = GeranosCamera.STICK, touchpad = playStation)

    /** Other choices while the stream runs: the controls lay themselves out again at once. */
    fun update(settings: GeranosSettings, opacity: Int) {
        this.settings = here(settings)
        this.opacity = opacity / 100f
        layOut()
    }

    /** Shows them; [animated]: they grow out of their places, as a button of the drawer does. */
    fun show(animated: Boolean = false) {
        isShown = true
        if (!animated) entered = 1f
        findPlaces()
        redraw(anew = true)
        wake()
        // Player 1 is theirs from now on
        if (pad != null) report(sent)
    }

    /** Hides them, everything held let go first; [animated]: the way of [show] back. */
    fun hide(animated: Boolean = false) {
        release()
        isShown = false
        if (!animated || touch == null) entered = 0f
        findPlaces()
        redraw(anew = true)
        wake()
        resend = 0
        main.removeCallbacks(resender)
    }

    /**
     * Whether the first finger, at ([x], [y]) in the window, begins the stream menu's swipe; the lowest [dead] px of the edge are left out. It is
     * then no finger of these controls: it moves neither the stick nor the camera. Null while they are hidden.
     */
    fun beginsMenuSwipe(x: Float, y: Float, dead: Float): Boolean? {
        val touch = touch?.takeIf { isShown } ?: return null
        return touch.layout.beginsMenuSwipe(mm(x), mm(y), dead / pxPerMm, touch::shown)
    }

    /** The window they lie on is [width] × [height] pixels, [pxPerMm] of them to a millimetre. */
    fun layOut(width: Int, height: Int, pxPerMm: Float) {
        if (width == this.width && height == this.height && pxPerMm == this.pxPerMm) return
        this.width = width
        this.height = height
        this.pxPerMm = pxPerMm
        layOut()
    }

    private fun layOut() {
        if (width == 0 || height == 0) return
        release()
        val layout = GeranosLayout(width / pxPerMm, height / pxPerMm, settings, topRoom / pxPerMm, leastRoom / pxPerMm)
        glided = 1f
        val next = GeranosTouch(layout)
        touch = next
        visible = FloatArray(layout.controls.size) { if (next.shown(layout.controls[it])) 1f else 0f }
        findPlaces(anew = true)
        redraw(anew = true)
    }

    /**
     * The compact statistics have the upper [top] pixels of the window, in need no more than [least]; 0: none. The controls make room for them
     * (rule L19) and tell their new places at once; they are drawn on the way there, without [glide] not.
     */
    fun makeRoom(top: Float, least: Float, glide: Boolean) {
        if (top == topRoom && least == leastRoom) return
        topRoom = top
        leastRoom = least
        val touch = touch ?: return
        val old = touch.layout
        val now = places(old).also { for (i in it.indices) it[i] = onTheWay(i, it[i]) }
        val next = GeranosLayout(old.width, old.height, old.settings, top / pxPerMm, least / pxPerMm)
        touch.moveTo(next)
        if (places(next).contentEquals(now)) return
        from = now
        glided = if (glide && isShown) 0f else 1f
        findPlaces(anew = true)
        redraw(anew = true)
        wake()
    }

    /** As [from]. */
    private fun places(layout: GeranosLayout): FloatArray {
        val stick = GeranosLayout.STICK * layout.scale
        val out = FloatArray(layout.controls.size * 3 + 6)
        layout.controls.forEachIndexed { i, control -> out[i * 3] = control.x; out[i * 3 + 1] = control.y; out[i * 3 + 2] = control.radius }
        floatArrayOf(layout.stickX, layout.stickY, stick, layout.rightX, layout.rightY, stick).copyInto(out, layout.controls.size * 3)
        return out
    }

    /** Number [i] of [places] as it is drawn now, on its way to [to]. */
    private fun onTheWay(i: Int, to: Float) = if (glided >= 1f) to else from[i] + (to - from[i]) * EaseOut.transform(glided)

    /** [anew]: the controls may have moved; else only another set of visible ones (the drawer, a held button) is told. */
    private fun findPlaces(anew: Boolean = false) {
        val watcher = watcher ?: return
        val touch = touch ?: return
        val controls = touch.layout.controls
        var now = 0
        if (isShown) for (i in controls.indices) if (touch.shown(controls[i])) now = now or (1 shl i)
        if (now == placed && !anew) return
        placed = now
        if (now == 0) return watcher.changed(emptyList())
        val layout = touch.layout
        val stick = GeranosLayout.STICK * layout.scale
        watcher.changed(buildList {
            controls.forEachIndexed { i, control -> if (now and (1 shl i) != 0) add(box(control.x, control.y, control.radius)) }
            add(box(layout.stickX, layout.stickY, stick))
            if (!layout.look) add(box(layout.rightX, layout.rightY, stick))
        })
    }

    /** A round control's place in the window, from millimetres. */
    private fun box(x: Float, y: Float, radius: Float) = Rect((x - radius) * pxPerMm, (y - radius) * pxPerMm, (x + radius) * pxPerMm, (y + radius) * pxPerMm)

    /** The room each control takes, the drawer's included, in the window's pixels; none while they are hidden. */
    fun bounds(): List<Rect> {
        drawn
        val touch = touch?.takeIf { isShown } ?: return emptyList()
        val layout = touch.layout
        val stick = GeranosLayout.STICK * layout.scale
        return buildList {
            for (control in layout.controls) add(box(control.x, control.y, control.radius))
            add(box(layout.stickX, layout.stickY, stick))
            if (touch.right != null) add(box(layout.rightX, layout.rightY, stick))
        }
    }

    /** Lets every finger and button go (the stream menu opened, the window lost the keyboard). */
    fun release() {
        touch?.reset()
        send()
        findPlaces()
        redraw()
    }

    private fun mm(px: Float) = px / pxPerMm

    /** One clock for touches and frames: the pointer events' own begins elsewhere. */
    private fun now() = System.nanoTime() / 1_000_000

    fun down(id: Int, x: Float, y: Float) { touch?.down(id, mm(x), mm(y), now()); touched() }
    fun move(id: Int, x: Float, y: Float) { touch?.move(id, mm(x), mm(y), now()); touched() }
    fun up(id: Int, canceled: Boolean = false) { touch?.up(id, now(), canceled); touched() }

    /** A press goes out with its touch, not with the next frame. */
    private fun touched() {
        send()
        findPlaces()
        redraw()
        wake()
    }

    private fun wake() { ticking = true }

    private fun isOn(control: GeranosControl, touch: GeranosTouch) =
        touch.isDown(control.button) || (control.button == GeranosButton.MORE && touch.open) || (control.button == GeranosButton.TOUCHPAD && touch.padHeld)

    /** Draws again if a finger changed the picture, or [anew]: the controls moved, appear or go. A finger that rests changes nothing. */
    private fun redraw(anew: Boolean = false) {
        var on = 0
        var latched = 0
        var moved = anew
        touch?.let { touch ->
            touch.layout.controls.forEachIndexed { i, control ->
                if (isOn(control, touch)) on = on or (1 shl i)
                if (touch.isLatched(control.button)) latched = latched or (1 shl i)
            }
            if (drawnLeft.take(touch.left)) moved = true
            if (touch.right?.let(drawnRight::take) == true) moved = true
        }
        if (!moved && on == drawnOn && latched == drawnLatched) return
        drawnOn = on
        drawnLatched = latched
        drawn++
    }

    /** One frame, [seconds] after the last one; whether another one is needed. */
    private fun frame(seconds: Float): Boolean {
        val touch = touch ?: return false
        touch.tick(seconds, now())
        send()
        findPlaces()
        var moving = glided < 1f
        if (moving) glided = (glided + seconds * 1000 / Motion.FADE).coerceAtMost(1f)
        if (entered != entry) {
            moving = true
            entered += (entry - entered) * (seconds * REVEAL).coerceAtMost(1f)
            if (abs(entry - entered) < .01f) entered = entry
        }
        touch.layout.controls.forEachIndexed { i, control ->
            val goal = if (touch.shown(control)) 1f else 0f
            if (visible[i] != goal) {
                moving = true
                visible[i] += (goal - visible[i]) * (seconds * REVEAL).coerceAtMost(1f)
                if (abs(goal - visible[i]) < .01f) visible[i] = goal
            }
        }
        redraw(anew = moving)
        return touch.busy || moving
    }

    private fun send() {
        val touch = touch ?: return
        state.take(touch)
        if (touch.mouseX != 0f || touch.mouseY != 0f) {
            val dx = (touch.mouseX * COUNTS_PER_MM).toInt()
            val dy = (touch.mouseY * COUNTS_PER_MM).toInt()
            if (dx != 0 || dy != 0) { mouse?.move(dx.toShort(), dy.toShort()); touch.takeMouse(dx / COUNTS_PER_MM, dy / COUNTS_PER_MM) }
        }
        // The finger is on the pad before its click and leaves it after
        if (touch.padHeld && (!padSent || touch.padX != padX || touch.padY != padY)) {
            padX = touch.padX; padY = touch.padY
            touchpad?.contact(if (padSent) MoonBridge.LI_TOUCH_EVENT_MOVE else MoonBridge.LI_TOUCH_EVENT_DOWN, PAD_FINGER, padX, padY)
            padSent = true
        }
        if (state != sent) {
            sent.set(state)
            report(sent)
            resend = RESENDS
            main.removeCallbacks(resender)
            main.postDelayed(resender, RESEND_MS)
        }
        if (!touch.padHeld && padSent) {
            padSent = false
            touchpad?.contact(MoonBridge.LI_TOUCH_EVENT_UP, PAD_FINGER, padX, padY)
        }
    }

    /** A stick as it was drawn last. */
    private class DrawnStick {
        private var held = false
        private var baseX = 0f
        private var baseY = 0f
        private var x = 0f
        private var y = 0f

        /** Takes [stick] over; whether it looks different now. */
        fun take(stick: GeranosStick): Boolean {
            if (held == stick.held && baseX == stick.baseX && baseY == stick.baseY && x == stick.x && y == stick.y) return false
            held = stick.held; baseX = stick.baseX; baseY = stick.baseY; x = stick.x; y = stick.y
            return true
        }
    }

    private fun report(state: PadState) {
        pad?.report(state.buttons, state.leftX, state.leftY, state.rightX, state.rightY, state.leftTrigger, state.rightTrigger)
    }

    /** The controls as the PC gets them. */
    private inner class PadState {
        var buttons = 0
        var leftX = 0
        var leftY = 0
        var rightX = 0
        var rightY = 0
        var leftTrigger = 0
        var rightTrigger = 0

        fun take(touch: GeranosTouch) {
            buttons = 0
            for (button in GeranosButton.entries) if (touch.isDown(button)) buttons = buttons or flag(button, playStation)
            leftX = axis(touch.left.x); leftY = axis(-touch.left.y)
            rightX = axis(touch.rightX); rightY = axis(-touch.rightY)
            leftTrigger = if (touch.isDown(GeranosButton.LT)) 255 else 0
            rightTrigger = if (touch.isDown(GeranosButton.RT)) 255 else 0
        }

        fun set(o: PadState) {
            buttons = o.buttons; leftX = o.leftX; leftY = o.leftY; rightX = o.rightX; rightY = o.rightY
            leftTrigger = o.leftTrigger; rightTrigger = o.rightTrigger
        }

        override fun equals(other: Any?) = other is PadState && buttons == other.buttons && leftX == other.leftX && leftY == other.leftY &&
            rightX == other.rightX && rightY == other.rightY && leftTrigger == other.leftTrigger && rightTrigger == other.rightTrigger

        override fun hashCode() = buttons
    }

    /** The controls over the picture: it takes no pointer itself ([fingers] does). */
    @Composable
    fun Picture(modifier: Modifier = Modifier) {
        val density = LocalDensity.current.density
        val scale = density / (rememberPanelMmPerDp() ?: (25.4f / 160f))
        style.measurer = rememberTextMeasurer()
        SideEffect { layOut(width, height, scale) }
        if (ticking) LaunchedEffect(this) {
            var last = 0L
            while (ticking) withFrameNanos { time ->
                val seconds = if (last == 0L) FIRST_FRAME else ((time - last) / 1e9f).coerceIn(0f, LONGEST_FRAME)
                last = time
                if (!frame(seconds)) ticking = false
            }
        }
        Spacer(modifier.fillMaxSize().onSizeChanged { layOut(it.width, it.height, scale) }.drawBehind {
            drawn
            if (entered > 0f) draw()
        })
    }

    private fun DrawScope.draw() {
        val touch = touch ?: return
        touch.layout.controls.forEachIndexed { i, control ->
            val shown = visible[i] * entered
            if (shown <= 0f) return@forEachIndexed
            val on = isOn(control, touch)
            val center = Offset(onTheWay(i * 3, control.x) * pxPerMm, onTheWay(i * 3 + 1, control.y) * pxPerMm)
            val radius = onTheWay(i * 3 + 2, control.radius) * pxPerMm * (.7f + .3f * shown) * if (on) .94f else 1f
            style.drawButton(this, center, radius, label(control.button), on, opacity * shown)
            when (control.button) {
                GeranosButton.UP -> style.drawArrow(this, center, radius, 0f, -1f, on, opacity * shown)
                GeranosButton.DOWN -> style.drawArrow(this, center, radius, 0f, 1f, on, opacity * shown)
                GeranosButton.LEFT -> style.drawArrow(this, center, radius, -1f, 0f, on, opacity * shown)
                GeranosButton.RIGHT -> style.drawArrow(this, center, radius, 1f, 0f, on, opacity * shown)
                else -> {}
            }
            if (touch.isLatched(control.button)) style.drawLatch(this, center, radius, opacity * entered)
        }
        stick(touch, touch.left, touch.layout.controls.size * 3)
        touch.right?.let { stick(touch, it, touch.layout.controls.size * 3 + 3) }
    }

    /** [at]: the stick's place among [places]; a held one is where the thumb has it. */
    private fun DrawScope.stick(touch: GeranosTouch, stick: GeranosStick, at: Int) {
        val radius = onTheWay(at + 2, GeranosLayout.STICK * touch.layout.scale) * pxPerMm * (.7f + .3f * entered)
        val reach = hypot(stick.x, stick.y)
        val k = if (reach > 1f) 1f / reach else 1f
        val center = Offset((if (stick.held) stick.baseX else onTheWay(at, stick.baseX)) * pxPerMm, (if (stick.held) stick.baseY else onTheWay(at + 1, stick.baseY)) * pxPerMm)
        style.drawStick(this, center, radius, center + Offset(stick.x, stick.y) * (k * GeranosStick.TRAVEL * pxPerMm), radius / 2, stick.held, opacity * entered)
    }

    /** What a button says; null for the cross, which gets an arrow. */
    private fun label(button: GeranosButton): String? = when (button) {
        GeranosButton.A -> if (playStation) Symbols.FACE_CROSS else "A"
        GeranosButton.B -> if (playStation) Symbols.FACE_CIRCLE else "B"
        GeranosButton.X -> if (playStation) Symbols.FACE_SQUARE else "X"
        GeranosButton.Y -> if (playStation) Symbols.FACE_TRIANGLE else "Y"
        GeranosButton.LB -> if (playStation) "L1" else "LB"
        GeranosButton.RB -> if (playStation) "R1" else "RB"
        GeranosButton.LT -> if (playStation) "L2" else "LT"
        GeranosButton.RT -> if (playStation) "R2" else "RT"
        GeranosButton.L3 -> "L3"
        GeranosButton.R3 -> "R3"
        GeranosButton.UP, GeranosButton.DOWN, GeranosButton.LEFT, GeranosButton.RIGHT -> null
        GeranosButton.BACK -> if (playStation) Symbols.PAD_DUALSENSE_CREATE else Symbols.FILTER_NONE
        GeranosButton.GUIDE -> if (playStation) Symbols.PAD_DUALSENSE_PS else Symbols.HOME
        GeranosButton.START -> if (playStation) Symbols.PAD_DUALSENSE_OPTIONS else Symbols.MENU
        GeranosButton.TOUCHPAD -> Symbols.TOUCHPAD
        GeranosButton.MORE -> Symbols.MORE_HORIZ
    }

    companion object {
        /** [GeranosLayout.base] of the screen DELOS starts on, for sizes stored before it counted ([GeranosMigration]). */
        fun base(): Float {
            if (GraphicsEnvironment.isHeadless()) return 1f
            val screen = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
            return base(minOf(screen.bounds.width, screen.bounds.height), panelMmPerDp(screen.defaultTransform.scaleX.toFloat()))
        }

        /** The same of a screen whose short side has [shortDp], [mmPerDp] of them known or not (as [Picture] lays them out). */
        internal fun base(shortDp: Int, mmPerDp: Float?): Float = GeranosLayout.base(shortDp * (mmPerDp ?: (25.4f / 160f)))

        private const val RESENDS = 3

        /** Away from the fingers of a pad's own touchpad, of the stream (both from 0) and of the companion screen (from 0x70). */
        private const val PAD_FINGER = 0x60
        private const val RESEND_MS = 25L
        private const val FIRST_FRAME = .008f

        /** A frame that took longer turns the camera no farther than this. */
        private const val LONGEST_FRAME = .05f

        /** How fast a control appears: about 200 ms. */
        private const val REVEAL = 18f

        /** The mouse's way for one mm of swipe. */
        private const val COUNTS_PER_MM = 12f

        /** The PC's flag of [button]; the triggers are analog and the drawer's button is ours. */
        internal fun flag(button: GeranosButton, playStation: Boolean): Int = when (button) {
            GeranosButton.A -> ControllerPacket.A_FLAG
            GeranosButton.B -> ControllerPacket.B_FLAG
            GeranosButton.X -> ControllerPacket.X_FLAG
            GeranosButton.Y -> ControllerPacket.Y_FLAG
            GeranosButton.LB -> ControllerPacket.LB_FLAG
            GeranosButton.RB -> ControllerPacket.RB_FLAG
            GeranosButton.L3 -> ControllerPacket.LS_CLK_FLAG
            GeranosButton.R3 -> ControllerPacket.RS_CLK_FLAG
            GeranosButton.UP -> ControllerPacket.UP_FLAG
            GeranosButton.DOWN -> ControllerPacket.DOWN_FLAG
            GeranosButton.LEFT -> ControllerPacket.LEFT_FLAG
            GeranosButton.RIGHT -> ControllerPacket.RIGHT_FLAG
            // Create is the misc button of a PlayStation stream
            GeranosButton.BACK -> if (playStation) ControllerPacket.MISC_FLAG else ControllerPacket.BACK_FLAG
            GeranosButton.START -> ControllerPacket.PLAY_FLAG
            GeranosButton.GUIDE -> ControllerPacket.SPECIAL_BUTTON_FLAG
            GeranosButton.TOUCHPAD -> ControllerPacket.TOUCHPAD_FLAG
            GeranosButton.LT, GeranosButton.RT, GeranosButton.MORE -> 0
        }

        private fun axis(value: Float): Int = (value.coerceIn(-1f, 1f) * 0x7FFE).toInt()
    }
}

/** What a finger did, for the gesture that sees it before the controls ([fingers]). */
enum class GeranosFinger { DOWN, MOVE, UP }

/**
 * Every finger that goes down on this layer while [controls] show is theirs, before anything below sees it: put it around the picture, whose
 * handlers skip a consumed touch. A finger stays with the one that saw its press until it lifts, however the controls come and go meanwhile:
 * else the picture's would never go up on the PC. The mouse goes past. [first] sees each step before them (the stream menu's swipe: the number
 * of fingers down and the place) and takes the finger when it returns true.
 */
fun Modifier.fingers(controls: GeranosControls, first: (GeranosFinger, Int, Offset) -> Boolean = { _, _, _ -> false }): Modifier = pointerInput(controls) {
    val ours = HashSet<Long>()
    val taken = HashSet<Long>()
    val held = HashSet<Long>()
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val shown = controls.isShown
            if (!shown) { taken.clear(); held.clear() }
            val down = event.changes.count { it.type == PointerType.Touch && it.pressed }
            for (change in event.changes) {
                if (change.type != PointerType.Touch) continue
                val id = change.id.value
                val step = when {
                    change.pressed && !change.previousPressed -> GeranosFinger.DOWN
                    !change.pressed && change.previousPressed -> GeranosFinger.UP
                    else -> GeranosFinger.MOVE
                }
                if (step == GeranosFinger.DOWN && shown) ours += id
                if (id !in ours) continue
                if (step == GeranosFinger.UP) ours -= id
                val at = change.position
                if (shown && (step != GeranosFinger.MOVE || at != change.previousPosition)) {
                    if (first(step, down, at) && taken.add(id) && held.remove(id)) controls.up(id.toInt(), canceled = true)
                    if (id !in taken) when (step) {
                        GeranosFinger.DOWN -> { held += id; controls.down(id.toInt(), at.x, at.y) }
                        GeranosFinger.MOVE -> controls.move(id.toInt(), at.x, at.y)
                        GeranosFinger.UP -> if (held.remove(id)) controls.up(id.toInt())
                    }
                    if (step == GeranosFinger.UP) taken -= id
                }
                change.consume()
            }
        }
    }
}
