// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.binding.audio.VoiceCoilOutput
import org.junit.Assert.*
import org.junit.Test

class PadVoiceCoilsTest {
    private val events = mutableListOf<String>()
    /** Controller number → the SDL instance of its pad with voice coils (absent: none). */
    private val pads = HashMap<Int, Int>()
    private var pc = true
    private var haptic = true
    private var usb = true
    private var opens = 0
    private var audio = true

    private inner class Output(val id: Int) : PadVoiceCoils.Output {
        override fun playSynthesized(pcm: ShortArray) = Unit
        override fun playNative(pcm: ByteArray, frames: Int) { events += "native$id:$frames" }
        override fun clearSynthesized() { events += "clear$id" }
        override fun close() { events += "close$id" }
    }

    private fun coils() = PadVoiceCoils(
        pcStream = { pc }, hapticFeel = { haptic }, usbEnabled = { usb },
        voiceCoilPad = { pads[it] ?: -1 },
        present = { it in pads.values },
        open = { if (audio) Output(++opens).also { events += "open$opens" } else null.also { events += "open failed" } },
        motorStop = { events += "motor stop $it" },
        synthesis = { output: VoiceCoilOutput ->
            val id = (output as Output).id
            object : PadVoiceCoils.Synthesis {
                override fun levels(low: Int, high: Int) { events += "levels$id:$low:$high" }
                override fun close() { events += "synthesis closed$id" }
            }
        },
    )

    @Test fun theHapticFeelPlaysAWiredDualSensesRumbleOnItsVoiceCoilsAndStopsItsMotorsOnce() {
        pads[0] = 7
        val coils = coils()
        assertTrue(coils.rumble(0, 30000, 1000))
        assertTrue(coils.rumble(0, 0, 0))
        assertEquals(listOf("open1", "motor stop 0", "levels1:30000:1000", "levels1:0:0"), events)
    }

    @Test fun withoutEveryConditionTheMotorsKeepTheRumble() {
        val coils = coils()
        pads[1] = 3
        assertFalse("not a wired DualSense", coils.rumble(0, 100, 100))
        pc = false
        assertFalse("a PlayStation stream", coils.rumble(1, 100, 100))
        pc = true
        haptic = false
        assertFalse("another rumble feel", coils.rumble(1, 100, 100))
        haptic = true
        usb = false
        assertFalse("the DualSense USB setting off", coils.rumble(1, 100, 100))
        assertTrue(events.isEmpty())
    }

    @Test fun nativeHapticsPlayAsTheyComeAndEndTheSynthesisForTheRestOfTheStream() {
        pads[0] = 7
        val coils = coils()
        assertTrue(coils.rumble(0, 500, 500))
        coils.native(0, ByteArray(960), 240)
        assertFalse(coils.rumble(0, 500, 500))
        coils.native(0, ByteArray(960), 0)
        assertEquals(listOf("open1", "motor stop 0", "levels1:500:500", "synthesis closed1", "clear1", "native1:240"), events)
    }

    @Test fun nativeHapticsForAPadWithoutVoiceCoilsAreDropped() {
        pads[0] = 7
        val coils = coils()
        assertFalse("another output may take them", coils.native(1, ByteArray(960), 240))
        assertTrue(coils.native(0, ByteArray(960), 240))
        assertEquals(listOf("open1", "native1:240"), events)
    }

    @Test fun theFirstPadOwnsTheVoiceCoilsAndTheSecondTakesOverWhenItIsUnplugged() {
        pads[0] = 7
        pads[1] = 8
        val coils = coils()
        assertTrue(coils.rumble(0, 100, 0))
        assertFalse("the second pad keeps its motors", coils.rumble(1, 200, 0))
        pads.remove(0)
        assertFalse(coils.rumble(0, 100, 0))
        assertTrue(coils.rumble(1, 200, 0))
        assertEquals(listOf("open1", "motor stop 0", "levels1:100:0", "synthesis closed1", "clear1",
            "close1", "open2", "motor stop 1", "levels2:200:0"), events)
    }

    @Test fun aRepluggedDualSenseGetsAFreshOutputAndItsRumbleAgain() {
        pads[0] = 7
        val coils = coils()
        assertTrue(coils.rumble(0, 100, 100))
        pads[0] = 9
        assertTrue(coils.rumble(0, 100, 100))
        assertEquals(listOf("open1", "motor stop 0", "levels1:100:100", "synthesis closed1", "clear1", "close1",
            "open2", "motor stop 0", "levels2:100:100"), events)
    }

    @Test fun anOutputThatDidNotOpenIsTriedAgainOnlyForTheNextDualSense() {
        pads[0] = 7
        audio = false
        val coils = coils()
        assertFalse(coils.rumble(0, 100, 100))
        audio = true
        assertFalse(coils.rumble(0, 100, 100))
        coils.native(0, ByteArray(8), 2)
        pads[0] = 9
        coils.native(0, ByteArray(8), 2)
        assertEquals(listOf("open failed", "open1", "native1:2"), events)
    }

    @Test fun theStreamsEndClosesEverythingAndNothingPlaysAfterIt() {
        pads[0] = 7
        val coils = coils()
        assertTrue(coils.rumble(0, 100, 100))
        coils.stop()
        assertFalse(coils.rumble(0, 100, 100))
        coils.native(0, ByteArray(8), 2)
        assertEquals(listOf("open1", "motor stop 0", "levels1:100:100", "synthesis closed1", "clear1", "close1"), events)
    }
}
