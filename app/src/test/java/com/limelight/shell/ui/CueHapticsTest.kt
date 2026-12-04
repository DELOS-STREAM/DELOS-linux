package com.limelight.shell.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CueHapticsTest {
    private val deviceCues = mutableListOf<Cue>()
    private val padA = mutableListOf<Buzz>()
    private val padB = mutableListOf<Buzz>()
    private var pads = listOf(Rumbler { padA += it }, Rumbler { padB += it })
    private val haptics = CueHaptics(device = { deviceCues += it }, controllers = { pads })

    @Test fun `with controllers a cue buzzes every controller and not the device`() {
        haptics.play(Cue.SELECT)
        assertTrue(deviceCues.isEmpty())
        assertEquals(1, padA.size)
        assertEquals(1, padB.size)
        assertArrayEquals(longArrayOf(0, 70), padA[0].timings)
        assertArrayEquals(intArrayOf(0, CueHaptics.FULL), padB[0].amplitudes)
    }

    @Test fun `no controller buzzes the device`() {
        pads = emptyList()
        haptics.play(Cue.MOVE)
        assertEquals(listOf(Cue.MOVE), deviceCues)
    }

    @Test fun `a voice-coil burst plays only on the actuator channels and only while on`() {
        val pcm = voiceCoilBurst(Buzz(longArrayOf(10, 20), intArrayOf(0, CueHaptics.FULL)))
        assertEquals(30 * 48 * 4, pcm.size)
        // Speaker channels silent everywhere; actuators silent during the first 10 ms, then a burst that reaches near full
        assertTrue((pcm.indices step 4).all { pcm[it] == 0.toShort() && pcm[it + 1] == 0.toShort() })
        assertTrue((0 until 480).all { pcm[it * 4 + 2] == 0.toShort() })
        assertTrue((480 until 1440).maxOf { pcm[it * 4 + 2].toInt() } > 20_000)
        assertTrue((480 until 1440).all { pcm[it * 4 + 2] == pcm[it * 4 + 3] })
    }

    @Test fun `haptics off buzz nothing`() {
        haptics.enabled = false
        Cue.entries.forEach { haptics.play(it) }
        assertTrue(deviceCues.isEmpty())
        assertTrue(padA.isEmpty())
    }

    @Test fun `announcements buzz nothing anywhere`() {
        CueHaptics.NO_HAPTICS.forEach { haptics.play(it) }
        assertTrue(deviceCues.isEmpty())
        assertTrue(padA.isEmpty())
        assertTrue(padB.isEmpty())
    }

    @Test fun `every cue that buzzes has a controller pulse`() {
        Cue.entries.filter { it !in CueHaptics.NO_HAPTICS }.forEach { cue ->
            val buzz = CueHaptics.buzzFor(cue)
            assertNotNull("$cue", buzz)
            assertEquals(buzz!!.timings.size, buzz.amplitudes.size)
        }
    }

    @Test fun `an error is a double pulse`() {
        assertArrayEquals(longArrayOf(0, 60, 80, 60), CueHaptics.buzzFor(Cue.ERROR)!!.timings)
    }
}
