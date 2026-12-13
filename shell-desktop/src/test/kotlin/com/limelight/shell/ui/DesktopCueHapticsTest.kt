package com.limelight.shell.ui

import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The desktop's interface haptics: a cue plays its feel on the app's controllers ([DesktopCuePads]) only while one can vibrate. */
class DesktopCueHapticsTest {
    private class Pads(vibrating: Boolean) : CuePads {
        override val vibrating = MutableStateFlow(vibrating)
        val pulses = mutableListOf<CueHaptic>()
        override fun play(haptic: CueHaptic) {
            pulses += haptic
        }
    }

    private fun feedback() = Feedback().apply { soundsEnabled = false }

    @After
    fun uninstall() {
        DesktopCuePads.pads = null
    }

    @Test
    fun aCuePlaysItsFeelOnTheControllers() {
        val pads = Pads(vibrating = true).also { DesktopCuePads.pads = it }
        feedback().play(Cue.SELECT)
        feedback().play(Cue.TAB)
        assertEquals(listOf(CueHaptic.CLICK, CueHaptic.SWIPE), pads.pulses)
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
