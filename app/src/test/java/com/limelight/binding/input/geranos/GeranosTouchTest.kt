package com.limelight.binding.input.geranos

import com.limelight.binding.input.geranos.GeranosButton.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/** The touch core of DELOS Geranos, in a game that turns 200 degrees a second at full stick with a dead zone of .25. */
class GeranosTouchTest {
    private val action = GeranosSettings(kind = GeranosKind.ACTION)
    private fun touch(settings: GeranosSettings = action) = GeranosTouch(GeranosLayout(140f, 65f, settings))
    private fun GeranosTouch.at(button: GeranosButton) = layout.controls.first { it.button == button }
    private fun GeranosTouch.down(button: GeranosButton, now: Long, id: Int = 1) = at(button).let { down(id, it.x, it.y, now) }
    private fun GeranosTouch.tap(button: GeranosButton, now: Long, ms: Long = 60) { down(button, now); up(1, now + ms) }
    private fun GeranosTouch.held() = GeranosButton.entries.filter { isDown(it) }.toSet()

    private fun degrees(x: Float, y: Float, seconds: Float): Float {
        val m = hypot(x, y)
        return if (m <= .25f) 0f else x / m * (m - .25f) / .75f * 200 * seconds
    }

    /** The turn of a swipe of [mm] made in [ms] over free space. */
    private fun swipe(mm: Float, ms: Int, settings: GeranosSettings = action, step: Int = 8): Float {
        val touch = touch(settings)
        val moves = maxOf(1, ms / step)
        var now = 0L
        var turned = 0f
        touch.down(1, 85f, 20f, now)
        for (i in 1..moves + 480 / step) {
            now += step
            if (i <= moves) touch.move(1, 85f + (mm + .8f) * i / moves, 20f, now)
            if (i == moves) touch.up(1, now)
            touch.tick(step / 1000f, now)
            turned += degrees(touch.rightX, touch.rightY, step / 1000f)
        }
        return turned
    }

    private class Trace(val seen: Set<GeranosButton>, val turn: Float, val first: Long?, val touch: GeranosTouch)

    /** A finger that lands on [button], goes [mm] to the left in [ms] and lifts. */
    private fun trace(button: GeranosButton, mm: Float, ms: Int, settings: GeranosSettings = action): Trace {
        val touch = touch(settings)
        val at = touch.at(button)
        val seen = mutableSetOf<GeranosButton>()
        var turn = 0f
        var first: Long? = null
        touch.down(1, at.x, at.y, 0)
        for (now in 5L..ms + 300L step 5) {
            if (now <= ms) touch.move(1, at.x - mm * now / ms, at.y, now)
            if (now == ms.toLong()) touch.up(1, now)
            touch.tick(.005f, now)
            turn += touch.rightX
            seen += touch.held()
            if (first == null && touch.isDown(button)) first = now
        }
        return Trace(seen, turn, first, touch)
    }

    @Test fun aSwipeTurnsByItsDistanceNotItsSpeed() {
        val slow = swipe(30f, 900)
        assertEquals(100f, slow, 6f)
        assertEquals(slow, swipe(30f, 500), 8f)
        assertEquals("a 60 Hz screen turns as far", slow, swipe(30f, 900, step = 16), 8f)
        assertEquals(slow / 2, swipe(30f, 900, action.copy(sensitivity = .5f)), 6f)
    }

    @Test fun aFlickStopsSoonAfterTheFingerLifts() = assertTrue(swipe(60f, 60) in 15f..45f)

    @Test fun aReversalForgetsWhatIsOwed() {
        val owed = OwedTurn(action)
        owed.start(0); owed.move(20f, 0f, 0); owed.move(-1f, 0f, 8)
        assertTrue(owed.x < 0)
    }

    @Test fun aSwipeThatStartsOnAButtonOnlyTurnsTheCamera() {
        for (button in listOf(A, X, Y, B, RB, LB, LT, RT, UP, LEFT)) for ((mm, ms) in listOf(25f to 100, 25f to 300, 15f to 500)) {
            val trace = trace(button, mm, ms)
            assertEquals("$button $mm $ms", emptySet<GeranosButton>(), trace.seen)
            assertTrue("$button ${trace.turn}", trace.turn < -1)
        }
    }

    @Test fun aTapPressesAlsoASloppyOneAndTurnsNothing() {
        for (mm in listOf(0f, 1.5f, 3f)) {
            val trace = trace(Y, mm, 70)
            assertEquals(setOf(Y), trace.seen)
            assertEquals(0f, trace.turn, 0f)
        }
    }

    @Test fun aHeldButtonGoesDownAfterTheWaitAndRtAsTheMainOneAtOnce() {
        assertEquals(GeranosTouch.PATIENCE_MS, trace(Y, 0f, 400).first)
        assertEquals(GeranosTouch.PATIENCE_MS, trace(A, 0f, 400).first)
        assertEquals(5L, trace(RT, 0f, 400, action.copy(main = RT)).first)
    }

    @Test fun aHeldButtonStaysDownWhileItsFingerTurnsTheCamera() {
        val touch = touch()
        val b = touch.at(B)
        touch.down(B, 0)
        touch.tick(.008f, 120)
        for (i in 1..19) touch.move(1, b.x - i, b.y, 120L + i * 8)
        touch.tick(.008f, 275)
        assertTrue(touch.isDown(B) && touch.rightX < -.25f)
    }

    @Test fun aThumbSetDownAgainWhileTurningGetsMoreTime() {
        val touch = touch()
        touch.down(1, 85f, 20f, 0); touch.move(1, 95f, 20f, 50); touch.up(1, 60)
        touch.down(Y, 200)
        touch.tick(.008f, 200 + GeranosTouch.PATIENCE_MS)
        assertFalse(touch.isDown(Y))
        touch.tick(.008f, 200 + GeranosTouch.PATIENCE_TURNING_MS)
        assertTrue(touch.isDown(Y))
    }

    @Test fun aPressLastsLongEnoughForEveryGame() {
        val touch = touch()
        touch.tap(Y, 0, ms = 20)
        touch.tick(.008f, 20 + GeranosTouch.MIN_PRESS_MS - 1)
        assertTrue(touch.isDown(Y))
        touch.tick(.008f, 20 + GeranosTouch.MIN_PRESS_MS)
        assertFalse(touch.isDown(Y) || touch.busy)
    }

    @Test fun aTappedTriggerStaysUntilTheNextTapAndASwipeLeavesItAlone() {
        val touch = touch()
        val lt = touch.at(LT)
        touch.tap(LT, 0, ms = 80); touch.tick(.008f, 400)
        assertTrue(touch.isLatched(LT))
        touch.down(LT, 500)
        for (i in 1..19) touch.move(1, lt.x - i, lt.y, 500L + i * 8)
        touch.up(1, 660); touch.tick(.008f, 900)
        assertTrue(touch.isDown(LT))
        touch.tap(LT, 1000, ms = 80); touch.tick(.008f, 1300)
        assertFalse(touch.isDown(LT))
        touch.down(LT, 2000); touch.tick(.008f, 2200); touch.up(1, 2500); touch.tick(.008f, 2700)
        assertFalse("a hold does not stay", touch.isDown(LT))
        val plain = touch(action.copy(toggles = false))
        plain.tap(LT, 0, ms = 80); plain.tick(.008f, 400)
        assertFalse(plain.isDown(LT))
    }

    @Test fun theCleanLayoutShowsSevenControlsAndTheDrawer() {
        for (main in listOf(A, X, RT)) {
            val touch = touch(GeranosSettings(main = main))
            assertEquals(setOf(A, B, X, Y, LT, RT, MORE), touch.layout.controls.filter { touch.shown(it) }.map { it.button }.toSet())
        }
        val touch = touch(GeranosSettings())
        touch.tap(RB, 0); touch.tick(.008f, 61)
        assertEquals("a hidden button is free space", emptySet<GeranosButton>(), touch.held())
        touch.tap(MORE, 100); touch.tick(.008f, 161)
        assertTrue(touch.open && touch.held().isEmpty())
        touch.tap(RB, 200); touch.tick(.008f, 261)
        assertTrue(touch.isDown(RB))
        touch.tick(.008f, 200 + GeranosTouch.DRAWER_MS + 1)
        assertFalse(touch.open)
    }

    @Test fun aPinnedButtonStaysOutAndSoDoesALatchedOne() {
        val touch = touch(GeranosSettings(pins = setOf(GeranosPin.RB, GeranosPin.DPAD)))
        assertTrue(touch.shown(touch.at(RB)) && touch.shown(touch.at(UP)))
        assertFalse(touch.shown(touch.at(LB)))
        touch.tap(MORE, 0); touch.tap(LB, 100, ms = 80); touch.tick(.008f, 9000)
        assertTrue(!touch.open && touch.shown(touch.at(LB)))
    }

    @Test fun theFloatingStickFollowsPastItsSlackAndRestsInItsDeadZone() {
        val stick = GeranosStick(20f, 40f, floating = true)
        stick.start(30f, 40f); stick.move(30.8f, 40f)
        assertEquals(0f, stick.x, 0f)
        stick.move(39f, 40f)
        assertEquals(30f, stick.baseX, 0f)
        assertEquals(1f, stick.x, .001f)
        stick.move(50f, 40f)
        assertEquals(40f, stick.baseX, .001f)
        stick.end()
        assertEquals(0f, stick.x, 0f)
    }

    @Test fun everyFingerKeepsItsOwnJob() {
        val touch = touch()
        touch.down(1, 20f, 45f, 0); touch.move(1, 20f, 35f, 8)
        touch.down(Y, 8, id = 2)
        touch.down(3, 85f, 15f, 8); touch.move(3, 95f, 15f, 16)
        touch.tick(.008f, 20)
        assertTrue(touch.left.y < -.9f && touch.rightX > .25f)
        touch.tick(.008f, 8 + GeranosTouch.PATIENCE_MS)
        assertTrue(touch.isDown(Y))
        touch.reset()
        assertTrue(touch.held().isEmpty() && !touch.busy && touch.left.y == 0f)
    }

    @Test fun aCancelledFingerPressesNothing() {
        val touch = touch()
        touch.down(Y, 0); touch.up(1, 50, canceled = true); touch.tick(.008f, 60)
        assertTrue(touch.held().isEmpty())
    }

    @Test fun theMouseGetsTheWayOfTheFingerAndTheStickNothing() {
        val touch = touch(action.copy(camera = GeranosCamera.MOUSE, sensitivity = 2f, invert = true))
        touch.down(1, 85f, 20f, 0); touch.move(1, 95.8f, 20f, 8); touch.move(1, 95.8f, 25f, 16); touch.tick(.008f, 16)
        assertEquals(20f, touch.mouseX, .01f)
        assertEquals(-10f, touch.mouseY, .01f)
        assertEquals(0f, touch.rightX, 0f)
        touch.takeMouse()
        assertEquals(0f, touch.mouseX, 0f)
    }

    @Test fun onTheGamepadLayoutAFingerSlidesBetweenFaceButtonsAndTheRightStickIsReal() {
        val touch = touch(GeranosSettings(kind = GeranosKind.GAMEPAD))
        touch.down(X, 0); touch.tick(.008f, 1)
        assertTrue("no wait without a camera area", touch.isDown(X))
        touch.at(A).let { touch.move(1, it.x, it.y, 200) }; touch.tick(.008f, 200)
        assertEquals(setOf(A), touch.held())
        touch.down(2, touch.layout.rightX, touch.layout.rightY, 200); touch.move(2, touch.layout.rightX + 8, touch.layout.rightY, 210)
        assertEquals(1f, touch.rightX, .001f)
    }

    @Test fun nothingOverlapsOrLeavesTheScreenOnAnyShape() {
        for ((w, h) in listOf(100f to 50f, 118f to 60f, 132f to 61f, 140f to 65f, 155f to 87f, 197f to 148f)) for (kind in GeranosKind.entries) for (main in listOf(A, X, RT)) for (size in listOf(.8f, 1f, 1.3f)) {
            val case = "$kind $main ${w}x$h $size"
            val controls = GeranosLayout(w, h, GeranosSettings(kind = kind, main = main, size = size, touchpad = true)).controls
            val expected = GeranosButton.entries.toSet() - if (kind == GeranosKind.CLEAN) emptySet() else setOf(MORE)
            assertEquals(case, expected, controls.map { it.button }.toSet())
            assertEquals(case, expected.size, controls.size)
            val layout = GeranosLayout(w, h, GeranosSettings(kind = kind, main = main, size = size))
            for (c in controls) {
                assertTrue("$case ${c.button} over the stick", hypot(c.x - layout.stickX, c.y - layout.stickY) >= c.radius + 10 * layout.scale - .2f)
                if (!layout.look) assertTrue("$case ${c.button} over the right stick", hypot(c.x - layout.rightX, c.y - layout.rightY) >= c.radius + 10 * layout.scale - .2f)
                assertTrue("$case ${c.button}", c.x - c.radius >= 0 && c.x + c.radius <= w && c.y - c.radius >= 0 && c.y + c.radius <= h)
                for (o in controls) if (o !== c) assertTrue("$case ${c.button} ${o.button}", hypot(c.x - o.x, c.y - o.y) >= c.radius + o.radius - .2f)
            }
        }
        assertTrue(abs(GeranosLayout(140f, 65f, action).stickX - 20f) < .01f)
    }

    @Test
    fun aHeldControlKeepsItsFingerWhereverItGoes() {
        val settings = GeranosSettings(kind = GeranosKind.GAMEPAD)
        val touch = GeranosTouch(GeranosLayout(140f, 75f, settings))
        val lt = touch.layout.controls.first { it.button == GeranosButton.LT }
        touch.down(1, lt.x, lt.y, 0)
        touch.down(2, touch.layout.stickX + 5f, touch.layout.stickY, 0)
        val next = GeranosLayout(140f, 75f, settings, top = 6f)
        assertTrue(next.controls.first { it.button == GeranosButton.LT }.y > lt.y)
        touch.moveTo(next)
        touch.tick(.1f, 500)
        touch.move(1, lt.x + .5f, lt.y, 510)
        assertTrue(touch.isDown(GeranosButton.LT) && touch.left.x > 0f)
        touch.up(1, 600)
        touch.tick(.1f, 700)
        assertFalse(touch.isDown(GeranosButton.LT))
        // The next finger finds it at its new place
        next.controls.first { it.button == GeranosButton.LT }.let { touch.down(3, it.x, it.y, 800) }
        assertTrue(touch.isDown(GeranosButton.LT))
    }

    // ---- the touchpad of a PlayStation stream ----

    private val pads = GeranosSettings(kind = GeranosKind.ACTION, touchpad = true)
    private fun GeranosTouch.pad() = Triple(padHeld, padX, padY)

    @Test fun aTapOnTheTouchpadClicksWhereItWas() {
        val touch = touch(pads)
        val at = touch.at(TOUCHPAD)
        touch.down(1, at.x - at.radius / 2, at.y, 0)
        assertEquals("the finger is there at once", Triple(true, .25f, .5f), touch.pad())
        assertFalse(touch.isDown(TOUCHPAD))
        touch.up(1, 100)
        assertTrue(touch.isDown(TOUCHPAD) && touch.padHeld)
        touch.tick(.008f, 100 + GeranosTouch.MIN_PRESS_MS - 1)
        assertTrue("the finger stays for its click", touch.isDown(TOUCHPAD) && touch.padHeld)
        touch.tick(.008f, 100 + GeranosTouch.MIN_PRESS_MS)
        assertFalse(touch.isDown(TOUCHPAD) || touch.padHeld || touch.busy)
    }

    @Test fun aSwipeOnTheTouchpadMovesItsFingerAndNeverClicks() {
        val touch = touch(pads)
        val at = touch.at(TOUCHPAD)
        touch.down(1, at.x - at.radius, at.y, 0)
        for (step in 1..10) {
            touch.move(1, at.x - at.radius + at.radius * step / 5, at.y, step * 8L)
            touch.tick(.008f, step * 8L)
            assertEquals(step / 10f, touch.padX, .001f)
        }
        touch.move(1, at.x + 30f, at.y - 30f, 90)
        assertEquals("past its edge it stays on it", Triple(true, 1f, 0f), touch.pad())
        touch.tick(.008f, 1_000)
        assertFalse(touch.isDown(TOUCHPAD))
        assertEquals("the camera is not its business", 0f, touch.rightX, 0f)
        touch.up(1, 1_010)
        assertFalse(touch.isDown(TOUCHPAD) || touch.padHeld)
    }

    @Test fun aRestingFingerHoldsTheClickAndACancelledOneClicksNothing() {
        val touch = touch(pads)
        touch.down(TOUCHPAD, 0)
        touch.tick(.008f, GeranosTouch.PAD_TAP_MS - 1)
        assertFalse(touch.isDown(TOUCHPAD))
        touch.tick(.008f, GeranosTouch.PAD_TAP_MS)
        assertTrue(touch.isDown(TOUCHPAD))
        touch.tick(.008f, 2_000)
        assertTrue(touch.isDown(TOUCHPAD))
        touch.up(1, 2_000); touch.tick(.008f, 2_001)
        assertFalse(touch.isDown(TOUCHPAD) || touch.padHeld)
        touch.down(TOUCHPAD, 3_000); touch.up(1, 3_050, canceled = true)
        assertFalse(touch.isDown(TOUCHPAD) || touch.padHeld)
    }

    @Test fun theStickPlaysOnWhileAFingerSwipesTheTouchpad() {
        val touch = touch(pads)
        touch.down(2, 20f, 45f, 0); touch.move(2, 28f, 45f, 10)
        touch.down(TOUCHPAD, 20)
        val at = touch.at(TOUCHPAD)
        touch.down(3, at.x, at.y, 25)
        touch.move(3, at.x - 3f, at.y, 30)
        assertEquals("the pad has one finger", .5f, touch.padX, .001f)
        touch.move(1, at.x + at.radius, at.y, 40); touch.move(2, 20f, 53f, 40)
        assertEquals(1f, touch.padX, .001f)
        assertTrue(touch.left.held && touch.left.y > .9f)
        touch.up(1, 50)
        assertTrue(!touch.padHeld && touch.left.held)
        touch.up(3, 60); touch.tick(.008f, 60)
        assertTrue(touch.held().isEmpty())
    }

    @Test fun theTouchpadsFingerKeepsItsPlaceWhenTheLayoutMovesAndGoesWithALostWindow() {
        val touch = touch(pads)
        touch.down(TOUCHPAD, 0); touch.at(TOUCHPAD).let { touch.move(1, it.x + it.radius / 2, it.y, 10) }
        val before = touch.at(TOUCHPAD)
        touch.moveTo(GeranosLayout(140f, 65f, pads, top = 6f))
        assertTrue(touch.at(TOUCHPAD).y > before.y)
        touch.move(1, before.x + before.radius / 2, before.y + .1f, 20)
        assertEquals(.75f, touch.padX, .001f)
        assertEquals(.5f, touch.padY, .05f)
        touch.reset()
        assertFalse(touch.padHeld || touch.busy || touch.isDown(TOUCHPAD))
        touch.move(1, before.x, before.y, 30); touch.up(1, 40)
        assertTrue("nothing comes back", !touch.padHeld && touch.held().isEmpty())
    }

    @Test fun theDrawerStaysOpenUnderAFingerOnTheTouchpad() {
        val touch = touch(GeranosSettings(touchpad = true))
        touch.down(MORE, 0, id = 2); touch.up(2, 50)
        touch.down(TOUCHPAD, 100); touch.at(TOUCHPAD).let { touch.move(1, it.x + 3f, it.y, 110) }
        touch.tick(.008f, 100 + GeranosTouch.DRAWER_MS + 1_000)
        assertTrue(touch.open && touch.shown(touch.at(TOUCHPAD)))
    }

    @Test fun aRestingThumbKeepsItsButtonWhenTheLayoutShrinksUnderIt() {
        val settings = GeranosSettings(kind = GeranosKind.GAMEPAD)
        val touch = touch(settings)
        val a = touch.at(A)
        touch.down(A, 0); touch.tick(.008f, 1)
        val small = GeranosLayout(140f, 65f, settings.copy(size = .8f))
        assertEquals("the thumb now rests on another button", X, small.at(a.x, a.y, touch::shown)?.button)
        touch.moveTo(small)
        touch.move(1, a.x + .3f, a.y - .3f, 100); touch.tick(.008f, 200)
        assertEquals(setOf(A), touch.held())
        // Once it moves by itself it slides as ever
        touch.at(Y).let { touch.move(1, it.x, it.y, 300) }; touch.tick(.008f, 400)
        assertEquals(setOf(Y), touch.held())
        touch.up(1, 500); touch.tick(.008f, 600)
        assertTrue(touch.held().isEmpty())
    }
}
