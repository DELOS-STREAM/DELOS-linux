// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.PadRumble
import com.limelight.desktop.input.RightAltAsMeta
import com.limelight.shell.platform.JsonSharedPreferences
import com.limelight.utils.RumblePreferences
import com.limelight.utils.RumblePresets
import com.limelight.utils.RumbleTranslator
import java.io.File
import java.nio.file.Files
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
        // Held as the window lost the focus: its release goes elsewhere, and C is C afterwards
        alt.map(0xA5, true, 0x04)
        alt.release()
        assertEquals(0x43 to 0x00, alt.map(0x43, true, 0x00))
        enabled = false
        assertEquals(0xA5 to 0x04, alt.map(0xA5, true, 0x04))
    }

    @Test fun aHostRumbleMovesTheDeckMotorsWithTheDefaultFeelAndEveryPreset() {
        val prefs = JsonSharedPreferences(File(Files.createTempDirectory("rumble").toFile(), "profile.json"))
        // As NativeStream reads them (PreferenceConfiguration: the translator's switch, its profile, the intensity)
        fun firstMotors(): List<Int> {
            val motors = Motors()
            val profile = if (RumblePreferences.isEnabled(prefs)) RumblePreferences.readProfile(prefs) else RumbleTranslator.ORIGINAL
            rumble(motors, profile, RumblePreferences.intensity(prefs)).rumble(0, 0x8000, 0x4000)
            return motors.sent.first()
        }
        // A new profile: the original feel at the default intensity
        assertEquals(listOf(0, 128 * 257, 64 * 257, 0, 0), firstMotors())
        for (preset in RumblePresets.entries) {
            RumblePreferences.applyPreset(prefs, preset)
            val sent = firstMotors()
            assertTrue(sent[1] > 0 && sent[2] > 0, "$preset: $sent")
        }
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

    /** The connection still closes for a moment after the stream ended: a rumble it brings then vibrated on in the shell. */
    @Test fun aRumbleThatComesAfterTheStreamsEndMovesNoMotor() {
        val motors = Motors()
        val pad = rumble(motors, RumbleTranslator.Profile(1f, 1f, 0, 40, 0.8f, 0.33f, 0f), 100)
        pad.rumble(0, 0x4000, 0)
        pad.stop()
        motors.sent.clear()
        motors.timers.clear()
        pad.rumble(0, 0xFF00, 0xFF00)
        pad.triggers(0, 0xFF00, 0)
        assertEquals(emptyList(), motors.sent)
        assertEquals(0, motors.timers.size)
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
