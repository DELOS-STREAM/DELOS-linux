// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which pads make the Haptics rows show on Linux, and what a cue's pulse plays on them. */
class LinuxCuePadsTest {
    private val xbox = SdlController.CuePad((0x045E shl 16) or 0x0B12, rumble = true)
    private val silentPad = SdlController.CuePad((0x1234 shl 16) or 0x0001, rumble = false)
    private val kishi = SdlController.CuePad((0x1532 shl 16) or 0x0729, rumble = true)

    private class Run {
        val steps = mutableListOf<Pair<Long, () -> Unit>>()
        val played = mutableListOf<String>()
        fun runAll() = steps.sortedBy { it.first }.forEach { it.second() }
    }

    private fun cuePads(connected: List<SdlController.CuePad>, writable: Boolean = true, run: Run = Run()) = LinuxCuePads(
        pads = { connected },
        rumble = { low, high, ms -> run.played += "sdl $low/$high ${ms}ms" },
        kishiWritable = { writable },
        kishi = { level -> run.played += "kishi $level" },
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
        val pads = LinuxCuePads(pads = { connected }, rumble = { _, _, _ -> }, kishiWritable = { true }, kishi = {}, schedule = { _, _ -> })
        pads.refresh()
        assertFalse(pads.vibrating.value)
        connected += xbox
        pads.refresh()
        assertTrue(pads.vibrating.value)
    }

    @Test
    fun aPulseRumblesSdlPadsForEachStepAndSilencesTheKishiAfterwards() {
        val run = Run()
        cuePads(listOf(xbox, kishi), run = run).pulse(longArrayOf(0, 60, 80, 60), intArrayOf(0, 255, 0, 255))
        run.runAll()
        assertEquals(listOf(
            "@0", "sdl 65535/65535 60ms", "kishi 255",
            "@60", "kishi 0",
            "@140", "sdl 65535/65535 60ms", "kishi 255",
            "@200", "kishi 0",
        ), run.played)
    }

    @Test
    fun aNewerPulseCancelsTheStepsOfOneStillPlaying() {
        val run = Run()
        val pads = cuePads(listOf(kishi), run = run)
        pads.pulse(longArrayOf(0, 50), intArrayOf(0, 255))
        pads.pulse(longArrayOf(0, 70), intArrayOf(0, 128))
        run.runAll()
        assertEquals(listOf("@0", "@0", "kishi 128", "@50", "@70", "kishi 0"), run.played)
    }

    @Test
    fun withNothingThatVibratesAPulsePlaysNothing() {
        val run = Run()
        cuePads(listOf(silentPad), run = run).pulse(longArrayOf(0, 50), intArrayOf(0, 255))
        assertTrue(run.steps.isEmpty())
    }
}
