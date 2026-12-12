// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.PadEvent
import com.limelight.desktop.input.SdlController
import com.limelight.desktop.input.ShellKeyMap
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class SdlControllerTest {
    @Test fun nativeRecordsDecodeInOrder() {
        val records = intArrayOf(
            4, 7, 0x28de, 0x1205,
            1, 7, 0, 1,
            2, 7, -20000, 300,
            3, 7, 0, 32767,
            1, 7, 0, 0,
            7, 7, -3, 12,
            8, 7, 240, -60,
            9, 7, 3, 1,
            5, 7, 0, 0,
        )
        val events = SdlController.decode(records) { if (it == 7) "Steam Deck" else "" }
        assertEquals(listOf(
            PadEvent.Added(7, 0x28de, 0x1205, "Steam Deck"),
            PadEvent.Button(7, 0, true),
            PadEvent.Stick(7, -20000, 300),
            PadEvent.Triggers(7, 0, 32767),
            PadEvent.Button(7, 0, false),
            PadEvent.Pointer(7, -3, 12),
            PadEvent.Wheel(7, 240, -60),
            PadEvent.MouseButton(7, PadEvent.MouseButton.RIGHT, true),
            PadEvent.Removed(7),
        ), events)
    }

    @Test fun remoteGameplayInputUsesMoonlightXboxPlayerOnePacketMapping() {
        val mapped = SdlController.mappingSmoke()
        // A/B + D-pad up + Elite paddle 1, analog triggers, Y-axis orientation, Xbox host type and the active mask of gcmap=1.
        assertArrayEquals(intArrayOf(0x13001, 255, 0, -32767, 32767, 1, 1), mapped)
    }

    @Test fun theNativePadRulesFollowAndroid() {
        val result = SdlController.padRulesSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        // The touchpad click is the touchpad flag; a Steam Deck's back buttons never reach the PC, another pad's paddles do; a pad
        // without Guide sends Start+Select as Guide until Select comes up; a pad with Guide sends Start+Select as they are; a 10 %
        // dead zone rests a stick at 3000 and passes 4000 as it is; without one a 1 % zone still centres the stick; a right adaptive
        // trigger lands in SDL's DualSense effects report (enable bit, type, payload) and leaves the left one empty
        assertArrayEquals(intArrayOf(0x100000, 0x1000, 0x1000 or 0xF0000, 0x0400, 0x0010, 0x0030, 0, 4000, 0, 0x04, 0x21, 1, 10, 0, 1), result)
    }

    @Test fun theSteamDeckAndSteamsVirtualPadArriveAsXboxPadsForThePc() {
        val result = SdlController.arrivalSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        // Types (PadArrival.type): the Deck (28de:1205) LI_CTYPE_STEAM, Steam's virtual pad (28de:11ff) unknown, Xbox, a DualSense by
        // vendor and by name. The Deck with its gyroscope and trackpads announces neither (the PC keeps an Xbox 360 pad), a DualSense
        // both; with "Gyroscope on other gamepads" the Deck sends motion as an unknown pad, still without its trackpads
        assertArrayEquals(intArrayOf(4, 0, 1, 2, 2, 4, 0, 0, 2, 1, 1, 0, 1, 0), result)
    }

    @Test fun theDecksTrackpadsAreThePcsMouseAndWheelAndAConsolesTouchpad() {
        val result = SdlController.trackpadSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        assertArrayEquals(intArrayOf(
            // On a PC the Deck's right trackpad is the mouse and its left one the wheel; on a console both are the DualSense touchpad.
            // A DualSense's touchpad sends touches to a PC, another pad's one touchpad (the PC was not told of it) is the mouse; no
            // touchpad or a third does nothing. "Touchpad as mouse" makes a DualSense's the mouse too, but never on a console
            2, 3, 1, 1, 2, 0, 0, 2, 1,
            // A second finger's move and a move after the lift send nothing
            0, 0,
            // A finger lifted within 200 ms where it came down taps (2); held 250 ms, moved 0.15 of the pad or pressed meanwhile it does
            // not; moved 0.08 it still taps
            2, 0, 0, 2, 0,
            // On a console the Deck's left trackpad is the left half of the touchpad, its right one the right half, each its own
            // finger; a DualSense's finger stays where it is
            0, 25, 8, 75, 1, 50,
            // The window's pointer is Steam's copy while the finger is down and 1 s after it lifts (Steam's trackball rolls on); then the wheel's
            1, 1, 0, 2,
            // The touchpad click is the left mouse button where the touchpad is the mouse, not where it sends touches
            1, 0,
            // The Deck's left trackpad's click (SDL's touchpad button) is the right mouse button; a DualSense's is not
            1, 0,
        ), result)
    }

    /** The probe's touches (deck-trackpad-probe.txt) by the SDL time of their first report: trackpad and six floats a report. */
    private val probe: Map<Int, Pair<Int, FloatArray>> by lazy {
        val touches = LinkedHashMap<Int, Pair<Int, ArrayList<Float>>>()
        var start = 0
        javaClass.getResourceAsStream("/deck-trackpad-probe.txt")!!.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (line.startsWith("#") || line.isBlank()) continue
                val (time, kind, pad, x, y) = line.split(' ')
                if (kind == "d") start = time.toInt()
                val samples = touches.getOrPut(start) { pad.toInt() to ArrayList() }.second
                // Times from the touch's start, exact as floats
                samples += listOf((time.toInt() - start).toFloat(), "dmu".indexOf(kind).toFloat(), 0f, x.toFloat(), y.toFloat(), 0f)
            }
        }
        touches.mapValues { (_, touch) -> touch.first to touch.second.toFloatArray() }
    }

    /** The probe's touch at [start] through the native filter ([pressed]: the trackpad pressed all along): path, end x, end y, taps, glide x, y, ms. */
    private fun replay(start: Int, pressed: Boolean = false): IntArray? {
        val (pad, samples) = probe.getValue(start)
        val input = if (!pressed) samples else samples.copyOf().also { for (i in 5 until it.size step 6) it[i] = 1f }
        return SdlController.trackpadReplay(input, 2, pad)
    }

    @Test fun aRestingFingerOnTheDecksTrackpadHoldsTheMouseStill() {
        val still = replay(65484)
        assumeTrue("The SDL controller bridge is not built here", still != null)
        // Held still for 3 s, the trackpad's jitter moved the mouse 964 pixels back and forth when it was followed as reported
        assertTrue("moved ${still!![0]} px while resting", still[0] < 100)
        // Lifted at rest: no trackball roll
        assertEquals(0, still[6])
        assertTrue(kotlin.math.abs(still[1]) < 15 && kotlin.math.abs(still[2]) < 15)
        assertEquals(0, still[3])
        // A 356 ms rest is no tap either
        assertEquals(0, replay(85224)!![3])
    }

    @Test fun swipesKeepTheirReachAndSlowMovesBecomePrecise() {
        val swipe = replay(85944)
        assumeTrue("The SDL controller bridge is not built here", swipe != null)
        // A fast swipe up and right (1047, -944 at 1200 px a stroke) keeps most of its distance
        assertTrue("swipe ended at ${swipe!![1]}, ${swipe[2]}", swipe[1] in 760..960 && swipe[2] in -900..-700)
        // Slow moves (424, -303 followed as reported) go at about half the speed: small moves are precise
        val slow = replay(95407)!!
        assertTrue("slow moves ended at ${slow[1]}, ${slow[2]}", slow[1] in 140..260 && slow[2] in -260..-120)
        // The left trackpad is the wheel, accelerated more than the mouse and scrolling naturally (the content follows the finger): a
        // fast swipe down 0.98 of the pad scrolls about 15 notches up (six at the middling speed), then spins on for about 7 more over
        // about a second, as a phone's list does
        val wheel = replay(108000)!!
        assertTrue("wheel turned ${wheel[2]}", wheel[2] in 1600..2100)
        assertTrue("wheel spun ${wheel[5]} over ${wheel[6]} ms", wheel[5] in 550..1100 && wheel[6] in 700..1500)
    }

    /** A finger on the Deck's right trackpad moving right from 0.2 to 0.8 of it in [moveMs], resting [restMs], then lifted. */
    private fun stroke(moveMs: Int, restMs: Int): FloatArray {
        val samples = ArrayList<Float>()
        fun report(time: Int, kind: Int, x: Float) { samples += listOf(time.toFloat(), kind.toFloat(), 0f, x, 0.5f, 0f) }
        report(0, 0, 0.2f)
        for (time in 4..moveMs step 4) report(time, 1, 0.2f + 0.6f * time / moveMs)
        for (time in moveMs + 4..moveMs + restMs step 4) report(time, 1, 0.8f)
        report(moveMs + restMs + 4, 2, 0.8f)
        return samples.toFloatArray()
    }

    @Test fun aFlickRollsTheMouseOnAsATrackballButAStopBeforeTheLiftDoesNot() {
        val flick = SdlController.trackpadReplay(stroke(150, 0), 2, 1)
        assumeTrue("The SDL controller bridge is not built here", flick != null)
        assertTrue("rolled ${flick!![4]} px over ${flick[6]} ms", flick[4] > 100 && flick[5] == 0 && flick[6] in 100..1500)
        val stopped = SdlController.trackpadReplay(stroke(150, 200), 2, 1)!!
        assertEquals(0, stopped[6])
        // A tap never spins the wheel
        assertEquals(0, replay(102888)!![6])
    }

    @Test fun shortTouchesOfTheDecksTrackpadTapButAPressDoesNot() {
        val first = replay(102888)
        assumeTrue("The SDL controller bridge is not built here", first != null)
        // The owner's taps on the left trackpad (14 to 95 ms), each one click
        for (start in listOf(102888, 103072, 156680, 157684, 157838)) assertEquals("touch at $start", 1, replay(start)!![3])
        // The same touch with the trackpad pressed: the press already clicked
        assertEquals(0, replay(102888, pressed = true)!![3])
    }

    @Test fun eachPadTakesTheLowestFreeControllerNumberOnItsFirstInputAsOnAndroid() {
        // The native bridge exists on Linux only; elsewhere there is nothing to check
        val result = SdlController.numberingSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        // Three pads at the start: mask 0b111. The third pad's input first takes 0, the first then 1; the untouched second stays
        // present. The first goes: 1 is free and leaves the mask; a new pad takes 1. Without multi-controller: 0 and player 1 only.
        assertArrayEquals(intArrayOf(0b111, 0, 1, 0b111, 0b101, 1, 0b111, 0, 1), result)
    }

    @Test fun theLaunchAnnouncesEveryAttachedPadOnlyWithMultiController() {
        assertEquals(0, SdlController.attachedGamepadMask(0, multiController = true))
        assertEquals(0b111, SdlController.attachedGamepadMask(3, multiController = true))
        assertEquals(0xFFFF, SdlController.attachedGamepadMask(20, multiController = true))
        // Player 1 only, even with no pad (DelosStreamActivity: games that miss a pad plugged in later)
        assertEquals(1, SdlController.attachedGamepadMask(0, multiController = false))
        assertEquals(1, SdlController.attachedGamepadMask(3, multiController = false))
    }

    @Test fun aDpadPressStillArrivesAfterTheStickFilledSdlsQueue() {
        // The native bridge and SDL exist on Linux only; elsewhere there is nothing to check
        val result = SdlController.queueSmoke()
        assumeTrue("The SDL controller bridge is not built here", result != null)
        val smoke = result!!
        assertTrue("SDL took no joystick events", smoke[0] > 0)
        assertEquals("SDL refused the press: its queue was still full", 1, smoke[1])
        // sdl2-compat (SDL 3 under the SDL 2 API, as on SteamOS) gives an event of no real controller instance -1
        val press = SdlController.decode(smoke.copyOfRange(2, smoke.size)) { "" }.single() as PadEvent.Button
        assertEquals(ShellKeyMap.SDL_DPAD_UP to true, press.button to press.down)
    }
}
