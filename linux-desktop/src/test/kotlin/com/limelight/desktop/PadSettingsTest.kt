// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.PadRumble
import com.limelight.desktop.input.RightAltAsMeta
import com.limelight.utils.RumbleTranslator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PadSettingsTest {
    @Test fun rightAltIsTheCommandKeyAndMetaWhileHeldOnlyWithTheSetting() {
        var enabled = true
        val alt = RightAltAsMeta { enabled }
        assertEquals(0x5B to 0x08, alt.map(0xA5, true, 0x04))
        // C while it is held: Meta instead of Alt
        assertEquals(0x43 to 0x08, alt.map(0x43, true, 0x04))
        assertEquals(0x5B to 0x00, alt.map(0xA5, false, 0x00))
        assertEquals(0x43 to 0x04, alt.map(0x43, true, 0x04))
        enabled = false
        assertEquals(0xA5 to 0x04, alt.map(0xA5, true, 0x04))
    }

    private class Motors {
        val sent = mutableListOf<List<Int>>()
        val timers = mutableListOf<Pair<Long, () -> Unit>>()
        var now = 0L
    }

    private fun rumble(motors: Motors, profile: RumbleTranslator.Profile, intensity: Int) = PadRumble(
        profile = { profile }, intensity = { intensity }, clock = { motors.now },
        schedule = { delay, action -> motors.timers += (motors.now + delay) to action },
        motors = { number, low, high, left, right -> motors.sent += listOf(number, low, high, left, right) },
    )

    @Test fun theOriginalFeelSendsTheHostsMotorsAtTheIntensity() {
        val motors = Motors()
        val pad = rumble(motors, RumbleTranslator.ORIGINAL, 50)
        pad.rumble(1, 0xFF00, 0x8000)
        // The most significant byte, at half intensity, as SDL's 16-bit values
        assertEquals(listOf(1, 127 * 257, 64 * 257, 0, 0), motors.sent.single())
        pad.triggers(1, 0x4000, 0)
        assertEquals(listOf(1, 127 * 257, 64 * 257, 32 * 257, 0), motors.sent.last())
        pad.stop()
        assertEquals(listOf(1, 0, 0, 0, 0), motors.sent.last())
    }

    @Test fun aKickStartsAtFullStrengthAndSettlesWhenItsTimeIsUp() {
        val motors = Motors()
        val kick = RumbleTranslator.Profile(1f, 1f, 0, 40, 0.8f, 0.33f, 0f)
        val pad = rumble(motors, kick, 100)
        pad.rumble(0, 0x4000, 0)
        assertEquals(255 * 257, motors.sent.single()[1])
        val (at, action) = motors.timers.single()
        assertEquals(40L, at)
        motors.now = at
        action()
        assertEquals(64 * 257, motors.sent.last()[1])
        assertTrue(motors.sent.size == 2)
    }
}
