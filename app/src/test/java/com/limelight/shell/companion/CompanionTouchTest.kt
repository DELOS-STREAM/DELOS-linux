package com.limelight.shell.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/** What a stream got from the touchpad, and what is still held in it. */
private class FakeStream : StreamTouch {
    val events = mutableListOf<String>()
    var x = 0
    var y = 0
    var wheel = 0
    val held = mutableSetOf<String>()
    val fingers = mutableMapOf<Int, Pair<Float, Float>>()
    override var motorBusy = false

    override fun moveMouse(dx: Int, dy: Int) { x += dx; y += dy }
    override fun scroll(amount: Int) { wheel += amount }
    override fun mouseButton(right: Boolean, down: Boolean) = button(if (right) "right" else "left", down)
    override fun consoleButton(button: ConsoleButton, down: Boolean) = button(button.name, down)
    override fun contact(phase: ContactPhase, finger: Int, x: Float, y: Float) {
        when (phase) {
            ContactPhase.DOWN -> { assertFalse("finger $finger is down already", finger in fingers); fingers[finger] = x to y }
            ContactPhase.MOVE -> { assertTrue("finger $finger moves without being down", finger in fingers); fingers[finger] = x to y }
            ContactPhase.UP -> assertTrue("finger $finger lifts without being down", fingers.remove(finger) != null)
        }
        events += "$phase $finger"
    }

    private fun button(name: String, down: Boolean) {
        assertTrue("$name ${if (down) "pressed twice" else "released without a press"}", if (down) held.add(name) else held.remove(name))
        events += "$name ${if (down) "down" else "up"}"
    }
}

private class CountedHaptics : TouchHaptics {
    var ticks = 0
    var clicks = 0
    override fun tick() { ticks++ }
    override fun click() { clicks++ }
    override fun key() { clicks++ }
}

/** Plays fingers on [pad] the way the surface does: whole events in order, and the timer when one is due before the next event. */
private class Hands(private val pad: TouchPad, var now: Long = 10_000) {
    private val at = mutableMapOf<Long, Pair<Float, Float>>()

    /** Nothing happens for [ms]. */
    fun rest(ms: Long) {
        val until = now + ms
        while (pad.deadline <= until) { now = maxOf(now, pad.deadline); pad.expire(now) }
        now = until
    }

    fun down(id: Long, x: Float = 300f, y: Float = 300f) { at[id] = x to y; pad.down(now, id, x, y) }

    /** One event: every finger given moves by the same way. */
    fun move(dx: Float, dy: Float, vararg ids: Long) {
        for (id in ids) {
            val (x, y) = at.getValue(id)
            at[id] = x + dx to y + dy
            pad.place(id, x + dx, y + dy)
        }
        pad.moved(now)
    }

    fun up(id: Long) { at -= id; pad.up(now, id) }

    /** The finger lifts [back] units behind where it was last seen: the system had shown it ahead. */
    fun up(id: Long, back: Float) {
        val (x, y) = at.getValue(id)
        pad.place(id, x - back, y)
        pad.moved(now, lifting = true)
        up(id)
    }

    fun drag(steps: Int, dx: Float, dy: Float, every: Long, vararg ids: Long) = repeat(steps) { rest(every); move(dx, dy, *ids) }

    fun tap(id: Long, held: Long = 60) { down(id); rest(held); up(id) }

    /** Frames until the roll rests; how many ms it took. */
    fun roll(every: Long = 16): Long {
        val from = now
        do { now += every } while (pad.frame(now))
        return now - from
    }
}

class PointerPadTest {
    private val stream = FakeStream()
    private val pad = PointerPad(stream)
    private val hands = Hands(pad)

    @Test fun aShortTouchClicksOnceAndLetsGo() {
        hands.tap(1)
        assertEquals("the click stays down long enough for a game to read it", setOf("left"), stream.held)
        hands.rest(PointerPad.CLICK_MS)
        assertEquals(listOf("left down", "left up"), stream.events)
        assertEquals(0 to 0, stream.x to stream.y)
    }

    @Test fun aTouchThatMovesMovesThePointerAndClicksNothing() {
        hands.down(1)
        hands.drag(10, 6f, -3f, 16, 1)
        hands.rest(200)
        hands.up(1)
        assertTrue("moved right and up: ${stream.x}, ${stream.y}", stream.x > 20 && stream.y < -10)
        assertTrue(stream.events.isEmpty())
    }

    @Test fun aLongTouchThatStaysClicksNothing() {
        hands.tap(1, held = PointerPad.TAP_MS + 50)
        hands.rest(1000)
        assertTrue(stream.events.isEmpty())
    }

    @Test fun withoutTapToClickTapsDoNothing() {
        pad.settings = CompanionTouchSettings(tapClicks = false)
        hands.tap(1)
        hands.rest(80)
        hands.down(2)
        hands.rest(200)
        hands.move(30f, 0f, 2)
        assertTrue("a second touch holds nothing either", stream.events.isEmpty())
    }

    @Test fun twoFingersTapTheRightButton() {
        hands.down(1)
        hands.rest(12)
        hands.down(2, 500f, 320f)
        hands.rest(50)
        hands.up(2)
        hands.rest(15)
        hands.up(1)
        hands.rest(PointerPad.CLICK_MS)
        assertEquals(listOf("right down", "right up"), stream.events)
    }

    @Test fun aTapAndADragHoldTheLeftButtonUntilTheFingerLifts() {
        hands.tap(1)
        hands.rest(90)
        hands.down(2)
        hands.drag(20, 8f, 0f, 16, 2)
        assertEquals("one click, then held", listOf("left down", "left up", "left down"), stream.events)
        assertTrue("the pointer drags along", stream.x > 50)
        hands.up(2)
        assertTrue(stream.held.isEmpty())
        assertFalse("what was dragged does not roll on", pad.frame(hands.now + 16))
    }

    @Test fun aTapAndAHoldPressesWithoutMoving() {
        hands.tap(1)
        hands.rest(90)
        hands.down(2)
        hands.rest(PointerPad.SECOND_FINGER_MS)
        assertEquals(setOf("left"), stream.held)
        hands.rest(2000)
        assertEquals("as long as the finger is down", setOf("left"), stream.held)
        hands.up(2)
        assertTrue(stream.held.isEmpty())
    }

    @Test fun twoQuickTapsAreADoubleClick() {
        hands.tap(1)
        hands.rest(90)
        hands.tap(2)
        hands.rest(PointerPad.CLICK_MS)
        assertEquals(listOf("left down", "left up", "left down", "left up"), stream.events)
    }

    @Test fun aTapAndThenAScrollHoldsNothing() {
        hands.tap(1)
        hands.rest(90)
        hands.down(2)
        hands.rest(20)
        hands.down(3, 500f, 300f)
        hands.drag(10, 0f, 12f, 16, 2, 3)
        assertEquals("only the first tap's click", listOf("left down", "left up"), stream.events)
        assertTrue(stream.wheel > 0)
    }

    @Test fun slowMovesAddUpInsteadOfBeingLost() {
        hands.down(1)
        hands.rest(PointerPad.TAP_MS)
        // A tenth of a unit at a time: every single step is less than a pixel
        hands.drag(500, .1f, 0f, 16, 1)
        assertEquals(50f * PointerPad.SLOW, stream.x.toFloat(), 2f)
        // And what is left over a whole pixel, at every step
        val x = stream.x
        hands.drag(100, 1.6f, 0f, 16, 1)
        assertEquals(160f * PointerPad.gain(.1f), (stream.x - x).toFloat(), 4f)
    }

    @Test fun fasterFingersMoveThePointerFurther() {
        fun way(step: Float, every: Long): Float {
            val stream = FakeStream()
            val hands = Hands(PointerPad(stream))
            hands.down(1)
            hands.rest(PointerPad.TAP_MS)
            hands.drag(60, step, 0f, every, 1)
            return stream.x / (60 * step)
        }
        val slow = way(1f, 16)
        val fast = way(48f, 16)
        assertEquals("a slow finger lands on single pixels", PointerPad.SLOW, slow, .06f)
        assertTrue("a fast one further ($fast), but never more than the limit", fast > 1.5f * slow && fast <= PointerPad.FAST)
    }

    @Test fun theCurveOnlyRisesAndASwipeHasItsLimit() {
        for ((rolls, share) in listOf(false to PointerPad.HELD, true to 1f)) {
            val gains = (0..400).map { PointerPad.gain(it / 100f, rolls) }
            assertTrue(gains.zipWithNext().all { (a, b) -> b >= a && b - a < .05f })
            assertEquals("a gentle finger is the same", PointerPad.SLOW, gains.first(), 0f)
            assertEquals(1.32f * share, PointerPad.gain(.5f, rolls), .01f)
            assertEquals(PointerPad.FAST * share, gains.last(), .001f)
        }
    }

    @Test fun aTremblingFingerHardlyMovesThePointer() {
        val stream = FakeStream()
        val hands = Hands(PointerPad(stream))
        hands.down(1)
        hands.rest(PointerPad.TAP_MS)
        repeat(40) { hands.drag(1, if (it % 2 == 0) 1f else -1f, 0f, 8, 1) }
        assertTrue("moved ${stream.x} px", kotlin.math.abs(stream.x) <= 1)
    }

    @Test fun thePointerSpeedSettingScalesTheWay() {
        fun way(speed: Int): Int {
            val stream = FakeStream()
            val hands = Hands(PointerPad(stream).also { it.settings = CompanionTouchSettings(speed = speed) })
            hands.down(1)
            hands.rest(PointerPad.TAP_MS)
            hands.drag(100, 5f, 0f, 16, 1)
            return stream.x
        }
        assertEquals(2f, way(200) / way(100).toFloat(), .02f)
    }

    @Test fun twoFingersScrollTheWayOfTheSetting() {
        hands.down(1)
        hands.down(2, 500f, 300f)
        hands.drag(20, 0f, 10f, 16, 1, 2)
        val natural = stream.wheel
        assertEquals("the page follows the fingers", 200f * PointerPad.SCROLL, natural.toFloat(), 20f)
        assertEquals("the pointer stays", 0 to 0, stream.x to stream.y)
        hands.rest(200)
        hands.up(1)
        hands.up(2)
        pad.settings = CompanionTouchSettings(naturalScroll = false)
        hands.down(3)
        hands.down(4, 500f, 300f)
        hands.drag(20, 0f, 10f, 16, 3, 4)
        assertEquals("the other way round", 0f, stream.wheel.toFloat(), 2f)
    }

    @Test fun theFingerLeftOfAScrollMovesNothing() {
        hands.down(1)
        hands.down(2, 500f, 300f)
        hands.drag(10, 0f, 10f, 16, 1, 2)
        hands.up(2)
        val wheel = stream.wheel
        hands.drag(10, 15f, 0f, 16, 1)
        assertEquals(0, stream.x)
        assertEquals(wheel, stream.wheel)
    }

    /** A flick to the right at 2 units per ms. */
    private fun flick(hands: Hands) {
        hands.down(1)
        hands.drag(30, 32f, 0f, 16, 1)
        hands.rest(8)
        hands.up(1)
    }

    @Test fun aFlickRollsOnAsFarAsTheSettingSays() {
        var before = 0f
        for (glide in listOf(TouchGlide.SHORT, TouchGlide.MEDIUM, TouchGlide.LONG)) {
            val stream = FakeStream()
            val pad = PointerPad(stream).also { it.settings = CompanionTouchSettings(glide = glide) }
            val hands = Hands(pad)
            flick(hands)
            val lifted = stream.x
            val took = hands.roll()
            val rolled = (stream.x - lifted).toFloat()
            // 2 units per ms for tau ms, moved with the gain of the speed as it fades
            val slowest = 2f * glide.tauMs
            assertTrue("$glide rolled $rolled px", rolled > slowest * PointerPad.SLOW && rolled < slowest * PointerPad.FAST)
            assertTrue("further than the setting before", rolled > before * 1.8f)
            assertTrue("rests after $took ms", took in (glide.tauMs * 4L)..(glide.tauMs * 5L))
            before = rolled
        }
    }

    @Test fun aFlickRollsEquallyFarAtEveryFrameRate() {
        fun rolled(every: Long): Int {
            val stream = FakeStream()
            val hands = Hands(PointerPad(stream))
            flick(hands)
            val lifted = stream.x
            hands.roll(every)
            return stream.x - lifted
        }
        val at120 = rolled(8)
        assertEquals(1f, rolled(33) / at120.toFloat(), .04f)
    }

    @Test fun whatTheSystemTakesBackAtTheLiftDoesNotSlowTheRoll() {
        fun rolled(back: Float): Int {
            val stream = FakeStream()
            val hands = Hands(PointerPad(stream))
            hands.down(1)
            hands.drag(30, 32f, 0f, 16, 1)
            hands.rest(8)
            hands.up(1, back)
            val lifted = stream.x
            hands.roll()
            return stream.x - lifted
        }
        assertEquals(1f, rolled(16f) / rolled(0f).toFloat(), .01f)
    }

    @Test fun withTheGlideOffAndAfterARestNothingRolls() {
        pad.settings = CompanionTouchSettings(glide = TouchGlide.OFF)
        flick(hands)
        assertFalse(pad.frame(hands.now + 16))
        pad.settings = CompanionTouchSettings()
        hands.down(2)
        hands.drag(30, 32f, 0f, 16, 2)
        hands.rest(PointerPad.LIFT_MS + 40)
        hands.up(2)
        val x = stream.x
        assertFalse("the finger had stopped before it lifted", pad.frame(hands.now + 16))
        assertEquals(x, stream.x)
    }

    @Test fun aNewTouchStopsTheRollAtOnce() {
        flick(hands)
        hands.now += 16
        assertTrue(pad.frame(hands.now))
        hands.down(2)
        val x = stream.x
        assertFalse(pad.frame(hands.now + 16))
        assertEquals(x, stream.x)
    }

    @Test fun aFlickOfTwoFingersRollsThePage() {
        hands.down(1)
        hands.down(2, 500f, 300f)
        hands.drag(20, 0f, -24f, 16, 1, 2)
        hands.up(1)
        hands.rest(30)
        hands.up(2)
        val wheel = stream.wheel
        hands.roll()
        assertTrue("on in the same direction", stream.wheel < wheel - 300)
        assertEquals("and never the pointer", 0 to 0, stream.x to stream.y)
    }

    @Test fun cancelLetsGoOfEverythingAtAnyMoment() {
        // In a click, in a drag, in a touch that may still become one, in a roll
        hands.tap(1)
        pad.cancel()
        assertTrue(stream.held.isEmpty())

        hands.rest(500)
        hands.tap(2)
        hands.rest(90)
        hands.down(3)
        hands.drag(5, 10f, 0f, 16, 3)
        assertEquals(setOf("left"), stream.held)
        pad.cancel()
        assertTrue(stream.held.isEmpty())
        val x = stream.x
        hands.drag(5, 10f, 0f, 16, 3)
        hands.up(3)
        assertEquals("the finger that was down does nothing more", x, stream.x)

        hands.rest(500)
        hands.tap(4)
        hands.rest(90)
        hands.down(5)
        pad.cancel()
        assertEquals("nothing is due any more", TouchPad.NEVER, pad.deadline)

        flick(hands)
        pad.cancel()
        assertFalse(pad.frame(hands.now + 16))
        assertTrue(stream.held.isEmpty())
    }

    @Test fun aTimerThatComesLateStillLetsGoFirst() {
        hands.tap(1)
        // The main thread was busy: the next touch arrives before the click's end was handled
        pad.down(hands.now + 400, 2, 100f, 100f)
        assertEquals(listOf("left down", "left up"), stream.events)
    }

    @Test fun ticksFollowTheWayAndGrowRareAsARollSlows() {
        val haptics = CountedHaptics()
        pad.haptics = haptics
        hands.tap(1)
        assertTrue("a tap has no way to feel", haptics.ticks == 0)
        hands.rest(400)
        hands.down(2)
        hands.rest(PointerPad.TAP_MS)
        hands.drag(100, 3.4f, 0f, 16, 2)
        assertEquals("one every ${TouchTicks.STEP} units", (340 / TouchTicks.STEP).toInt(), haptics.ticks)
        hands.rest(200)
        hands.up(2)

        flick(hands)
        val times = mutableListOf<Long>()
        do {
            hands.now += 8
            val before = haptics.ticks
            val on = pad.frame(hands.now)
            if (haptics.ticks > before) times += hands.now
        } while (on)
        val gaps = times.zipWithNext { a, b -> b - a }
        assertTrue("never closer than they are felt apart: $gaps", gaps.all { it >= TouchTicks.GAP_MS })
        assertTrue("further apart at the end: $gaps", gaps.last() > 3 * gaps.min())
    }
}

class ConsolePadTest {
    private val stream = FakeStream()
    private val haptics = CountedHaptics()
    private val pad = ConsolePad(stream).also { it.resize(1000f, 500f); it.haptics = haptics }
    private val hands = Hands(pad)

    @Test fun fingersGoOutWhereTheyAre() {
        hands.down(7, 250f, 125f)
        assertEquals(.25f to .25f, stream.fingers[0])
        hands.rest(16)
        hands.down(9, 900f, 400f)
        assertEquals(.9f to .8f, stream.fingers[1])
        hands.down(11, 10f, 10f)
        assertEquals("the pad knows two fingers", 2, stream.fingers.size)
        hands.move(200f, 200f, 9)
        assertEquals("never outside the pad", 1f to 1f, stream.fingers[1])
        hands.up(7)
        hands.move(-100f, -100f, 9)
        assertEquals("the second stays the second", setOf(1), stream.fingers.keys)
        hands.up(9)
        assertTrue(stream.fingers.isEmpty())
        assertTrue("two fingers press nothing", stream.held.isEmpty() && "TOUCHPAD down" !in stream.events)
    }

    @Test fun aTapPressesTheTouchpadWhereItWas() {
        hands.down(1, 100f, 100f)
        hands.rest(80)
        hands.up(1)
        assertEquals(setOf("TOUCHPAD"), stream.held)
        assertEquals("the finger is still there: games read where the press was", .1f to .2f, stream.fingers[0])
        assertTrue(pad.pressed)
        hands.rest(ConsolePad.PRESS_MS)
        assertEquals(listOf("DOWN 0", "TOUCHPAD down", "TOUCHPAD up", "UP 0"), stream.events)
        assertFalse(pad.pressed)
        assertEquals(1, haptics.clicks)
    }

    @Test fun aFingerThatStaysHoldsTheButtonUntilItLifts() {
        hands.down(1)
        hands.rest(ConsolePad.HOLD_MS - 1)
        assertTrue(stream.held.isEmpty())
        hands.rest(1)
        assertEquals(setOf("TOUCHPAD"), stream.held)
        hands.drag(20, 10f, 0f, 16, 1)
        assertEquals("pressed and dragged, as on the real one", setOf("TOUCHPAD"), stream.held)
        hands.up(1)
        assertEquals("one press", 1, stream.events.count { it == "TOUCHPAD down" })
        assertTrue(stream.held.isEmpty() && stream.fingers.isEmpty())
    }

    @Test fun aSwipeAndASecondFingerPressNothing() {
        hands.down(1)
        hands.drag(10, 12f, 0f, 16, 1)
        hands.up(1)
        hands.rest(300)
        hands.down(2)
        hands.rest(100)
        hands.down(3, 600f, 300f)
        hands.rest(ConsolePad.HOLD_MS * 2)
        hands.up(3)
        hands.up(2)
        hands.rest(300)
        assertFalse("TOUCHPAD down" in stream.events)
        assertTrue(stream.fingers.isEmpty())
    }

    @Test fun aQuickSecondTapEndsTheFirstPressBeforeItBegins() {
        hands.down(1)
        hands.rest(50)
        hands.up(1)
        hands.rest(40)
        hands.down(2)
        assertEquals(listOf("DOWN 0", "TOUCHPAD down", "TOUCHPAD up", "UP 0", "DOWN 0"), stream.events)
    }

    @Test fun aHoldNoticedOnlyAsTheFingerLiftsIsStillAWholePress() {
        hands.down(1)
        // The timer never came: the lift is the first thing heard after the hold was due
        pad.up(hands.now + ConsolePad.HOLD_MS + 40, 1)
        assertEquals(setOf("TOUCHPAD"), stream.held)
        hands.now += ConsolePad.HOLD_MS + 40
        hands.rest(ConsolePad.PRESS_MS)
        assertTrue(stream.held.isEmpty() && stream.fingers.isEmpty())
    }

    @Test fun cancelLetsGoOfTheButtonAndTheFingers() {
        hands.down(1)
        hands.rest(ConsolePad.HOLD_MS)
        hands.down(2, 600f, 300f)
        pad.cancel()
        assertTrue(stream.held.isEmpty() && stream.fingers.isEmpty())
        hands.move(50f, 0f, 1, 2)
        hands.up(1)
        assertEquals("nothing comes of the fingers that were down", 0, stream.fingers.size)

        hands.rest(500)
        hands.down(3)
        hands.rest(50)
        hands.up(3)
        pad.cancel()
        assertTrue("in the middle of a tap's press too", stream.held.isEmpty() && stream.fingers.isEmpty())
        assertEquals(TouchPad.NEVER, pad.deadline)
    }

    @Test fun buttonsAreLetGoOnceEachAndNoneIsForgotten() {
        val keys = ConsoleKeys(stream)
        keys.press(ConsoleButton.CREATE)
        keys.press(ConsoleButton.OPTIONS)
        keys.press(ConsoleButton.OPTIONS)
        keys.releaseAll()
        assertTrue(stream.held.isEmpty())
        // The finger lifts after the page let go: nothing goes out again
        keys.release(ConsoleButton.CREATE)
        assertEquals(1, stream.events.count { it == "CREATE up" })
    }
}

class SharedTouchHapticsTest {
    @Test fun theGamesRumbleHasTheMotorFirst() {
        val stream = FakeStream()
        val motor = CountedHaptics()
        val shared = SharedTouchHaptics(motor, stream)
        stream.motorBusy = true
        shared.tick()
        shared.click()
        shared.key()
        assertTrue(motor.ticks == 0 && motor.clicks == 0)
        stream.motorBusy = false
        shared.tick()
        assertEquals(1, motor.ticks)
    }
}

class TouchTrailTest {
    private val trail = TouchTrail()

    private fun draw(from: Long, steps: Int, id: Long = 1) {
        trail.down(from, id, 100f, 100f)
        for (i in 1..steps) trail.move(from + i * 8L, id, 100f + i * 10f, 100f)
    }

    private fun shown(time: Long) = (0 until TouchTrail.STROKES).count { trail.ribbon(it, time) > 0 }

    @Test fun theRibbonNarrowsWithItsAgeAndIsGoneAfterItsLife() {
        draw(1000, 30)
        val n = trail.ribbon(0, 1240)
        assertTrue(n > 30)
        assertTrue("widest at the finger", trail.wide[n - 1] > .99f)
        for (i in 1 until n) assertTrue("narrower the older", trail.wide[i] >= trail.wide[i - 1] - 1e-4f)
        assertTrue("runs to the right", (1 until n).all { trail.x[it] >= trail.x[it - 1] })
        trail.up(1)
        assertTrue(trail.alive(1240 + TouchTrail.LIFE_MS - 1))
        assertFalse(trail.alive(1240 + TouchTrail.LIFE_MS))
        assertEquals(0, shown(1240 + TouchTrail.LIFE_MS))
    }

    @Test fun aTouchThatStaysDrawsNothingAndARestStartsAnew() {
        trail.down(1000, 1, 100f, 100f)
        for (i in 1..20) trail.move(1000 + i * 8L, 1, 101f, 100f)
        assertFalse("no frames for a resting finger", trail.alive(1100))
        trail.move(5000, 1, 160f, 100f)
        assertTrue(trail.alive(5000))
        val n = trail.ribbon(0, 5000)
        assertEquals("from where it stayed, not from long ago", 1f, trail.wide[0], .01f)
        assertEquals(100f, trail.x[0], 1f)
        assertTrue(trail.x[n - 1] > 130f)
    }

    @Test fun aLongFastStrokeKeepsItsNewestPoints() {
        // Far more points than fit: the end stays under the finger
        trail.down(1000, 1, 0f, 0f)
        for (i in 1..400) trail.move(1000L + i, 1, i * 5f, 0f)
        val n = trail.ribbon(0, 1400)
        assertEquals(TouchTrail.POINTS * 4, n)
        assertTrue(abs(trail.x[n - 1] - 2000f) < 10f)
        assertEquals("across is a unit vector", 1f, hypot(trail.acrossX[n / 2], trail.acrossY[n / 2]), 1e-3f)
    }

    @Test fun quickStrokesFadeBesideEachOther() {
        draw(1000, 5, id = 1); trail.up(1)
        draw(1050, 5, id = 2); trail.up(2)
        draw(1100, 5, id = 3)
        assertEquals(3, shown(1150))
    }

    @Test fun theGlowStaysWithItsFingerAndFadesAfterIt() {
        val marks = TouchMarks(reduced = false)
        marks.down(1000, 1, 10f, 10f)
        marks.down(1010, 2, 500f, 500f)
        marks.up(1100, 1)
        marks.move(1110, 2, 520f, 500f)
        assertEquals("the second finger's glow is not handed over", 520f, marks.x[1], 0f)
        assertEquals(1f, marks.glow(1, 1110), 0f)
        assertEquals(.5f, marks.glow(0, 1225), .01f)
        marks.clear(1300)
        assertFalse(marks.fading(5000))

        val still = TouchMarks(reduced = true)
        still.down(1000, 1, 10f, 10f)
        still.move(1010, 1, 90f, 10f)
        still.up(1020, 1)
        assertFalse("reduced motion fades nothing", still.fading(1020))
    }
}

class TouchDotsTest {
    @Test
    fun `a finger colours the dots that are there, most under it and none beyond its reach`() {
        val w = 1196f
        val h = 700f
        val dots = TouchDots.shades(w, h).flatten().toSet()
        for ((cx, cy) in listOf(600f to 300f, 10f to 10f, 1190f to 690f, 330f to 420f)) {
            val lit = mutableListOf<Triple<Float, Float, Float>>()
            TouchDots.lit(cx, cy, w, h) { x, y, shine -> lit += Triple(x, y, shine) }
            fun near(x: Float, y: Float) = kotlin.math.hypot(x - cx, y - cy)
            assertTrue(lit.all { (x, y, shine) -> near(x, y) < TouchDots.LIT_RADIUS && shine <= TouchDots.strength(x, y, w, h) })
            // Every drawn dot well inside the reach, on the very same places
            val places = lit.map { it.first to it.second }
            for ((x, y) in dots) if (near(x, y) < TouchDots.LIT_RADIUS - 1f) assertTrue(places.any { kotlin.math.abs(it.first - x) < .1f && kotlin.math.abs(it.second - y) < .1f })
        }
        var under = 0f
        TouchDots.lit(600f, 300f, w, h) { x, y, shine -> if (kotlin.math.hypot(x - 600f, y - 300f) < 25f) under = maxOf(under, shine) }
        assertTrue(under > .85f)
    }

    @Test fun theDotsFadeOutBeforeEveryEdge() {
        for ((w, h) in listOf(1196f to 884f, 1306f to 704f, 1196f to 518f)) {
            assertEquals(1f, TouchDots.strength(w / 2, h * .41f, w, h), 0f)
            val points = TouchDots.shades(w, h).flatten()
            assertTrue(points.size > 50)
            assertTrue("none is cut by an edge", points.all { (x, y) -> x > 10f && x < w - 10f && y > 5f && y < h - 10f })
            assertEquals("as far from the left as from the right", points.minOf { it.first }, w - points.maxOf { it.first }, .5f)
        }
    }
}
