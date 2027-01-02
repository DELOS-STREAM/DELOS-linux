package com.limelight.binding.input.geranos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.limelight.binding.input.ControllerHandler
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.panelMmPerDp
import java.time.Duration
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
import org.robolectric.shadows.ShadowSystemClock

/** DELOS Geranos draws every change of its picture and nothing else, while the PC gets every state at the touch or the frame it always did. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class], qualifiers = "w960dp-h540dp-land-mdpi")
class GeranosRedrawTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val pxPerMm = context.resources.displayMetrics.density / (panelMmPerDp(context) ?: (25.4f / 160f))
    private val frame = FrameLayout(context)
    private val sent = mutableListOf<List<Int>>()
    private val pad = Mockito.mock(ControllerHandler::class.java) { call ->
        if (call.method.name == "reportOscState") sent += call.arguments.map { (it as Number).toInt() }
        if (call.method.name == "isGameRumbling") false else null
    }
    private val view: View get() = frame.getChildAt(0)
    private val fingers = sortedMapOf<Int, Pair<Float, Float>>()

    // The frames are the test's own
    @Before
    fun setUp() = ShadowChoreographer.setPaused(true)

    private fun controls(settings: GeranosSettings) = GeranosControls(pad, frame, context, settings, false, PlatformSide.PC, 60, null).also {
        fingers.clear()
        it.show()
        frame.measure(View.MeasureSpec.makeMeasureSpec(960, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(540, View.MeasureSpec.EXACTLY))
        frame.layout(0, 0, 960, 540)
        sent.clear()
    }

    private fun layout(settings: GeranosSettings) = GeranosLayout(960 / pxPerMm, 540 / pxPerMm, settings)
    private fun GeranosLayout.at(button: GeranosButton) = controls.first { it.button == button }.let { it.x * pxPerMm to it.y * pxPerMm }

    /** Whether [act] has the controls drawn again. */
    private fun draws(act: () -> Unit): Boolean {
        shadowOf(view).clearWasInvalidated()
        act()
        return shadowOf(view).wasInvalidated()
    }

    private fun frame() {
        ShadowSystemClock.advanceBy(Duration.ofMillis(FRAME))
        (view as Choreographer.FrameCallback).doFrame(SystemClock.uptimeMillis() * 1_000_000)
    }

    private fun frames(count: Int) = (1..count).count { draws(::frame) }

    /** Finger [id] goes down, moves or lifts ([action] without its index) at [at]. */
    private fun touch(id: Int, action: Int, at: Pair<Float, Float>) {
        fingers[id] = at
        val ids = fingers.keys.toList()
        val first = ids.size == 1
        val masked = when {
            action == MotionEvent.ACTION_DOWN && !first -> MotionEvent.ACTION_POINTER_DOWN
            action == MotionEvent.ACTION_UP && !first -> MotionEvent.ACTION_POINTER_UP
            else -> action
        }
        val index = if (masked == action) 0 else ids.indexOf(id) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, masked or index, ids.size,
            Array(ids.size) { i -> MotionEvent.PointerProperties().apply { this.id = ids[i] } },
            Array(ids.size) { i -> MotionEvent.PointerCoords().apply { x = fingers.getValue(ids[i]).first; y = fingers.getValue(ids[i]).second } },
            0, 0, 1f, 1f, 0, 0, 0, 0)
        view.onTouchEvent(event)
        event.recycle()
        if (action == MotionEvent.ACTION_UP) fingers -= id
    }

    @Test
    fun aFingerThatRestsOnAButtonIsDrawnOnce() {
        for ((kind, button) in listOf(GeranosKind.GAMEPAD to GeranosButton.Y, GeranosKind.ACTION to GeranosButton.Y, GeranosKind.CLEAN to GeranosButton.RT)) {
            val settings = GeranosSettings(kind = kind, toggles = false)
            val controls = controls(settings)
            val at = layout(settings).at(button)
            var drawn = if (draws { touch(1, MotionEvent.ACTION_DOWN, at) }) 1 else 0
            for (i in 1..240) {
                // A thumb never lies quite still
                if (i % 4 == 0 && draws { touch(1, MotionEvent.ACTION_MOVE, at.first + i % 3 * .05f * pxPerMm to at.second) }) drawn++
                drawn += frames(1)
            }
            assertEquals("$kind: the press alone", 1, drawn)
            assertEquals("$kind", 1, sent.size)
            assertTrue("$kind: its release", draws { touch(1, MotionEvent.ACTION_UP, at); frame() })
            controls.remove()
        }
    }

    @Test
    fun aStickIsDrawnForEachMoveAndNotWhileItRests() {
        for (kind in listOf(GeranosKind.CLEAN, GeranosKind.GAMEPAD)) {
            val settings = GeranosSettings(kind = kind)
            val controls = controls(settings)
            val layout = layout(settings)
            val sticks = listOfNotNull(layout.stickX to layout.stickY, (layout.rightX to layout.rightY).takeIf { !layout.look }).map { it.first * pxPerMm to it.second * pxPerMm }
            sticks.forEachIndexed { id, home ->
                assertTrue("$kind", draws { touch(id, MotionEvent.ACTION_DOWN, home) })
                assertEquals("$kind", 0, frames(60))
                for (mm in 2..6) assertTrue("$kind $mm", draws { touch(id, MotionEvent.ACTION_MOVE, home.first + mm * pxPerMm to home.second) })
                assertEquals("$kind: held to the side", 0, frames(60))
            }
            assertTrue("$kind", draws { touch(0, MotionEvent.ACTION_UP, sticks[0]) })
            controls.remove()
        }
    }

    @Test
    fun aTurnOfTheCameraIsSentAndNotDrawn() {
        controls(GeranosSettings(kind = GeranosKind.ACTION))
        var drawn = if (draws { touch(1, MotionEvent.ACTION_DOWN, 560f to 120f) }) 1 else 0
        for (i in 1..60) {
            if (draws { touch(1, MotionEvent.ACTION_MOVE, 560f + i * i * .025f to 120f) }) drawn++
            drawn += frames(1)
        }
        assertEquals(0, drawn)
        assertTrue("${sent.size}", sent.size > 20)
    }

    @Test
    fun theyAreDrawnAtEveryFrameOfTheirWayAndThenNoMore() {
        val controls = controls(GeranosSettings(kind = GeranosKind.GAMEPAD))
        val ways = mapOf<String, () -> Unit>(
            "room for the statistics" to { controls.makeRoom(8 * pxPerMm, 8 * pxPerMm, glide = true) },
            "out" to { controls.hide(temporary = false, animated = true) },
            "in" to { controls.show(animated = true) },
        )
        for ((name, act) in ways) {
            act()
            val drawn = List(120) { draws(::frame) }
            val way = drawn.indexOf(false)
            assertTrue("$name $way", way > 5)
            assertFalse(name, drawn.drop(way).any { it })
        }
        assertTrue("another opacity", draws { controls.update(GeranosSettings(kind = GeranosKind.GAMEPAD), false, 40) })
    }

    /** No frame follows that would take it off the picture. */
    @Test
    fun aLatchedButtonThatIsLetGoWithTheWindowIsDrawn() {
        val settings = GeranosSettings(kind = GeranosKind.ACTION)
        val button = layout(settings).controls.first { it.toggle }.button
        controls(settings)
        val at = layout(settings).at(button)
        touch(1, MotionEvent.ACTION_DOWN, at)
        frames(4)
        touch(1, MotionEvent.ACTION_UP, at)
        frames(30)
        assertTrue("latched", sent.last() != List(7) { 0 })
        assertTrue(draws { view.onWindowFocusChanged(false) })
        assertEquals(List(7) { 0 }, sent.last())
    }

    private fun picture(): Bitmap = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }

    private fun state(touch: GeranosTouch): List<Int> {
        fun axis(value: Float) = (value.coerceIn(-1f, 1f) * 0x7FFE).toInt()
        fun trigger(button: GeranosButton) = if (touch.isDown(button)) -1 else 0
        return listOf(GeranosButton.entries.filter(touch::isDown).fold(0) { all, button -> all or GeranosControls.flag(button, false) },
            axis(touch.left.x), axis(-touch.left.y), axis(touch.rightX), axis(-touch.rightY), trigger(GeranosButton.LT), trigger(GeranosButton.RT))
    }

    /** Fingers on everything at once, as [GeranosTouch] has them without any drawing: the same states, each at its own touch or frame. */
    @Test
    fun thePcGetsEveryStateAtItsTouchOrFrameAndThePlayerSeesEveryChange() {
        for (kind in GeranosKind.entries) {
            val settings = GeranosSettings(kind = kind)
            val controls = controls(settings)
            val layout = layout(settings)
            val alone = GeranosTouch(layout)
            val expected = mutableListOf<List<Int>>()
            var held = List(7) { 0 }
            var seen = picture()
            fun step(name: String, act: () -> Unit, same: () -> Unit) {
                val drawn = draws(act)
                same()
                state(alone).let { if (it != held) { held = it; expected += it } }
                assertEquals("$kind $name", expected, sent)
                val now = picture()
                assertTrue("$kind $name: a change nobody draws", drawn || now.sameAs(seen))
                seen = now
            }
            fun finger(id: Int, action: Int, at: Pair<Float, Float>) = step("finger $id $action", { touch(id, action, at) }) {
                val now = SystemClock.uptimeMillis()
                when (action) {
                    MotionEvent.ACTION_DOWN -> alone.down(id, at.first / pxPerMm, at.second / pxPerMm, now)
                    MotionEvent.ACTION_MOVE -> for ((each, place) in fingers) alone.move(each, place.first / pxPerMm, place.second / pxPerMm, now)
                    else -> alone.up(id, now)
                }
            }
            fun pass(count: Int) = repeat(count) { step("frame", ::frame) { alone.tick(FRAME / 1000f, SystemClock.uptimeMillis()) } }

            // The thumb stays on the stick, so the frames never stop
            val stick = layout.stickX * pxPerMm to layout.stickY * pxPerMm
            finger(0, MotionEvent.ACTION_DOWN, stick)
            for (i in 1..12) { finger(0, MotionEvent.ACTION_MOVE, stick.first + i * pxPerMm to stick.second - i * .5f * pxPerMm); pass(1) }
            pass(5)
            val buttons = listOfNotNull(GeranosButton.MORE.takeIf { kind == GeranosKind.CLEAN }, GeranosButton.LT, GeranosButton.RB, GeranosButton.Y, GeranosButton.B)
            for (button in buttons) {
                finger(1, MotionEvent.ACTION_DOWN, layout.at(button)); pass(3)
                finger(1, MotionEvent.ACTION_UP, layout.at(button)); pass(12)
            }
            finger(2, MotionEvent.ACTION_DOWN, 560f to 120f)
            for (i in 1..12) { finger(2, MotionEvent.ACTION_MOVE, 560f + i * 8 to 120f + i * 2); pass(1) }
            finger(2, MotionEvent.ACTION_UP, 656f to 144f)
            pass(40)
            finger(0, MotionEvent.ACTION_UP, stick)
            assertTrue("$kind ${expected.size}", expected.size > 15)
            controls.remove()
        }
    }

    private companion object { const val FRAME = 8L }
}
