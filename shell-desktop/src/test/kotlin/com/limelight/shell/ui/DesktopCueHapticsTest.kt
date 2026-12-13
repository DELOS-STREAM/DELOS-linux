package com.limelight.shell.ui

import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The desktop's interface haptics: a cue pulses the app's controllers ([DesktopCuePads]) only while one can vibrate. */
class DesktopCueHapticsTest {
    private class Pads(vibrating: Boolean) : CuePads {
        override val vibrating = MutableStateFlow(vibrating)
        val pulses = mutableListOf<Pair<List<Long>, List<Int>>>()
        override fun pulse(timings: LongArray, amplitudes: IntArray) {
            pulses += timings.toList() to amplitudes.toList()
        }
    }

    private fun feedback() = Feedback().apply { soundsEnabled = false }

    @After
    fun uninstall() {
        DesktopCuePads.pads = null
    }

    @Test
    fun aCuePulsesTheControllersWithTheCuesBuzz() {
        val pads = Pads(vibrating = true).also { DesktopCuePads.pads = it }
        feedback().play(Cue.SELECT)
        val buzz = CueHaptics.buzzFor(Cue.SELECT)!!
        assertEquals(listOf(buzz.timings.toList() to buzz.amplitudes.toList()), pads.pulses)
    }

    @Test
    fun nothingPulsesWithoutAControllerThatVibratesWithTheSwitchOffOrForAnAnnouncement() {
        val pads = Pads(vibrating = false).also { DesktopCuePads.pads = it }
        feedback().play(Cue.SELECT)
        pads.vibrating.value = true
        feedback().apply { hapticsEnabled = false }.play(Cue.SELECT)
        feedback().play(Cue.TOAST_INFO)
        assertTrue(pads.pulses.isEmpty())
    }
}
