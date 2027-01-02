package com.limelight.binding.input.geranos

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.limelight.binding.input.ControllerHandler
import com.limelight.binding.input.OscStyle
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.EaseOut
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.panelMmPerDp
import kotlin.math.abs
import kotlin.math.hypot

/** Takes the camera's mouse movement, in counts. */
fun interface GeranosMouse { fun move(dx: Short, dy: Short) }

/** A finger on the console's touchpad: a `MoonBridge.LI_TOUCH_EVENT_*`, its id, and its place from 0 to 1 over the pad (`PsConnection.touchpadContact`). */
fun interface GeranosTouchpad { fun contact(event: Byte, id: Int, x: Float, y: Float) }

/** Learns where the visible controls stand, pixels of the frame they lie on; empty while they are hidden. */
fun interface GeranosPlaces { fun changed(places: List<RectF>) }

/**
 * DELOS Geranos over a stream (docs/gui/GERANOS.md): one view that owns every finger ([GeranosTouch]) and draws the controls in the
 * on-screen controls' style, in the colours and with the names of the stream's [side]. [pad] null draws and reacts without sending anything (a preview).
 */
class GeranosControls(
    private val pad: ControllerHandler?, private val frame: FrameLayout, context: Context,
    settings: GeranosSettings, private var haptics: Boolean, side: PlatformSide, opacity: Int, private val mouse: GeranosMouse?,
    private val touchpad: GeranosTouchpad? = null,
) {
    private val playStation = side == PlatformSide.PLAYSTATION
    private val console = side != PlatformSide.PC
    private var settings = here(settings)
    private val view = GeranosView(context)
    private var wanted = false
    private var opacity = opacity / 100f
    private var watcher: GeranosPlaces? = null

    /** Tells [places] where the visible controls stand (the sticks at rest), now and each time that changes: never for a touch alone. */
    fun watch(places: GeranosPlaces) {
        watcher = places
        view.findPlaces(anew = true)
    }

    /**
     * The compact statistics have the upper [top] pixels of the frame, in need no more than [least]; 0: none. The controls make room for them
     * (rule L19) and tell their new places at once; they are drawn on the way there, without [glide] not.
     */
    fun makeRoom(top: Float, least: Float, glide: Boolean) = view.makeRoom(top, least, glide)

    /**
     * Whether the first finger, at ([x], [y]) in the window, begins the stream menu's swipe; the lowest [dead] px of the edge are the system's. It is
     * then no finger of these controls: it moves neither the stick nor the camera. Null while they are hidden.
     */
    fun beginsMenuSwipe(x: Float, y: Float, dead: Float): Boolean? = view.beginsMenuSwipe(x, y, dead)

    init { OscStyle.refresh(context, side) }

    /** A console has no mouse, PlayStation a touchpad to click. */
    private fun here(settings: GeranosSettings) = if (console) settings.copy(camera = GeranosCamera.STICK, touchpad = playStation) else settings

    /** Other choices while the stream runs: the controls lay themselves out again at once. */
    fun update(settings: GeranosSettings, haptics: Boolean, opacity: Int) {
        this.settings = here(settings)
        this.haptics = haptics
        this.opacity = opacity / 100f
        view.layOut()
    }

    /** Whether they are to be visible, unaffected by a temporary hide. */
    val isShown get() = wanted

    /** Takes their place in the frame, among what lies on the stream already, before they show. */
    fun attach() {
        if (view.parent == null) frame.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    /** Shows them; [animated]: they grow out of their places, as a button of the drawer does. */
    @JvmOverloads
    fun show(animated: Boolean = false) {
        wanted = true
        attach()
        view.enter(animated)
    }

    /** Hides them, everything held let go first; a [temporary] hide (Picture-in-Picture) keeps [isShown]. [animated]: the way of [show] back. */
    @JvmOverloads
    fun hide(temporary: Boolean, animated: Boolean = false) {
        view.release()
        view.leave(animated)
        if (!temporary) wanted = false
    }

    /** Takes them off the stream for good. */
    fun remove() {
        hide(false)
        frame.removeView(view)
    }

    /** Lays them out on the frame they are drawn in, and again whenever its size changes. */
    fun refreshLayout() = view.layOut()

    /** Adds the room each control takes to [out], in px of the frame they are drawn in; nothing while they are hidden. */
    fun addBounds(out: MutableList<RectF>) = view.addBounds(out)

    @SuppressLint("ViewConstructor")
    private inner class GeranosView(context: Context) : View(context), Choreographer.FrameCallback {
        private val density = resources.displayMetrics.density
        private val pxPerMm = density / (panelMmPerDp(context) ?: (25.4f / 160f))
        private var touch: GeranosTouch? = null
        private var insetLeft = 0

        /** How visible each control is, 0 to 1: a hidden button grows out of its place. */
        private var visible = FloatArray(0)

        /** They are there or on their way in; how far, 0 to 1, for all of them. On their way out they take no finger and no room. */
        private var up = false
        private var entered = 0f

        /** What [makeRoom] was asked for. */
        private var topRoom = 0f
        private var leastRoom = 0f

        /** Where the controls glide from, [glided] of 1 on their way: x, y and radius of each, then of the sticks, mm. */
        private var from = FloatArray(0)
        private var glided = 1f

        /** What the fingers change of the picture, as drawn last: the controls that are down and that stay down by themselves, a bit each, and the sticks. */
        private var drawnOn = 0
        private var drawnLatched = 0
        private val drawnLeft = DrawnStick()
        private val drawnRight = DrawnStick()

        /** The controls the [watcher] knows, a bit each; 0 while hidden. */
        private var placed = 0
        private var ticking = false
        private var lastFrame = 0L
        private val sent = PadState()
        private val state = PadState()
        private var resend = 0

        /** The next first finger is the stream menu's ([beginsMenuSwipe]). */
        private var menus = false
        private val place = IntArray(2)

        /** The finger the console knows on its touchpad. */
        private var padSent = false
        private var padX = 0f
        private var padY = 0f
        private val main = Handler(Looper.getMainLooper())

        // A lost packet must not leave a stick or a button held: the last state goes out three more times
        private val resender = object : Runnable {
            override fun run() {
                if (resend <= 0) return
                resend--
                report(sent)
                main.postDelayed(this, RESEND_MS)
            }
        }

        init {
            visibility = GONE
            isHapticFeedbackEnabled = true
            contentDescription = "DELOS Geranos" // l10n-ignore: product name
            ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets -> layOut(); insets }
        }

        fun layOut() {
            if (width == 0 || height == 0) return
            release()
            val cutout = ViewCompat.getRootWindowInsets(this)?.getInsets(WindowInsetsCompat.Type.displayCutout())
            insetLeft = cutout?.left ?: 0
            val room = width - insetLeft - (cutout?.right ?: 0)
            val layout = GeranosLayout(room / pxPerMm, (height - (cutout?.bottom ?: 0)) / pxPerMm, settings, topRoom / pxPerMm, leastRoom / pxPerMm)
            glided = 1f
            val next = GeranosTouch(layout) {
                // The motor plays one vibration at a time: a tick would end the game's rumble, which lasts until its next value
                if (haptics && pad?.isGameRumbling != true) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            }
            touch = next
            visible = FloatArray(layout.controls.size) { if (next.shown(layout.controls[it])) 1f else 0f }
            findPlaces(anew = true)
            redraw(anew = true)
            if (entered != entry) wake()
        }

        private val entry get() = if (up) 1f else 0f

        fun enter(animated: Boolean) {
            up = true
            if (!animated) entered = 1f
            visibility = VISIBLE
            findPlaces()
            redraw(anew = true)
            wake()
        }

        fun leave(animated: Boolean) {
            up = false
            if (!animated || touch == null) entered = 0f
            if (entered == 0f) visibility = GONE else wake()
            findPlaces()
        }

        fun makeRoom(top: Float, least: Float, glide: Boolean) {
            if (top == topRoom && least == leastRoom) return
            topRoom = top
            leastRoom = least
            val touch = touch ?: return
            val old = touch.layout
            val drawn = places(old).also { for (i in it.indices) it[i] = onTheWay(i, it[i]) }
            val next = GeranosLayout(old.width, old.height, old.settings, top / pxPerMm, least / pxPerMm)
            touch.moveTo(next)
            if (places(next).contentEquals(drawn)) return
            from = drawn
            glided = if (glide && up) 0f else 1f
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
        fun findPlaces(anew: Boolean = false) {
            val watcher = watcher ?: return
            val touch = touch ?: return
            val controls = touch.layout.controls
            var now = 0
            if (up) for (i in controls.indices) if (touch.shown(controls[i])) now = now or (1 shl i)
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

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layOut()

        /** A round control's place in this view, from millimetres. */
        private fun box(x: Float, y: Float, radius: Float) =
            RectF(insetLeft + (x - radius) * pxPerMm, (y - radius) * pxPerMm, insetLeft + (x + radius) * pxPerMm, (y + radius) * pxPerMm)

        /** The controls' room, the drawer's included: it opens without anything else moving. */
        fun addBounds(out: MutableList<RectF>) {
            val touch = touch?.takeIf { up } ?: return
            val layout = touch.layout
            val stick = GeranosLayout.STICK * layout.scale
            for (control in layout.controls) out += box(control.x, control.y, control.radius)
            out += box(layout.stickX, layout.stickY, stick)
            if (touch.right != null) out += box(layout.rightX, layout.rightY, stick)
        }

        /** Lets every finger and button go. */
        fun release() {
            touch?.reset()
            send()
            findPlaces()
            redraw()
        }

        override fun onDetachedFromWindow() {
            release()
            Choreographer.getInstance().removeFrameCallback(this)
            ticking = false
            super.onDetachedFromWindow()
        }

        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            if (!hasWindowFocus) release()
            super.onWindowFocusChanged(hasWindowFocus)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val touch = touch?.takeIf { up } ?: return false
            val now = event.eventTime
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> event.actionIndex.let {
                    if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN || !menus) touch.down(event.getPointerId(it), mmX(event.getX(it)), mmY(event.getY(it)), now)
                }
                MotionEvent.ACTION_MOVE -> {
                    for (h in 0 until event.historySize) for (p in 0 until event.pointerCount)
                        touch.move(event.getPointerId(p), mmX(event.getHistoricalX(p, h)), mmY(event.getHistoricalY(p, h)), event.getHistoricalEventTime(h))
                    for (p in 0 until event.pointerCount) touch.move(event.getPointerId(p), mmX(event.getX(p)), mmY(event.getY(p)), now)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                    touch.up(event.getPointerId(event.actionIndex), now, canceled = event.flags and MotionEvent.FLAG_CANCELED != 0)
                MotionEvent.ACTION_CANCEL -> for (p in 0 until event.pointerCount) touch.up(event.getPointerId(p), now, canceled = true)
            }
            // A press goes out with its touch, not with the next frame
            send()
            findPlaces()
            redraw()
            wake()
            return true
        }

        fun beginsMenuSwipe(x: Float, y: Float, dead: Float): Boolean? {
            val touch = touch?.takeIf { up } ?: return null
            getLocationInWindow(place)
            menus = touch.layout.beginsMenuSwipe(mmX(x - place[0]), mmY(y - place[1]), dead / pxPerMm, touch::shown)
            return menus
        }

        private fun mmX(x: Float) = (x - insetLeft) / pxPerMm
        private fun mmY(y: Float) = y / pxPerMm

        private fun isOn(control: GeranosControl, touch: GeranosTouch) =
            touch.isDown(control.button) || (control.button == GeranosButton.MORE && touch.open) || (control.button == GeranosButton.TOUCHPAD && touch.padHeld)

        /** Draws again if a finger changed the picture, or [anew]: the controls moved, appear or go. A finger that rests changes nothing. */
        private fun redraw(anew: Boolean = false) {
            val touch = touch ?: return
            var on = 0
            var latched = 0
            touch.layout.controls.forEachIndexed { i, control ->
                if (isOn(control, touch)) on = on or (1 shl i)
                if (touch.isLatched(control.button)) latched = latched or (1 shl i)
            }
            val left = drawnLeft.take(touch.left)
            val right = touch.right?.let(drawnRight::take) == true
            if (!anew && !left && !right && on == drawnOn && latched == drawnLatched) return
            drawnOn = on
            drawnLatched = latched
            invalidate()
        }

        private fun wake() {
            if (ticking) return
            ticking = true
            lastFrame = 0
            Choreographer.getInstance().postFrameCallback(this)
        }

        override fun doFrame(frameTimeNanos: Long) {
            val touch = touch
            if (touch == null) { ticking = false; return }
            val seconds = if (lastFrame == 0L) FIRST_FRAME else ((frameTimeNanos - lastFrame) / 1e9f).coerceIn(0f, LONGEST_FRAME)
            lastFrame = frameTimeNanos
            touch.tick(seconds, android.os.SystemClock.uptimeMillis())
            send()
            findPlaces()
            var moving = glided < 1f
            if (moving) glided = (glided + seconds * 1000 / Motion.FADE).coerceAtMost(1f)
            if (entered != entry) {
                moving = true
                entered += (entry - entered) * (seconds * REVEAL).coerceAtMost(1f)
                if (abs(entry - entered) < .01f) entered = entry
                if (entered == 0f) visibility = GONE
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
            if (touch.busy || moving) Choreographer.getInstance().postFrameCallback(this) else ticking = false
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

        private fun report(state: PadState) {
            pad?.reportOscState(state.buttons, state.leftX, state.leftY, state.rightX, state.rightY, state.leftTrigger, state.rightTrigger)
        }

        /** The controls as the PC gets them. */
        private inner class PadState {
            var buttons = 0
            var leftX: Short = 0
            var leftY: Short = 0
            var rightX: Short = 0
            var rightY: Short = 0
            var leftTrigger: Byte = 0
            var rightTrigger: Byte = 0

            fun take(touch: GeranosTouch) {
                buttons = 0
                for (button in GeranosButton.entries) if (touch.isDown(button)) buttons = buttons or flag(button, playStation)
                leftX = axis(touch.left.x); leftY = axis(-touch.left.y)
                rightX = axis(touch.rightX); rightY = axis(-touch.rightY)
                leftTrigger = if (touch.isDown(GeranosButton.LT)) -1 else 0
                rightTrigger = if (touch.isDown(GeranosButton.RT)) -1 else 0
            }

            fun set(o: PadState) {
                buttons = o.buttons; leftX = o.leftX; leftY = o.leftY; rightX = o.rightX; rightY = o.rightY
                leftTrigger = o.leftTrigger; rightTrigger = o.rightTrigger
            }

            override fun equals(other: Any?) = other is PadState && buttons == other.buttons && leftX == other.leftX && leftY == other.leftY &&
                rightX == other.rightX && rightY == other.rightY && leftTrigger == other.leftTrigger && rightTrigger == other.rightTrigger

            override fun hashCode() = buttons
        }

        override fun onDraw(canvas: Canvas) {
            val touch = touch ?: return
            canvas.save()
            canvas.translate(insetLeft.toFloat(), 0f)
            touch.layout.controls.forEachIndexed { i, control ->
                val shown = visible[i] * entered
                if (shown <= 0f) return@forEachIndexed
                val on = isOn(control, touch)
                val x = onTheWay(i * 3, control.x) * pxPerMm
                val y = onTheWay(i * 3 + 1, control.y) * pxPerMm
                val radius = onTheWay(i * 3 + 2, control.radius) * pxPerMm * (.7f + .3f * shown) * if (on) .94f else 1f
                canvas.save()
                canvas.translate(x - radius, y - radius)
                OscStyle.drawButton(canvas, radius * 2, radius * 2, label(control.button), on, opacity * shown, density)
                when (control.button) {
                    GeranosButton.UP -> OscStyle.drawArrow(canvas, radius, 0f, -1f, on, opacity * shown)
                    GeranosButton.DOWN -> OscStyle.drawArrow(canvas, radius, 0f, 1f, on, opacity * shown)
                    GeranosButton.LEFT -> OscStyle.drawArrow(canvas, radius, -1f, 0f, on, opacity * shown)
                    GeranosButton.RIGHT -> OscStyle.drawArrow(canvas, radius, 1f, 0f, on, opacity * shown)
                    else -> {}
                }
                canvas.restore()
                if (touch.isLatched(control.button)) OscStyle.drawLatch(canvas, x, y, radius, opacity, density)
            }
            stick(canvas, touch.left, touch.layout.controls.size * 3)
            touch.right?.let { stick(canvas, it, touch.layout.controls.size * 3 + 3) }
            canvas.restore()
        }

        /** [at]: the stick's place among [places]; a held one is where the thumb has it. */
        private fun stick(canvas: Canvas, stick: GeranosStick, at: Int) {
            val radius = onTheWay(at + 2, GeranosLayout.STICK * (touch?.layout?.scale ?: 1f)) * pxPerMm * (.7f + .3f * entered)
            val reach = hypot(stick.x, stick.y)
            val k = if (reach > 1f) 1f / reach else 1f
            val cx = (if (stick.held) stick.baseX else onTheWay(at, stick.baseX)) * pxPerMm
            val cy = (if (stick.held) stick.baseY else onTheWay(at + 1, stick.baseY)) * pxPerMm
            OscStyle.drawStick(canvas, cx, cy, radius, cx + stick.x * k * GeranosStick.TRAVEL * pxPerMm, cy + stick.y * k * GeranosStick.TRAVEL * pxPerMm,
                radius / 2, stick.held, opacity * entered, density)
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

    companion object {
        /** [GeranosLayout.base] of the device's own screen, for sizes stored before it counted ([GeranosMigration]). */
        @JvmStatic
        @Suppress("DEPRECATION")
        fun base(context: Context): Float {
            val display = context.getSystemService(android.view.WindowManager::class.java)?.defaultDisplay ?: return 1f
            val real = android.util.DisplayMetrics().also(display::getRealMetrics)
            return GeranosLayout.base(minOf(real.widthPixels, real.heightPixels) / real.density * (panelMmPerDp(context) ?: (25.4f / 160f)))
        }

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

        private fun axis(value: Float): Short = (value.coerceIn(-1f, 1f) * 0x7FFE).toInt().toShort()
    }
}
