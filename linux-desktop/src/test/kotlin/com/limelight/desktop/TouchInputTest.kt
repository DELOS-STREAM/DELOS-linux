// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.TouchClock
import com.limelight.desktop.input.TouchSequences
import com.limelight.desktop.input.TouchSequences.Finger
import com.limelight.desktop.input.TouchSequences.Kind
import com.limelight.desktop.input.TouchShadow
import com.limelight.desktop.input.Touchscreens
import com.limelight.desktop.input.XTouch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchInputTest {
    @Test fun theDecksTouchScreenIsFoundAndItsTrackpadsAndTwinAreNot() {
        assertEquals(listOf(Touchscreens.Device("FTS3528:00 2808:1015", 0x2808, 0x1015)), Touchscreens.parse(DECK))
    }

    @Test fun aLaptopTouchpadIsNoTouchScreen() {
        assertTrue(Touchscreens.parse(LAPTOP_TOUCHPAD).isEmpty())
    }

    @Test fun aSwipeIsAPressMovesAndAReleaseOfOneFinger() {
        val touches = TouchSequences()
        assertEquals(TouchSequences.Event(Kind.PRESS, listOf(Finger(5, 100f, 400f, true))), touches.began(5, 100f, 400f))
        assertEquals(TouchSequences.Event(Kind.MOVE, listOf(Finger(5, 60f, 400f, true))), touches.moved(5, 60f, 400f))
        assertNull("X repeats a finger that did not move", touches.moved(5, 60f, 400f))
        assertEquals(TouchSequences.Event(Kind.RELEASE, listOf(Finger(5, 20f, 401f, false))), touches.ended(5, 20f, 401f))
        assertNull("The finger is gone", touches.moved(5, 0f, 0f))
    }

    @Test fun everyEventListsAllFingersOnTheWindow() {
        val touches = TouchSequences()
        touches.began(1, 10f, 10f)
        assertEquals(listOf(Finger(1, 10f, 10f, true), Finger(2, 50f, 50f, true)), touches.began(2, 50f, 50f).fingers)
        // The first finger lifts: listed once more, no longer pressed, beside the one still down
        assertEquals(listOf(Finger(1, 12f, 10f, false), Finger(2, 50f, 50f, true)), touches.ended(1, 12f, 10f)!!.fingers)
        assertEquals(listOf(Finger(2, 55f, 50f, true)), touches.moved(2, 55f, 50f)!!.fingers)
        assertNull("A touch that began elsewhere", touches.ended(9, 0f, 0f))
    }

    @Test fun xTimesFollowAwtsClockAndNeverGoBack() {
        val clock = TouchClock()
        // The X server counts from its start, AWT's events carry the wall clock
        assertEquals(1_700_000_000_000L, clock.millis(5_000, 1_700_000_000_000L))
        assertEquals("Intervals between X's events are kept (a fling's speed)", 1_700_000_000_016L, clock.millis(5_016, 1_700_000_000_030L))
        assertEquals("Never backwards", 1_700_000_000_016L, clock.millis(5_010, 1_700_000_000_031L))
        // X's clock wrapped at 2^32: the offset is set again
        assertEquals(1_700_000_100_000L, clock.millis(3, 1_700_000_100_000L))
    }

    @Test fun thePointerEventsXMakesOfAFingerAreShadowsTheMouseIsNot() {
        val shadow = TouchShadow(tailMs = 300)
        assertFalse("The mouse before any finger", shadow.shadows(10.0, 10.0, 1_000))
        shadow.touched(XTouch(XTouch.BEGIN, 4, 500.0, 300.0, 0), 2_000)
        // X moves its pointer to the finger: entering there, and anything while the finger is down
        assertTrue(shadow.shadows(500.0, 300.0, 2_001))
        shadow.touched(XTouch(XTouch.UPDATE, 4, 420.0, 300.0, 0), 2_100)
        assertTrue(shadow.shadows(420.0, 300.0, 2_101))
        shadow.touched(XTouch(XTouch.END, 4, 400.0, 302.0, 0), 2_200)
        assertTrue("Just after the lift", shadow.shadows(10.0, 10.0, 2_400))
        // Later the pointer still stands where the finger left it (a cursor change reports it there): still no mouse
        assertTrue(shadow.shadows(400.0, 302.0, 9_000))
        // A trackpad moves it: the mouse again, also back at that spot
        assertFalse(shadow.shadows(403.0, 305.0, 9_100))
        assertFalse(shadow.shadows(400.0, 302.0, 9_200))
    }

    private companion object {
        /** The Steam Deck's /proc/bus/input/devices, its touch screen, its touch screen's second device and its controller (SteamOS 3.8). */
        val DECK = """
            I: Bus=0003 Vendor=28de Product=1205 Version=0110
            N: Name="Valve Software Steam Controller"
            P: Phys=usb-0000:04:00.4-3/input0
            H: Handlers=event6 mouse0
            B: PROP=0
            B: EV=17
            B: KEY=30000 0 0 0 0
            B: REL=1943
            B: MSC=10

            I: Bus=0018 Vendor=2808 Product=1015 Version=0100
            N: Name="FTS3528:00 2808:1015"
            P: Phys=i2c-FTS3528:00
            H: Handlers=event7 mouse1
            B: PROP=2
            B: EV=1b
            B: KEY=400 0 0 0 0 0
            B: ABS=3273800000000003
            B: MSC=20

            I: Bus=0018 Vendor=2808 Product=1015 Version=0100
            N: Name="FTS3528:00 2808:1015 UNKNOWN"
            P: Phys=i2c-FTS3528:00
            H: Handlers=event8 mouse2
            B: PROP=0
            B: EV=1b
            B: KEY=c03 0 0 0 0 0
            B: ABS=1000003
            B: MSC=10

            I: Bus=0003 Vendor=28de Product=11ff Version=0001
            N: Name="Microsoft X-Box 360 pad 0"
            P: Phys=
            H: Handlers=event10 js0
            B: PROP=0
            B: EV=20000b
            B: KEY=7cdb000000000000 0 0 0 0
            B: ABS=3003f
            B: FF=10000 0
        """.trimIndent()

        /** A laptop's multi-touch touchpad: a pointer (INPUT_PROP_POINTER) and button pad, not direct. */
        val LAPTOP_TOUCHPAD = """
            I: Bus=0018 Vendor=06cb Product=7e7e Version=0100
            N: Name="SYNA2BA6:00 06CB:7E7E Touchpad"
            P: Phys=i2c-SYNA2BA6:00
            H: Handlers=event9 mouse3
            B: PROP=5
            B: EV=1b
            B: KEY=e520 10000 0 0 0 0
            B: ABS=2e0800000000003
            B: MSC=20
        """.trimIndent()
    }
}
