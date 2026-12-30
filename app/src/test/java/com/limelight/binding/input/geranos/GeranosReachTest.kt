package com.limelight.binding.input.geranos

import com.limelight.binding.input.geranos.GeranosButton.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Every control the thumbs need is measured from the hand, on every screen: the size that grows with it, and L3 and R3 beside the fan. */
class GeranosReachTest {
    /** Real windows, mm. */
    private val shapes = mapOf(
        "13 inch iPad" to (265f to 199f), "13 inch iPad, upright" to (199f to 265f), "13 inch iPad, half" to (131f to 199f), "11 inch iPad" to (232f to 160f),
        "10 inch tablet" to (237f to 148f), "8.8 inch tablet" to (189f to 118f), "20:9 phone" to (154f to 69f), "small 20:9 phone" to (141f to 64f),
        "Thor's lower screen" to (75f to 65f), "1:1 cover" to (62f to 60f), "4:3 handheld" to (115f to 86f), "16:9 handheld" to (155f to 87f), "5 inch phone" to (110f to 62f),
    )
    private val sizes = listOf(.6f, .8f, 1f, 1.3f, 2.2f)

    private fun cases() = sequence {
        for ((name, shape) in shapes) for (kind in GeranosKind.entries) for (main in listOf(A, X, RT)) for (size in sizes) for (touchpad in listOf(false, true)) {
            val settings = GeranosSettings(kind = kind, main = main, size = size, touchpad = touchpad)
            yield("$name $kind $main $size $touchpad" to GeranosLayout(shape.first, shape.second, settings))
        }
    }

    private fun GeranosLayout.of(button: GeranosButton) = controls.first { it.button == button }
    private fun gap(a: GeranosControl, b: GeranosControl) = hypot(a.x - b.x, a.y - b.y) - a.radius - b.radius

    /** The topmost button of the fan's outer half circle. */
    private fun GeranosLayout.top() = controls.filter { abs(hypot(width - it.x, height - it.y) - 47 * scale) < .01f && it.radius < 4.7f * scale }.minBy { it.y }

    @Test fun phonesAndHandheldsKeepTheirSizeAndTheLargeTabletGetsWhatSuitedIt() {
        for (name in listOf("20:9 phone", "small 20:9 phone", "4:3 handheld", "16:9 handheld", "5 inch phone")) shapes.getValue(name).let { (w, h) ->
            assertEquals(name, 1f, GeranosLayout(w, h, GeranosSettings()).scale, 0f)
        }
        val (w, h) = shapes.getValue("13 inch iPad")
        assertEquals(1.6f, GeranosLayout(w, h, GeranosSettings()).scale, .01f)
        assertEquals("the slider around it", 1.6f * .8f, GeranosLayout(w, h, GeranosSettings(size = .8f)).scale, .01f)
        assertEquals("no larger on a larger one", 1.6f, GeranosLayout(400f, 300f, GeranosSettings()).scale, .01f)
    }

    @Test fun theSizeGrowsWithTheShortSideWithoutAJump() {
        for (kind in GeranosKind.entries) {
            var last = GeranosLayout(500f, 70f, GeranosSettings(kind = kind)).scale
            for (tenth in 701..2600) {
                val now = GeranosLayout(500f, tenth / 10f, GeranosSettings(kind = kind)).scale
                assertTrue("$kind $tenth", now >= last && now - last < .002f)
                last = now
            }
            assertEquals("$kind", GeranosLayout(500f, 160f, GeranosSettings(kind = kind)).scale, GeranosLayout(160f, 500f, GeranosSettings(kind = kind, size = .5f)).scale * 2, .001f)
        }
    }

    /** Where every control stood before L3 and R3 moved: right and up from the lower right corner, or left and up, or down from the top; in sizes. */
    private fun before(layout: GeranosLayout): Map<GeranosButton, Pair<Float, Float>> {
        val k = layout.scale
        val out = HashMap<GeranosButton, Pair<Float, Float>>()
        fun right(button: GeranosButton, right: Float, up: Float) { out[button] = layout.width - right * k to layout.height - up * k }
        fun fan(button: GeranosButton, distance: Float, degrees: Float) =
            right(button, distance * cos(Math.toRadians(degrees.toDouble())).toFloat(), distance * sin(Math.toRadians(degrees.toDouble())).toFloat())
        fun upper(button: GeranosButton, x: Float, down: Float) { out[button] = x to down * k }
        val middle = layout.width / 2
        upper(BACK, middle - 11 * k, 7f); upper(GUIDE, middle, 7f); upper(START, middle + 11 * k, 7f)
        if (layout.settings.touchpad) upper(TOUCHPAD, middle - 22 * k, 7f)
        if (layout.settings.kind == GeranosKind.GAMEPAD) {
            right(A, 21f, 17.6f); right(B, 11.6f, 27f); right(X, 30.4f, 27f); right(Y, 21f, 36.4f)
            upper(RB, layout.width - 12 * k, 20f); upper(RT, layout.width - 12 * k, 8f); upper(LB, 12 * k, 20f); upper(LT, 12 * k, 8f)
            for ((button, x, up) in listOf(Triple(UP, 47f, 20f), Triple(DOWN, 47f, 6f), Triple(LEFT, 40f, 13f), Triple(RIGHT, 54f, 13f))) out[button] = x * k to layout.height - up * k
            out[L3] = middle - 6 * k to layout.height - 6 * k
            out[R3] = middle + 6 * k to layout.height - 6 * k
            return out
        }
        val clean = layout.settings.kind == GeranosKind.CLEAN
        val (inner, outer) = when (layout.settings.main) {
            A -> if (clean) listOf(X, Y, B, RT) to listOf(LB, RB, LT) else listOf(X, Y, B, RB) to listOf(RT, LT, LB)
            X -> if (clean) listOf(Y, B, A, RT) to listOf(LB, RB, LT) else listOf(Y, B, A, RB) to listOf(RT, LT, LB)
            else -> listOf(X, Y, B, A) to if (clean) listOf(LB, RB, LT) else listOf(LT, RB, LB)
        }
        fan(layout.settings.main, 21f, 45f)
        inner.forEachIndexed { i, button -> fan(button, 34f, 12f + 22f * i) }
        outer.forEachIndexed { i, button -> fan(button, 47f, 28f + 17f * i) }
        right(UP, 64f, 22.6f); right(DOWN, 64f, 7.4f); right(LEFT, 71.6f, 15f); right(RIGHT, 56.4f, 15f)
        return out
    }

    @Test fun everyOtherControlStandsWhereItStood() {
        for ((case, layout) in cases()) {
            val before = before(layout)
            val moved = if (layout.settings.kind == GeranosKind.GAMEPAD) emptySet() else setOf(L3, R3, MORE)
            assertEquals(case, layout.controls.map { it.button }.toSet() - moved, before.keys)
            for ((button, place) in before) layout.of(button).let {
                assertEquals("$case $button", place.first, it.x, .01f)
                assertEquals("$case $button", place.second, it.y, .01f)
            }
            if (layout.settings.kind == GeranosKind.GAMEPAD) continue
            assertEquals(case, 17 * layout.scale + 3, layout.stickX, .01f)
            assertEquals(case, layout.height - 17 * layout.scale - 3, layout.stickY, .01f)
        }
    }

    @Test fun l3AndR3StandAboveTheFansTopButtonWithItsAir() {
        for ((case, layout) in cases()) {
            if (layout.settings.kind == GeranosKind.GAMEPAD || layout.height < 68 * layout.scale) continue
            val (l3, r3, top) = Triple(layout.of(L3), layout.of(R3), layout.top())
            assertEquals(case, l3.y, r3.y, 0f)
            val clean = layout.settings.kind == GeranosKind.CLEAN
            assertEquals("$case as far apart as ever, the drawer's button between them", (if (clean) 22 else 11) * layout.scale, l3.x - r3.x, .01f)
            if (clean) {
                val more = layout.of(MORE)
                assertEquals(case, top.x, more.x, .01f)
                assertEquals(case, l3.y, more.y, 0f)
                assertEquals("$case the fan's air", 3.4f * layout.scale, gap(more, top), .01f)
                assertTrue("$case shows closed", !more.extra && l3.extra && r3.extra && more.look)
                continue
            }
            assertEquals("$case over it", top.x, (l3.x + r3.x) / 2, .01f)
            assertTrue(case, l3.y < top.y)
            for (button in listOf(l3, r3)) {
                assertEquals("$case the fan's air", 3.4f * layout.scale, gap(button, top), .01f)
                assertTrue("$case in the thumb's reach", hypot(layout.width - button.x, layout.height - button.y) < 59 * layout.scale)
                assertTrue("$case a swipe over it turns the camera", button.look)
            }
        }
    }

    @Test fun nothingComesNearerThanInTheFanOrLeavesTheScreen() {
        for ((case, layout) in cases()) for (c in layout.controls.filter { it.button == L3 || it.button == R3 || it.button == MORE }) {
            val button = c.button
            assertTrue(case, c.x - c.radius >= 0f && c.x + c.radius <= layout.width && c.y - c.radius >= 0f && c.y + c.radius <= layout.height)
            // At the top edge they stand as they always did
            if (c.y != layout.of(START).y) for (o in layout.controls) if (o !== c) assertTrue("$case $button ${o.button} ${gap(c, o)}", gap(c, o) >= minOf(1.3f, 3.4f * layout.scale) - .01f)
        }
    }

    /** What shows, without the drawer or with it [open]. */
    private fun GeranosLayout.shown(open: Boolean = false): (GeranosControl) -> Boolean =
        GeranosTouch(this).also { touch -> if (open) of(MORE).let { touch.down(1, it.x, it.y, 0); touch.up(1, 50) } }::shown

    /** Every shape with every layout, 80 to 130 %, the pins, the statistics on and off and the drawer: the name, the layout and what shows. */
    private fun played() = sequence {
        for ((name, shape) in shapes) for (kind in GeranosKind.entries) for (main in listOf(A, X, RT)) for (percent in 80..130 step 10)
            for (pins in if (kind == GeranosKind.CLEAN) listOf(emptySet(), setOf(GeranosPin.LB, GeranosPin.RB), setOf(GeranosPin.DPAD), setOf(GeranosPin.LB, GeranosPin.RB, GeranosPin.DPAD)) else listOf(emptySet()))
                for (top in listOf(0f, 7f, shape.second * .15f)) {
                    val layout = GeranosLayout(shape.first, shape.second, GeranosSettings(kind = kind, main = main, size = percent / 100f, pins = pins), top, top * .85f)
                    for (open in if (kind == GeranosKind.CLEAN) listOf(false, true) else listOf(false))
                        yield(Triple("$name $kind $main $percent % pins=$pins statistics=$top drawer=$open", layout, layout.shown(open)))
                }
    }

    /** The system's strip while its bars are hidden: at least 24 dp, 32 where Android tells its gesture area. */
    private val edges = listOf(3.8f, 5.1f)

    @Test fun everyScreenAndLayoutHasAPlaceWhereTheMenusSwipeBegins() {
        for ((case, layout, shown) in played()) for (dead in edges) {
            // The middle of a fingertip needs a spot, not a point: 4 mm square, 3 where the system keeps more, all of it the menu's
            val side = if (dead > 5f) 3 else 4
            fun spot(x: Float, y: Float) = (0..side).all { i -> (0..side).all { j -> layout.beginsMenuSwipe(x + i, y - j, dead, shown) } }
            val lowest = layout.height - dead - .1f
            val found = generateSequence(layout.stickX) { it + .25f }.takeWhile { it < layout.width }.any { x -> (0..12).any { spot(x, lowest - it) } }
            assertTrue("$case $dead", found)
        }
    }

    @Test fun aTouchOnAVisibleButtonOrAStickNeverBeginsTheMenusSwipe() {
        for ((case, layout, shown) in played()) for (dead in edges) {
            for (control in layout.controls) if (shown(control)) for (degrees in 0 until 360 step 30) for (share in listOf(0f, .5f, 1f)) {
                val a = Math.toRadians(degrees.toDouble())
                val (x, y) = control.x + control.radius * share * cos(a).toFloat() to control.y + control.radius * share * sin(a).toFloat()
                assertTrue("$case ${control.button}", !layout.beginsMenuSwipe(x, y, dead, shown))
            }
            for (step in 0..60) {
                val y = layout.height - step * .5f
                val stick = GeranosLayout.STICK * layout.scale
                for (x in listOf(0f, layout.stickX, layout.stickX + stick)) assertTrue("$case the stick", !layout.beginsMenuSwipe(x, y, dead, shown))
                if (!layout.look) for (x in listOf(-stick, 0f, stick)) assertTrue("$case the right stick", !layout.beginsMenuSwipe(layout.rightX + x, y, dead, shown))
            }
        }
    }

    @Test fun theMenusSwipeStaysInItsLowStrip() {
        val dead = 3.8f
        for ((case, layout, shown) in played()) for (x in generateSequence(.5f) { it + 1f }.takeWhile { it < layout.width }) {
            assertTrue("$case the system's edge", !layout.beginsMenuSwipe(x, layout.height - dead, dead, shown))
            // Like a gamepad it may lie above L3 and R3: there is no camera a finger could want
            if (layout.look) assertTrue("$case above the strip", !layout.beginsMenuSwipe(x, layout.height - 12.1f, dead, shown))
        }
    }

    @Test fun aLargeSystemEdgeStillLeavesSixMillimetresOfStrip() {
        val layout = GeranosLayout(265f, 199f, GeranosSettings())
        assertTrue(layout.beginsMenuSwipe(130f, 199f - 15.9f, 10f, layout.shown()) && !layout.beginsMenuSwipe(130f, 199f - 16.1f, 10f, layout.shown()))
    }

    @Test fun withoutRoomAboveTheyGoBesideItAndOnlyThenToTheTopEdge() {
        val beside = GeranosLayout(140f, 61f, GeranosSettings(kind = GeranosKind.ACTION))
        val top = beside.top()
        val (l3, r3) = beside.of(L3) to beside.of(R3)
        assertTrue("on the free side", l3.x < top.x && r3.x < l3.x && l3.y < top.y && l3.y > 10f)
        assertEquals("the fan's air", 3.4f, gap(l3, top), .01f)
        assertEquals(3.4f, beside.controls.filter { it !== l3 && it !== top }.minOf { gap(it, l3) }, .11f)
        // With the drawer's button the row of three goes back to the top as a whole
        for ((width, height) in listOf(140f to 61f, 106f to 57f)) GeranosLayout(width, height, GeranosSettings()).let { edge ->
            for ((button, right) in listOf(MORE to 9f, L3 to 20f, R3 to 31f)) {
                assertEquals(7f, edge.of(button).y, 0f)
                assertEquals(width - right, edge.of(button).x, .01f)
            }
        }
    }

    @Test fun aSwipeFromTheDrawersButtonTurnsTheCameraAndATapOpensTheDrawer() {
        val touch = GeranosTouch(GeranosLayout(155f, 87f, GeranosSettings()))
        val more = touch.layout.of(MORE)
        touch.down(1, more.x, more.y, 0)
        for (step in 1..10) { touch.move(1, more.x - step, more.y, step * 8L); touch.tick(.008f, step * 8L) }
        assertTrue("a swipe never presses", !touch.open && touch.rightX < 0f)
        touch.up(1, 90)
        touch.down(1, more.x, more.y, 1_000); touch.up(1, 1_050)
        assertTrue(touch.open)
        val still = touch.layout.of(MORE)
        assertTrue("it stays under the thumb", still.x == more.x && still.y == more.y)
        touch.down(1, more.x, more.y, 1_100); touch.up(1, 1_150)
        assertTrue(!touch.open)
    }

    @Test fun theGroupOfTheRightHandStaysAsItIsWhateverTheStatisticsTake() {
        for ((case, layout) in cases()) {
            if (layout.settings.kind == GeranosKind.GAMEPAD || layout.of(L3).y == layout.of(START).y) continue
            val upper = setOf(BACK, GUIDE, START, TOUCHPAD)
            for (share in listOf(.07f, .1f, .14f)) {
                val lowered = GeranosLayout(layout.width, layout.height, layout.settings, layout.height * share + 2f, layout.height * share)
                for (button in layout.controls.map { it.button } - upper) {
                    val (was, now) = layout.of(button) to lowered.of(button)
                    assertEquals("$case $share $button", (layout.width - was.x) / layout.scale, (lowered.width - now.x) / lowered.scale, .01f)
                    assertEquals("$case $share $button", (layout.height - was.y) / layout.scale, (lowered.height - now.y) / lowered.scale, .01f)
                }
            }
        }
    }
}
