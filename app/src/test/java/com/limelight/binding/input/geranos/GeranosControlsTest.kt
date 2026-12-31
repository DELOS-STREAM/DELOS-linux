package com.limelight.binding.input.geranos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.limelight.binding.input.ControllerHandler
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.panelMmPerDp
import java.time.Duration
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer

/** The overlay itself: what its touches send to the PC, that nothing stays held, and that a change of the settings applies at once. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class], qualifiers = "w960dp-h540dp-land-mdpi")
class GeranosControlsTest {
    private data class Sent(val buttons: Int, val leftX: Int, val rightX: Int, val leftTrigger: Int, val rightTrigger: Int)

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val pxPerMm = context.resources.displayMetrics.density / (panelMmPerDp(context) ?: (25.4f / 160f))
    private val frame = FrameLayout(context)
    private val sent = mutableListOf<Sent>()
    private val moves = mutableListOf<Pair<Int, Int>>()
    private val contacts = mutableListOf<Pair<Int, Int>>()
    private val pad = Mockito.mock(ControllerHandler::class.java) { call ->
        if (call.method.name == "reportOscState") call.arguments.map { (it as Number).toInt() }.let { sent += Sent(it[0], it[1], it[3], it[5], it[6]) }
        if (call.method.name == "isGameRumbling") gameRumbles else null
    }
    private var gameRumbles = false
    private var downAt = 0L

    // Frames 16 ms apart: the default clock stands still, so an overlay that draws while a finger is down would never settle
    @Before
    fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    private fun controls(settings: GeranosSettings, playStation: Boolean = false) =
        GeranosControls(pad, frame, context, settings, true, if (playStation) PlatformSide.PLAYSTATION else PlatformSide.PC, 60,
            { dx, dy -> moves += dx.toInt() to dy.toInt() }, { event, _, x, _ -> contacts += event.toInt() to (x * 100).toInt() }).also {
            it.show()
            layOut()
        }

    private fun layOut() {
        frame.measure(View.MeasureSpec.makeMeasureSpec(960, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(540, View.MeasureSpec.EXACTLY))
        frame.layout(0, 0, 960, 540)
    }

    private fun place(settings: GeranosSettings, button: GeranosButton) =
        GeranosLayout(960 / pxPerMm, 540 / pxPerMm, settings).controls.first { it.button == button }.let { it.x * pxPerMm to it.y * pxPerMm }

    private fun touch(action: Int, at: Pair<Float, Float>) {
        if (action == MotionEvent.ACTION_DOWN) downAt = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action, at.first, at.second, 0)
        frame.getChildAt(0).onTouchEvent(event)
        event.recycle()
    }

    // In steps: the paused frame clock hands out one frame for each time the clock is moved on
    private fun pass(ms: Long) = repeat((ms / 4).toInt()) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(4)) }

    private fun swipe(from: Pair<Float, Float>, dx: Float) {
        touch(MotionEvent.ACTION_DOWN, from)
        for (step in 1..10) { pass(8); touch(MotionEvent.ACTION_MOVE, from.first + dx * step / 10 to from.second) }
    }

    private val released = Sent(0, 0, 0, 0, 0)

    @Test
    fun itsRoomIsEveryControlAndStickWhileItShows() {
        for ((kind, sticks) in listOf(GeranosKind.CLEAN to 1, GeranosKind.GAMEPAD to 2)) {
            val settings = GeranosSettings(kind = kind)
            val controls = controls(settings)
            val bounds = mutableListOf<android.graphics.RectF>().also(controls::addBounds)
            assertEquals(GeranosLayout(960 / pxPerMm, 540 / pxPerMm, settings).controls.size + sticks, bounds.size)
            val (x, y) = place(settings, GeranosButton.A)
            assertTrue("$kind", bounds.any { it.contains(x, y) })
            controls.hide(true)
            assertEquals(emptyList<android.graphics.RectF>(), mutableListOf<android.graphics.RectF>().also(controls::addBounds))
            controls.remove()
        }
    }

    @Test
    fun aHeldButtonGoesDownAfterTheGuardAndUpWithTheFinger() {
        val settings = GeranosSettings()
        controls(settings)
        touch(MotionEvent.ACTION_DOWN, place(settings, GeranosButton.A))
        assertTrue("a swipe may still come", sent.none { it.buttons != 0 })
        pass(200)
        assertEquals(ControllerPacket.A_FLAG, sent.last().buttons)
        touch(MotionEvent.ACTION_UP, place(settings, GeranosButton.A))
        pass(200)
        assertEquals(released, sent.last())
    }

    @Test
    fun theLargeTriggerFiresWithItsTouchAndItsReleaseIsRepeated() {
        val settings = GeranosSettings(main = GeranosButton.RT, toggles = false)
        controls(settings)
        touch(MotionEvent.ACTION_DOWN, place(settings, GeranosButton.RT))
        assertEquals("a full trigger, at once", -1, sent.last().rightTrigger)
        pass(200)
        sent.clear()
        touch(MotionEvent.ACTION_UP, place(settings, GeranosButton.RT))
        pass(300)
        assertEquals("the release and three repeats, so a lost packet leaves nothing held", List(4) { released }, sent)
    }

    @Test
    fun aFingerInTheFreeMiddleIsTheMenusAndEveryOtherOneIsTheirs() {
        val controls = controls(GeranosSettings())
        val middle = 480f to 540f - 8 * pxPerMm
        for ((at, starts) in listOf(middle to true, place(GeranosSettings(), GeranosButton.X) to false, (40f to middle.second) to false, (middle.first to 300f) to false))
            assertEquals("$at", starts, controls.beginsMenuSwipe(at.first, at.second, 24f))
        controls.beginsMenuSwipe(middle.first, middle.second, 24f)
        swipe(middle, 100f)
        assertTrue("neither the camera nor the stick", sent.none { it != released })
        touch(MotionEvent.ACTION_UP, middle)
        // The drawer opens over that place: its D-pad is the D-pad
        val down = place(GeranosSettings(), GeranosButton.DOWN)
        assertEquals(true, controls.beginsMenuSwipe(down.first, down.second, 24f))
        controls.beginsMenuSwipe(place(GeranosSettings(), GeranosButton.MORE).first, 0f, 24f)
        touch(MotionEvent.ACTION_DOWN, place(GeranosSettings(), GeranosButton.MORE))
        touch(MotionEvent.ACTION_UP, place(GeranosSettings(), GeranosButton.MORE))
        assertEquals(false, controls.beginsMenuSwipe(down.first, down.second, 24f))
        touch(MotionEvent.ACTION_DOWN, down)
        pass(200)
        assertEquals(ControllerPacket.DOWN_FLAG, sent.last().buttons)
        touch(MotionEvent.ACTION_UP, down)
        pass(5000)
        controls.beginsMenuSwipe(560f, 120f, 24f)
        swipe(560f to 120f, 100f)
        assertTrue("the next one turns the camera", sent.any { it.rightX > 0 })
        controls.hide(true)
        assertEquals("hidden", null, controls.beginsMenuSwipe(middle.first, middle.second, 24f))
    }

    @Test
    fun aSwipeTurnsTheRightStickAndEndsInTheMiddle() {
        controls(GeranosSettings())
        swipe(560f to 120f, 100f)
        assertTrue(sent.any { it.rightX > 0 })
        assertTrue("no button on the way", sent.none { it.buttons != 0 })
        touch(MotionEvent.ACTION_UP, 660f to 120f)
        pass(500)
        assertEquals(released, sent.last())
    }

    @Test
    fun theMouseCameraMovesTheMouseExceptOnPlayStation() {
        val settings = GeranosSettings(camera = GeranosCamera.MOUSE)
        controls(settings).also { swipe(560f to 120f, 100f); it.remove() }
        assertTrue(moves.sumOf { it.first } > 0)
        assertTrue(sent.none { it.rightX != 0 })
        moves.clear()
        controls(settings, playStation = true)
        swipe(560f to 120f, 100f)
        assertTrue(moves.isEmpty())
        assertTrue(sent.any { it.rightX > 0 })
    }

    @Test
    fun everythingIsLetGoWhenTheControlsGoAwayOrChange() {
        val settings = GeranosSettings(main = GeranosButton.RT, toggles = false)
        val ways = mapOf<String, (GeranosControls) -> Unit>(
            "hidden for a while" to { it.hide(true) }, "switched off" to { it.hide(false) }, "taken away" to { it.remove() },
            "another layout" to { it.update(settings.copy(kind = GeranosKind.ACTION), true, 60) },
            "the window lost" to { frame.getChildAt(0).onWindowFocusChanged(false) },
        )
        for ((name, act) in ways) {
            val controls = controls(settings)
            touch(MotionEvent.ACTION_DOWN, place(settings, GeranosButton.RT))
            assertEquals(name, -1, sent.last().rightTrigger)
            act(controls)
            assertEquals(name, released, sent.last())
            controls.remove()
        }
        assertEquals(0, frame.childCount)
    }

    @Test
    fun theyLetEverythingGoGrowInAndShrinkAwayAndTakeNoFingerOnTheWayOut() {
        val settings = GeranosSettings(main = GeranosButton.RT, toggles = false)
        val controls = controls(settings)
        val view = frame.getChildAt(0)
        val told = mutableListOf<List<RectF>>()
        controls.watch { told += it }
        touch(MotionEvent.ACTION_DOWN, place(settings, GeranosButton.RT))
        assertEquals(-1, sent.last().rightTrigger)
        controls.hide(false, animated = true)
        assertEquals("at once", released, sent.last())
        assertTrue("their room too", told.last().isEmpty() && !controls.isShown)
        assertEquals("still to be seen", View.VISIBLE, view.visibility)
        sent.clear()
        touch(MotionEvent.ACTION_DOWN, place(settings, GeranosButton.RT))
        assertTrue(sent.none { it.rightTrigger != 0 })
        assertEquals("nor a menu swipe of theirs", null, controls.beginsMenuSwipe(480f, 490f, 24f))
        pass(600)
        assertEquals(View.GONE, view.visibility)
        controls.show(animated = true)
        assertFalse("from nothing", painted(place(settings, GeranosButton.A)))
        touch(MotionEvent.ACTION_DOWN, place(settings, GeranosButton.RT))
        assertEquals("they play from the first frame", -1, sent.last().rightTrigger)
        pass(600)
        assertTrue(painted(place(settings, GeranosButton.A)))
        assertEquals(8, told.last().size)
    }

    @Test
    fun aTemporaryHideKeepsTheUsersChoice() {
        val controls = controls(GeranosSettings())
        controls.hide(true)
        assertTrue(controls.isShown)
        controls.hide(false)
        assertFalse(controls.isShown)
        controls.show()
        assertEquals(View.VISIBLE, frame.getChildAt(0).visibility)
        assertEquals(1, frame.childCount)
    }

    @Test
    fun theDrawersButtonsAreDrawnOnlyWhenTheyShow() {
        val clean = GeranosSettings()
        val controls = controls(clean)
        val pinned = clean.copy(pins = setOf(GeranosPin.LB))
        assertTrue(painted(place(clean, GeranosButton.A)))
        assertFalse(painted(place(pinned, GeranosButton.LB)))
        controls.update(pinned, false, 60)
        assertTrue("at once", painted(place(pinned, GeranosButton.LB)))
        for (kind in GeranosKind.entries) for (playStation in listOf(false, true)) {
            controls.remove()
            val settings = GeranosSettings(kind = kind)
            val other = controls(settings, playStation)
            for (button in listOf(GeranosButton.A, GeranosButton.RT)) assertTrue("$kind $button", painted(place(settings.copy(touchpad = playStation), button)))
            other.update(settings, false, 0)
            assertFalse("$kind at no opacity", painted(place(settings.copy(touchpad = playStation), GeranosButton.A)))
            other.remove()
        }
    }

    @Test
    fun whereTheControlsStandIsToldOnlyWhenItChanges() {
        val told = mutableListOf<List<RectF>>()
        val clean = GeranosSettings()
        val controls = controls(clean)
        controls.watch { told += it }
        val closed = told.single()
        assertEquals("A B X Y LT RT, the drawer's button and the stick", 8, closed.size)
        val (x, y) = place(clean, GeranosButton.A)
        assertTrue(closed.any { it.contains(x, y) && abs(it.width() - 13f * pxPerMm) < .1f })
        swipe(560f to 120f, 100f)
        touch(MotionEvent.ACTION_UP, 660f to 120f)
        touch(MotionEvent.ACTION_DOWN, place(clean, GeranosButton.A))
        pass(200)
        touch(MotionEvent.ACTION_UP, place(clean, GeranosButton.A))
        pass(200)
        assertEquals("nothing for a touch", 1, told.size)
        touch(MotionEvent.ACTION_DOWN, place(clean, GeranosButton.MORE))
        touch(MotionEvent.ACTION_UP, place(clean, GeranosButton.MORE))
        assertEquals("the open drawer", 8 + 11, told.last().size)
        pass(5000)
        assertEquals(closed, told.last())
        assertEquals(3, told.size)
        controls.update(clean.copy(kind = GeranosKind.GAMEPAD), false, 60)
        assertEquals("both sticks", 17 + 2, told.last().size)
        controls.hide(true)
        assertTrue(told.last().isEmpty())
        controls.show()
        assertEquals(19, told.last().size)
        controls.remove()
        assertTrue(told.last().isEmpty())
    }

    private fun painted(at: Pair<Float, Float>): Boolean {
        val bitmap = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
        frame.draw(Canvas(bitmap))
        val r = 12
        return (-r..r).any { dx -> (-r..r).any { dy -> bitmap.getPixel((at.first + dx).toInt().coerceIn(0, 959), (at.second + dy).toInt().coerceIn(0, 539)) ushr 24 > 0 } }
    }

    @Test
    fun everyButtonHasItsOwnFlag() {
        val own = GeranosButton.entries - setOf(GeranosButton.LT, GeranosButton.RT, GeranosButton.MORE)
        for (playStation in listOf(false, true)) assertEquals(own.size, own.map { GeranosControls.flag(it, playStation) }.filter { it != 0 }.toSet().size)
        assertEquals(ControllerPacket.BACK_FLAG, GeranosControls.flag(GeranosButton.BACK, false))
        assertEquals(ControllerPacket.MISC_FLAG, GeranosControls.flag(GeranosButton.BACK, true))
    }

    @Test
    fun theUpperRowMakesRoomAtOnceAndNothingHeldIsLetGo() {
        val settings = GeranosSettings(kind = GeranosKind.GAMEPAD, toggles = false)
        val controls = controls(settings)
        val told = mutableListOf<List<RectF>>()
        controls.watch { told += it }
        val before = told.last()
        val room = 8f * pxPerMm
        touch(MotionEvent.ACTION_DOWN, place(settings, GeranosButton.LT))
        pass(200)
        assertEquals(-1, sent.last().leftTrigger)
        sent.clear()
        controls.makeRoom(room, room, glide = true)
        assertTrue("the new places at once", told.last().minOf { it.top } >= room - .01f)
        pass(600)
        assertTrue("held across the change", sent.none { it.leftTrigger == 0 })
        touch(MotionEvent.ACTION_UP, place(settings, GeranosButton.LT))
        pass(200)
        assertEquals(released, sent.last())
        controls.makeRoom(0f, 0f, glide = false)
        assertEquals("back where they were", before, told.last())
    }

    @Test
    fun theConsoleGetsTheTouchpadsFingerAroundItsClickAndNoneStaysBehind() {
        val settings = GeranosSettings(kind = GeranosKind.ACTION)
        val controls = controls(settings, playStation = true)
        val at = place(settings.copy(touchpad = true), GeranosButton.TOUCHPAD)
        val (down, up, move) = listOf(MoonBridge.LI_TOUCH_EVENT_DOWN.toInt(), MoonBridge.LI_TOUCH_EVENT_UP.toInt(), MoonBridge.LI_TOUCH_EVENT_MOVE.toInt())
        touch(MotionEvent.ACTION_DOWN, at)
        assertEquals(listOf(down to 50), contacts)
        touch(MotionEvent.ACTION_UP, at)
        assertEquals("the click has its finger", ControllerPacket.TOUCHPAD_FLAG, sent.last().buttons)
        assertEquals(1, contacts.size)
        pass(200)
        assertEquals(released, sent.last())
        assertEquals(listOf(down, up), contacts.map { it.first })
        // The window goes in the middle of a swipe
        contacts.clear(); sent.clear()
        swipe(at, 3 * pxPerMm)
        assertEquals(listOf(down) + List(10) { move }, contacts.map { it.first })
        frame.getChildAt(0).onWindowFocusChanged(false)
        assertEquals(up, contacts.last().first)
        assertTrue("a swipe is no click", sent.none { it.buttons != 0 })
        controls.remove()
    }

    @Test
    fun aTickNeverEndsTheGamesRumble() {
        val settings = GeranosSettings(kind = GeranosKind.GAMEPAD)
        val controls = controls(settings)
        val ticks = { shadowOf(frame.getChildAt(0)).lastHapticFeedbackPerformed() }
        val before = ticks()
        gameRumbles = true
        touch(MotionEvent.ACTION_DOWN, place(settings, GeranosButton.A)); touch(MotionEvent.ACTION_UP, place(settings, GeranosButton.A)); pass(200)
        assertEquals(before, ticks())
        gameRumbles = false
        touch(MotionEvent.ACTION_DOWN, place(settings, GeranosButton.A)); touch(MotionEvent.ACTION_UP, place(settings, GeranosButton.A)); pass(200)
        assertEquals(android.view.HapticFeedbackConstants.VIRTUAL_KEY, ticks())
        controls.remove()
    }

    /** A console takes no mouse: a camera set to it, as its stream menu once offered, turns with the stick all the same. */
    @Test
    fun onAConsoleTheCameraIsAlwaysTheStick() {
        for (side in PlatformSide.entries) {
            sent.clear(); moves.clear()
            val controls = GeranosControls(pad, frame, context, GeranosSettings(camera = GeranosCamera.MOUSE), true, side, 60, { dx, dy -> moves += dx.toInt() to dy.toInt() })
            controls.show()
            layOut()
            swipe(600f to 200f, 120f)
            assertEquals("$side", side == PlatformSide.PC, moves.isNotEmpty())
            assertEquals("$side", side != PlatformSide.PC, sent.any { it.rightX != 0 })
            controls.remove()
        }
    }

    /** The settle time after a gamepad left: a finger is on the picture when the controls grow in over it. */
    @Test
    fun aFingerThatWasOnThePictureFirstLiftsThere() {
        val picture = mutableListOf<Int>()
        frame.addView(View(context).apply { setOnTouchListener { _, event -> picture += event.actionMasked; true } }, FrameLayout.LayoutParams(-1, -1))
        val controls = GeranosControls(pad, frame, context, GeranosSettings(), true, PlatformSide.PC, 60, null)
        controls.attach()
        layOut()
        val at = place(GeranosSettings(), GeranosButton.A)
        fun dispatch(action: Int) {
            if (action == MotionEvent.ACTION_DOWN) downAt = SystemClock.uptimeMillis()
            MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action, at.first, at.second, 0).let { frame.dispatchTouchEvent(it); it.recycle() }
        }
        dispatch(MotionEvent.ACTION_DOWN)
        controls.show()
        layOut()
        pass(40)
        dispatch(MotionEvent.ACTION_MOVE)
        dispatch(MotionEvent.ACTION_UP)
        assertEquals("the PC hears the whole touch", listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP), picture)
        pass(300)
        assertTrue("and the controls nothing of it", sent.all { it == released })
        dispatch(MotionEvent.ACTION_DOWN)
        pass(200)
        assertEquals("the next one is theirs", ControllerPacket.A_FLAG, sent.last().buttons)
        assertEquals(3, picture.size)
    }
}
