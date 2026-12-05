package com.limelight.binding.input

import com.limelight.nvstream.jni.MoonBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PadArrivalTest {
    /** The PC's choice under Sunshine's automatic gamepad type: a PlayStation pad for a PS type or announced motion, else Xbox 360. */
    private fun pcShowsPlayStation(type: Byte, motion: Boolean) =
        PadArrival.reportedType(type, motion).let { it == MoonBridge.LI_CTYPE_PS || (it != MoonBridge.LI_CTYPE_XBOX && motion) }

    private fun arrival(vendor: Int, name: String, guessed: Byte, motionSensors: Boolean = true, otherPads: Boolean = false): Pair<Byte, Boolean> {
        val type = PadArrival.type(vendor, name) { guessed }
        val motion = PadArrival.ownMotion(type, motionSensors, otherPads)
        return PadArrival.reportedType(type, motion) to motion
    }

    @Test fun theSteamDeckAndSteamsVirtualPadStayXboxPadsWithTheDefaultSettings() {
        // 28de:1205, SDL's controller list: SteamControllerNeptune (LI_CTYPE_STEAM); 28de:11ff: UnknownNonSteamController
        val (deckType, deckMotion) = arrival(0x28de, "Steam Deck Controller", MoonBridge.LI_CTYPE_STEAM)
        assertEquals(MoonBridge.LI_CTYPE_STEAM, deckType)
        assertFalse(deckMotion)
        assertFalse(pcShowsPlayStation(deckType, deckMotion))
        val (virtualType, virtualMotion) = arrival(0x28de, "Steam Virtual Gamepad", MoonBridge.LI_CTYPE_UNKNOWN)
        assertEquals(MoonBridge.LI_CTYPE_UNKNOWN, virtualType)
        assertFalse(virtualMotion)
        assertFalse(pcShowsPlayStation(virtualType, virtualMotion))
    }

    @Test fun anotherPadsGyroscopeIsTheirChoiceAndThenThePcSeesAPlayStationPad() {
        val (type, motion) = arrival(0x28de, "Steam Deck Controller", MoonBridge.LI_CTYPE_STEAM, otherPads = true)
        assertTrue(motion)
        assertEquals(MoonBridge.LI_CTYPE_UNKNOWN, type)
        assertTrue(pcShowsPlayStation(type, motion))
        // The gyroscope switch itself still turns every pad's motion off
        assertFalse(arrival(0x045e, "Xbox Wireless Controller", MoonBridge.LI_CTYPE_XBOX, motionSensors = false, otherPads = true).second)
    }

    @Test fun playStationPadsKeepTheirMotionByVendorOrByName() {
        assertEquals(MoonBridge.LI_CTYPE_PS to true, arrival(0x054c, "Wireless Controller", MoonBridge.LI_CTYPE_UNKNOWN))
        // A DualSense re-created under another vendor id keeps only its name (the AYN Odin's TV mode, 2020:0111)
        assertEquals(MoonBridge.LI_CTYPE_PS to true, arrival(0x2020, "DualSense Wireless Controller", MoonBridge.LI_CTYPE_UNKNOWN))
        assertEquals(MoonBridge.LI_CTYPE_PS to false, arrival(0x054c, "Wireless Controller", MoonBridge.LI_CTYPE_UNKNOWN, motionSensors = false))
    }

    @Test fun vendorsDecideBeforeSdlsList() {
        assertEquals(MoonBridge.LI_CTYPE_XBOX, PadArrival.type(0x045e, "Xbox Wireless Controller") { error("not consulted") })
        assertEquals(MoonBridge.LI_CTYPE_NINTENDO, PadArrival.type(0x057e, "Pro Controller") { error("not consulted") })
        assertEquals(MoonBridge.LI_CTYPE_XBOX to false, arrival(0x0e6f, "Generic X-Box pad", MoonBridge.LI_CTYPE_XBOX))
    }
}
