package com.limelight.shell.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A TV shows the remote's keys by default and a pad's buttons only while a gamepad is the choice (owner, 2026-12-01). */
class TvGlyphChoiceTest {
    @Test fun theRemoteIsTheDefault() {
        val choice = TvGlyphChoice()
        choice.devicesChanged(externalPad = false)
        assertFalse(choice.padChosen)
    }

    @Test fun aGamepadConnectingSwitchesToThePadAndLeavingSwitchesBack() {
        val choice = TvGlyphChoice()
        choice.devicesChanged(false)
        choice.devicesChanged(true)
        assertTrue(choice.padChosen)
        choice.devicesChanged(false)
        assertFalse(choice.padChosen)
    }

    @Test fun theLastInputWinsWhileAPadIsConnected() {
        val choice = TvGlyphChoice()
        choice.devicesChanged(true)
        choice.remoteUsed()
        assertFalse(choice.padChosen)
        // Another device change with the same pad still connected keeps the remote the user chose
        choice.devicesChanged(true)
        assertFalse(choice.padChosen)
        choice.padUsed()
        assertTrue(choice.padChosen)
    }
}
