package com.limelight.shell.ui

import com.limelight.binding.input.razer.RazerClick
import com.limelight.binding.input.razer.RazerClickKind
import com.limelight.binding.input.razer.RazerHaptics
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CueHapticsTest {
    private val device = mutableListOf<CueHaptic>()
    private val padA = mutableListOf<CueHaptic>()
    private val padB = mutableListOf<CueHaptic>()
    private var pads = listOf(Rumbler { padA += it }, Rumbler { padB += it })
    private val haptics = CueHaptics(device = { device += it }, controllers = { pads })

    @Test fun `with controllers a cue plays on every controller and not the device`() {
        haptics.play(Cue.SELECT)
        assertTrue(device.isEmpty())
        assertEquals(listOf(CueHaptic.CLICK), padA)
        assertEquals(listOf(CueHaptic.CLICK), padB)
    }

    @Test fun `no controller plays on the device`() {
        pads = emptyList()
        haptics.play(Cue.MOVE)
        assertEquals(listOf(CueHaptic.TICK), device)
    }

    @Test fun `each kind of cue has its feel`() {
        // owner, 2026-12-13: move ticks, select clicks, back is soft, an error is a double, a tab switch a swipe
        assertEquals(CueHaptic.TICK, CueHaptics.hapticFor(Cue.MOVE))
        assertEquals(CueHaptic.CLICK, CueHaptics.hapticFor(Cue.SELECT))
        assertEquals(CueHaptic.SOFT, CueHaptics.hapticFor(Cue.BACK))
        assertEquals(CueHaptic.DOUBLE, CueHaptics.hapticFor(Cue.ERROR))
        assertEquals(CueHaptic.SWIPE, CueHaptics.hapticFor(Cue.TAB))
        assertEquals(CueHaptic.CLICK, CueHaptics.hapticFor(Cue.STREAM_START))
        CueHaptics.NO_HAPTICS.forEach { assertEquals(null, CueHaptics.hapticFor(it)) }
    }

    @Test fun `motor pulses are long enough to feel and differ per feel`() {
        CueHaptic.entries.forEach { haptic ->
            val buzz = CueHaptics.buzzFor(haptic)
            assertEquals("$haptic", buzz.timings.size, buzz.amplitudes.size)
            // The Odin's motor needs 50 ms or more to be felt
            assertTrue("$haptic", buzz.timings.sum() >= 50)
        }
        fun length(haptic: CueHaptic) = CueHaptics.buzzFor(haptic).timings.sum()
        fun amplitudes(haptic: CueHaptic) = CueHaptics.buzzFor(haptic).amplitudes.filter { it > 0 }
        // A tick is the shortest, a click longer, a swipe longer still, a soft click the longest
        assertTrue(length(CueHaptic.TICK) < length(CueHaptic.CLICK) && length(CueHaptic.CLICK) < length(CueHaptic.SWIPE)
            && length(CueHaptic.SWIPE) < length(CueHaptic.SOFT))
        // A click starts full and rings on weaker; a swipe ramps up to full; a soft click fades in and never reaches full
        assertTrue(amplitudes(CueHaptic.CLICK).first() == CueHaptics.FULL && amplitudes(CueHaptic.CLICK).last() < CueHaptics.FULL)
        assertTrue(amplitudes(CueHaptic.SWIPE).zipWithNext().all { (a, b) -> a < b } && amplitudes(CueHaptic.SWIPE).last() == CueHaptics.FULL)
        assertTrue(amplitudes(CueHaptic.SOFT).first() < amplitudes(CueHaptic.SOFT).max() && amplitudes(CueHaptic.SOFT).max() < CueHaptics.FULL)
        // A double: two full pulses DOUBLE_GAP_MS apart, start to start
        val double = CueHaptics.buzzFor(CueHaptic.DOUBLE)
        assertEquals(CueHaptics.DOUBLE_GAP_MS.toLong(), double.timings[1] + double.timings[2])
        assertArrayEquals(intArrayOf(0, CueHaptics.FULL, 0, CueHaptics.FULL), double.amplitudes)
    }

    @Test fun `a voice-coil feel plays only on the actuator channels`() {
        CueHaptic.entries.forEach { haptic ->
            val pcm = voiceCoilBurst(haptic)
            assertTrue("$haptic", (pcm.indices step 4).all { pcm[it] == 0.toShort() && pcm[it + 1] == 0.toShort() })
            assertTrue("$haptic", (pcm.indices step 4).all { pcm[it + 2] == pcm[it + 3] })
        }
        // A click reaches near full strength, a soft click is the weakest
        fun peak(haptic: CueHaptic) = voiceCoilBurst(haptic).maxOf { it.toInt() }
        assertTrue(peak(CueHaptic.CLICK) > 20_000)
        CueHaptic.entries.filter { it != CueHaptic.SOFT }.forEach { assertTrue("$it", peak(CueHaptic.SOFT) < peak(it)) }
        // A tick is the shortest and highest; a swipe glides up
        val tones = CueHaptic.entries.associateWith { voiceCoilTones(it) }
        CueHaptic.entries.filter { it != CueHaptic.TICK }.forEach { haptic ->
            assertTrue("$haptic", voiceCoilBurst(CueHaptic.TICK).size < voiceCoilBurst(haptic).size)
            assertTrue("$haptic", tones.getValue(haptic).all { maxOf(it.fromHz, it.toHz) <= tones.getValue(CueHaptic.SWIPE)[0].toHz })
        }
        assertTrue(tones.getValue(CueHaptic.SWIPE).all { it.toHz > it.fromHz })
    }

    @Test fun `a voice-coil double is silent between its two taps`() {
        val pcm = voiceCoilBurst(CueHaptic.DOUBLE)
        val frame = { ms: Int -> ms * 48 }
        val buzz = voiceCoilTones(CueHaptic.DOUBLE)[0].ms
        assertEquals((CueHaptics.DOUBLE_GAP_MS + buzz) * 48 * 4, pcm.size)
        assertTrue((frame(buzz) until frame(CueHaptics.DOUBLE_GAP_MS)).all { pcm[it * 4 + 2] == 0.toShort() })
        assertTrue((frame(CueHaptics.DOUBLE_GAP_MS) until frame(CueHaptics.DOUBLE_GAP_MS + buzz)).maxOf { pcm[it * 4 + 2].toInt() } > 20_000)
    }

    @Test fun `a kishi plays each feel as its clicks`() {
        fun click(kind: RazerClickKind, at: Long = 0) = RazerClick(at, RazerHaptics.clickFrames(kind, true))
        assertEquals(listOf(click(RazerClickKind.TICK)), CueHaptics.kishiClicks(CueHaptic.TICK, true))
        assertEquals(listOf(click(RazerClickKind.FIRM)), CueHaptics.kishiClicks(CueHaptic.CLICK, true))
        assertEquals(listOf(click(RazerClickKind.SOFT)), CueHaptics.kishiClicks(CueHaptic.SOFT, true))
        assertEquals(listOf(click(RazerClickKind.BUZZ), click(RazerClickKind.BUZZ, 200)), CueHaptics.kishiClicks(CueHaptic.DOUBLE, true))
        assertEquals(listOf(click(RazerClickKind.SWIPE)), CueHaptics.kishiClicks(CueHaptic.SWIPE, true))
    }

    @Test fun `haptics off play nothing`() {
        haptics.enabled = false
        Cue.entries.forEach { haptics.play(it) }
        pads = emptyList()
        Cue.entries.forEach { haptics.play(it) }
        assertTrue(device.isEmpty())
        assertTrue(padA.isEmpty())
    }

    @Test fun `announcements play nothing anywhere`() {
        CueHaptics.NO_HAPTICS.forEach { haptics.play(it) }
        pads = emptyList()
        CueHaptics.NO_HAPTICS.forEach { haptics.play(it) }
        assertTrue(device.isEmpty())
        assertTrue(padA.isEmpty())
        assertTrue(padB.isEmpty())
    }
}
