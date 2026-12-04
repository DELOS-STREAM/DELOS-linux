// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.TouchPresses
import com.limelight.desktop.input.Touchscreens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchInputTest {
    @Test fun theDecksTouchScreenIsFoundAndItsTrackpadsAndTwinAreNot() {
        assertEquals(listOf(Touchscreens.Device("FTS3528:00 2808:1015", 0x2808, 0x1015)), Touchscreens.parse(DECK))
    }

    @Test fun aLaptopTouchpadIsNoTouchScreen() {
        assertTrue(Touchscreens.parse(LAPTOP_TOUCHPAD).isEmpty())
    }

    @Test fun pointerEventsAreTouchWhileAFingerIsDownAndShortlyAfter() {
        val touches = TouchPresses(tailMs = 300, holdMs = 10_000)
        assertFalse("A mouse with no touch yet", touches.touching(1_000))
        assertTrue(touches.began(7, 1_000))
        assertFalse("The same finger again (X sends it for the device and its master)", touches.began(7, 1_000))
        assertTrue("The press X makes of the touch", touches.touching(1_004))
        assertTrue("A finger held still", touches.touching(5_000))
        touches.ended(7, 6_000)
        assertTrue("X's release of a lifted finger", touches.touching(6_250))
        assertFalse("The mouse after the touch", touches.touching(6_400))
    }

    @Test fun aLostTouchEndDoesNotMakeTheMouseTouchForGood() {
        val touches = TouchPresses(tailMs = 300, holdMs = 10_000)
        touches.began(1, 0)
        touches.moved(4_000)
        assertTrue(touches.touching(13_000))
        assertFalse(touches.touching(14_100))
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
