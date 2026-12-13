// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.binding.input.razer.RazerClickKind
import com.limelight.binding.input.razer.RazerHaptics
import com.limelight.shell.ui.CueHaptic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which pads make the Haptics rows show on Linux, and how a cue's feel plays on them. */
class LinuxCuePadsTest {
    private val xbox = SdlController.CuePad((0x045E shl 16) or 0x0B12, rumble = true)
    private val silentPad = SdlController.CuePad((0x1234 shl 16) or 0x0001, rumble = false)
    private val kishi = SdlController.CuePad((0x1532 shl 16) or 0x0729, rumble = true)

    private class Run {
        val steps = mutableListOf<Pair<Long, () -> Unit>>()
        val played = mutableListOf<String>()
        fun runAll() = steps.sortedBy { it.first }.forEach { it.second() }
    }

    private val tick = RazerHaptics.clickFrames(RazerClickKind.TICK, true)
    private val firm = RazerHaptics.clickFrames(RazerClickKind.FIRM, true)
    private val soft = RazerHaptics.clickFrames(RazerClickKind.SOFT, true)
    private val buzz = RazerHaptics.clickFrames(RazerClickKind.BUZZ, true)

    private fun cuePads(connected: List<SdlController.CuePad>, writable: Boolean = true, sensa: Boolean = true, run: Run = Run()) = LinuxCuePads(
        pads = { connected },
        rumble = { low, high, ms -> run.played += "sdl $low/$high ${ms}ms" },
        kishiWritable = { writable },
        kishiSensa = { sensa },
        kishi = { frames ->
            run.played += when {
                frames.contentDeepEquals(tick) -> "kishi tick"
                frames.contentDeepEquals(firm) -> "kishi firm"
                frames.contentDeepEquals(soft) -> "kishi soft"
                frames.contentDeepEquals(buzz) -> "kishi buzz"
                else -> "kishi other ${frames.size}"
            }
        },
        schedule = { delay, action -> run.steps += delay to { run.played += "@$delay"; action() } },
    ).also { it.refresh() }

    @Test
    fun aPadThatRumblesOrAKishiDelosCanOpenShowsTheRows() {
        assertTrue(cuePads(listOf(xbox)).vibrating.value)
        assertTrue(cuePads(listOf(kishi)).vibrating.value)
        assertFalse(cuePads(listOf(silentPad)).vibrating.value)
        assertFalse(cuePads(emptyList()).vibrating.value)
        // Without the udev rule the Kishi cannot be opened, and its own SDL rumble does nothing
        assertFalse(cuePads(listOf(kishi), writable = false).vibrating.value)
    }

    @Test
    fun aComingOrGoingPadIsSeenOnTheNextRefresh() {
        val connected = mutableListOf<SdlController.CuePad>()
        val pads = LinuxCuePads(pads = { connected }, rumble = { _, _, _ -> }, kishiWritable = { true }, kishiSensa = { true }, kishi = {}, schedule = { _, _ -> })
        pads.refresh()
        assertFalse(pads.vibrating.value)
        connected += xbox
        pads.refresh()
        assertTrue(pads.vibrating.value)
    }

    @Test
    fun anErrorRumblesSdlPadsTwiceAndBuzzesTheKishiTwice() {
        val run = Run()
        cuePads(listOf(xbox, kishi), run = run).play(CueHaptic.DOUBLE)
        run.runAll()
        assertEquals(listOf(
            "@0", "sdl 65535/65535 70ms", "@0", "kishi buzz",
            "@200", "sdl 65535/65535 70ms", "@200", "kishi buzz",
        ), run.played)
    }

    @Test
    fun goingBackIsASoftSwellAndAKishiWithoutSensaGetsFramesOfRumble() {
        val run = Run()
        cuePads(listOf(xbox, kishi), run = run).play(CueHaptic.SOFT)
        cuePads(listOf(kishi), sensa = false, run = run).play(CueHaptic.CLICK)
        run.runAll()
        // A swell fading in and easing off on both motors alike; a V3 Pro's click is two frames of rumble
        assertEquals(listOf("@0", "sdl 16448/16448 40ms", "@0", "kishi soft", "@0", "kishi other 2", "@40", "sdl 32896/32896 40ms",
            "@80", "sdl 45232/45232 40ms", "@120", "sdl 24672/24672 40ms"), run.played)
    }

    @Test
    fun aNewerCueCancelsTheStepsOfOneStillPlaying() {
        val run = Run()
        val pads = cuePads(listOf(kishi), run = run)
        pads.play(CueHaptic.DOUBLE)
        pads.play(CueHaptic.CLICK)
        run.runAll()
        assertEquals(listOf("@0", "@0", "kishi firm", "@200"), run.played)
    }

    @Test
    fun withNothingThatVibratesACuePlaysNothing() {
        val run = Run()
        cuePads(listOf(silentPad), run = run).play(CueHaptic.CLICK)
        assertTrue(run.steps.isEmpty())
    }
}
